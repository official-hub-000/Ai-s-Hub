package com.aishub.data.offline

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.aishub.data.agent.opencode.OpenCodeBridgeClient
import com.aishub.data.agent.opencode.OpenCodeCustomModel
import com.aishub.data.agent.opencode.OpenCodeCustomProvider
import com.aishub.data.local.LocalEnvironmentManager
import com.aishub.data.local.StorageSpace
import com.aishub.data.preferences.AuthPreferences
import com.aishub.i18n.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Offline AI: models that run on this phone with no internet (Settings → Offline AI).
 *
 * - **Where models come from:** Ai'sHub's own GitHub release [RELEASE_TAG] (the `ai-models.yml` workflow mirrors each
 *   model there from Hugging Face and writes [CATALOG_URL]). The app only ever downloads from that GitHub address, so
 *   a model moving on Hugging Face never breaks the app; files over 2 GB are stored in parts and joined here.
 *   Any other GGUF link can be added by hand too.
 * - **How they run:** llama.cpp's `llama-server` (the Termux package `llama-cpp`) in this phone's Linux environment,
 *   OpenAI-compatible on http://127.0.0.1:[PORT]/v1. A vision/audio model also loads its `mmproj` file.
 * - **Who uses them:** OpenCode gets a provider "Offline AI (this phone)" so its agent works offline with all its tools,
 *   and the `offline-ai` command lets any agent (or the user) see photos, hear audio and watch videos with the model.
 */
object OfflineAi {
    const val REPO = "official-hub-000/Ai-s-Hub"
    const val RELEASE_TAG = "ai-models"
    const val RELEASE_PAGE = "https://github.com/$REPO/releases/tag/$RELEASE_TAG"
    const val CATALOG_URL = "https://github.com/$REPO/releases/download/$RELEASE_TAG/models.json"
    const val PORT = 8765
    const val BASE_URL = "http://127.0.0.1:$PORT/v1"
    const val PROVIDER_NAME = "Offline AI (this phone)"
    val CONTEXT_SIZES = listOf(4096, 8192, 16384, 32768)
    /** Version of the server's start options; a server started with older ones is restarted (see detectRunning). */
    private const val TUNING = 2

    // ------------------------------------------------------------------ catalog

    data class Part(val url: String, val size: Long)

    data class ModelFile(val file: String, val size: Long, val sha256: String, val parts: List<Part>) {
        fun toJson(): JSONObject = JSONObject().put("file", file).put("size", size).put("sha256", sha256)
            .put("parts", JSONArray().apply { parts.forEach { put(JSONObject().put("url", it.url).put("size", it.size)) } })

        companion object {
            fun from(o: JSONObject?): ModelFile? {
                o ?: return null
                val file = o.optString("file").takeIf { it.isNotBlank() && !it.contains('/') && !it.startsWith(".") } ?: return null
                val arr = o.optJSONArray("parts") ?: JSONArray()
                val parts = (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { p -> p.optString("url").takeIf { it.startsWith("https://") }?.let { Part(it, p.optLong("size", -1L)) } }
                }
                if (parts.isEmpty()) return null
                return ModelFile(file, o.optLong("size", -1L), o.optString("sha256"), parts)
            }
        }
    }

    data class Model(
        val id: String,
        val name: String,
        val summary: String,
        /** chat, tools, vision, audio, video, reasoning */
        val caps: Set<String>,
        val recommended: Boolean,
        val ramGb: Double,
        val context: Int,
        val source: String,
        val license: String,
        val model: ModelFile,
        val mmproj: ModelFile?,
        /** The model this download is a size of (several quantizations share one base); [id] when alone. */
        val base: String = id,
        val family: String = "",
        val params: String = "",
        /** "Q4_K_M", "Q8_0"… and its plain name ("Balanced", "Best quality"). */
        val quant: String = "",
        val quantLabel: String = "",
        /** Added by the weekly check for new models. */
        val auto: Boolean = false
    ) {
        val totalSize: Long get() = model.size.coerceAtLeast(0) + (mmproj?.size?.coerceAtLeast(0) ?: 0)
        val vision get() = "vision" in caps
        val audio get() = "audio" in caps
        val agent get() = "tools" in caps

        fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("summary", summary)
            .put("caps", JSONArray(caps.toList())).put("recommended", recommended).put("ram_gb", ramGb)
            .put("context", context).put("source", source).put("license", license)
            .put("model", model.toJson()).apply { mmproj?.let { put("mmproj", it.toJson()) } }
            .put("base", base).put("family", family).put("params", params).put("quant", quant).put("quant_label", quantLabel)
            .put("auto", auto)

        companion object {
            private val ID = Regex("[a-z0-9][a-z0-9._-]{0,63}")
            fun from(o: JSONObject?): Model? {
                o ?: return null
                val id = o.optString("id").takeIf { ID.matches(it) } ?: return null
                val capsArr = o.optJSONArray("caps") ?: JSONArray()
                return Model(
                    id = id,
                    name = o.optString("name").ifBlank { id },
                    summary = o.optString("summary"),
                    caps = (0 until capsArr.length()).map { capsArr.optString(it) }.filter { it.isNotBlank() }.toSet(),
                    recommended = o.optBoolean("recommended"),
                    ramGb = o.optDouble("ram_gb", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    context = o.optInt("context", 8192),
                    source = o.optString("source"),
                    license = o.optString("license"),
                    model = ModelFile.from(o.optJSONObject("model")) ?: return null,
                    mmproj = ModelFile.from(o.optJSONObject("mmproj")),
                    base = o.optString("base").takeIf { ID.matches(it) } ?: id,
                    family = o.optString("family"),
                    params = o.optString("params"),
                    quant = o.optString("quant"),
                    quantLabel = o.optString("quant_label"),
                    auto = o.optBoolean("auto")
                )
            }
        }
    }

    sealed class CatalogState {
        object Loading : CatalogState()
        data class Ready(val updated: String) : CatalogState()
        data class Failed(val message: String) : CatalogState()
    }

    // ------------------------------------------------------------------ state

    data class Download(val id: String, val name: String, val done: Long, val total: Long, val verifying: Boolean = false)

    sealed class Server {
        object Stopped : Server()
        data class Installing(val line: String) : Server()
        data class Starting(val id: String, val name: String, val line: String) : Server()
        data class Running(val id: String, val name: String, val openCode: String?) : Server()
        data class Failed(val message: String) : Server()
    }

    private var sp: SharedPreferences? = null
    private var app: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private var serverJob: Job? = null
    private var toolsJob: Job? = null

    private val _catalog = MutableStateFlow<List<Model>>(emptyList())
    /** The models on Ai'sHub's GitHub (the last list fetched is kept, so it shows offline too). */
    val catalog: StateFlow<List<Model>> = _catalog.asStateFlow()
    private val _catalogState = MutableStateFlow<CatalogState>(CatalogState.Loading)
    val catalogState: StateFlow<CatalogState> = _catalogState.asStateFlow()

    private val _installed = MutableStateFlow<List<Model>>(emptyList())
    /** Models fully downloaded and checked (they work with no internet). */
    val installed: StateFlow<List<Model>> = _installed.asStateFlow()

    private val _download = MutableStateFlow<Download?>(null)
    val download: StateFlow<Download?> = _download.asStateFlow()
    private val _downloadError = MutableStateFlow<Pair<String, String>?>(null)
    /** id → message of the last failed download. */
    val downloadError: StateFlow<Pair<String, String>?> = _downloadError.asStateFlow()

    private val _server = MutableStateFlow<Server>(Server.Stopped)
    val server: StateFlow<Server> = _server.asStateFlow()
    private val _log = MutableStateFlow<List<String>>(emptyList())
    /** Install and start-up log (last lines). */
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private val _contextSize = MutableStateFlow(16384)
    val contextSize: StateFlow<Int> = _contextSize.asStateFlow()

    private val _quick = MutableStateFlow(true)
    /**
     * Quick replies (on by default): in chats, the model only talks (no agent tools) and gets a short app context. A
     * phone's CPU reads every word of the prompt before the first word of the answer, and OpenCode's tools alone are
     * many thousands of words: with them a "hi" takes minutes, without them seconds.
     */
    val quickReplies: StateFlow<Boolean> = _quick.asStateFlow()
    private val _thinking = MutableStateFlow(false)
    /** The model thinks before it answers (models that can, like Gemma 4 and Qwen 3): better on hard questions, slower. */
    val thinking: StateFlow<Boolean> = _thinking.asStateFlow()

    private val _toolsInstalled = MutableStateFlow(false)
    /** ffmpeg, ImageMagick, SoX, eSpeak and jq are installed, and the `offline-ai` command is written. */
    val toolsInstalled: StateFlow<Boolean> = _toolsInstalled.asStateFlow()
    private val _toolsBusy = MutableStateFlow(false)
    val toolsBusy: StateFlow<Boolean> = _toolsBusy.asStateFlow()
    private val _toolsLog = MutableStateFlow<List<String>>(emptyList())
    val toolsLog: StateFlow<List<String>> = _toolsLog.asStateFlow()

    fun init(context: Context) {
        if (app != null) return
        val a = context.applicationContext
        app = a
        val p = a.getSharedPreferences("offline_ai", Context.MODE_PRIVATE)
        sp = p
        _contextSize.value = p.getInt("context", 16384)
        _quick.value = p.getBoolean("quick", true)
        _thinking.value = p.getBoolean("thinking", false)
        p.getString("catalog", null)?.let { runCatching { parseCatalog(it) } }
        scope.launch {
            rescanInstalled()
            refreshTools()
            detectRunning()
            watchServer()
        }
    }

    private fun ctx(): Context = app ?: error("OfflineAi.init was not called")

    private fun home(): File = LocalEnvironmentManager.getHomeDir(ctx())
    fun modelsDir(): File = File(home(), ".aishub/models")
    private fun stateDir(): File = File(home(), ".aishub/offline-ai").also { it.mkdirs() }
    private fun logFile() = File(stateDir(), "server.log")
    private fun pidFile() = File(stateDir(), "server.pid")
    private fun envFile() = File(stateDir(), "server.env")
    private fun helperFile() = File(LocalEnvironmentManager.getBinDir(ctx()), "offline-ai")

    /** Agents run on a server: they can't reach a model on this phone. */
    val remote: Boolean get() = AuthPreferences.currentRemoteMode

    fun deviceRamGb(): Double {
        val am = ctx().getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return mi.totalMem / 1_073_741_824.0
    }

    fun freeBytes(): Long = StorageSpace.freeBytes(home())

    fun setContextSize(size: Int) {
        _contextSize.value = size
        sp?.edit()?.putInt("context", size)?.apply()
    }

    /** Quick replies on/off: the running model restarts with it (Quick replies answers without thinking). */
    fun setQuickReplies(on: Boolean) {
        _quick.value = on
        sp?.edit()?.putBoolean("quick", on)?.apply()
        runningModel()?.let { start(it) }
    }

    /** Thinking on/off: the running model restarts with it (llama-server takes it as a start option). */
    fun setThinking(on: Boolean) {
        _thinking.value = on
        sp?.edit()?.putBoolean("thinking", on)?.apply()
        runningModel()?.let { start(it) }
    }

    private fun runningModel(): Model? {
        val s = _server.value as? Server.Running ?: return null
        return _installed.value.firstOrNull { it.id == s.id }
    }

    /** [selectedModelId] (OpenCode's provider/model) is the model running on this phone, with Quick replies on. */
    fun isQuickModel(selectedModelId: String?): Boolean {
        if (app == null || !_quick.value || selectedModelId.isNullOrBlank()) return false
        val s = _server.value as? Server.Running ?: return false
        return selectedModelId.substringAfterLast('/') == s.id
    }

    /**
     * [selectedModelId] (OpenCode's provider/model) is a model downloaded to this phone, served by the "Offline AI (this
     * phone)" provider. Such a model reads the whole prompt on the phone's processor before its first word, so the chat
     * waits for it much longer than for a cloud model, and starts it first when it is not running.
     */
    fun isOfflineModel(selectedModelId: String?): Boolean {
        if (app == null || remote || selectedModelId.isNullOrBlank()) return false
        if (selectedModelId.substringBefore('/', "") == "opencode") return false
        val id = selectedModelId.substringAfterLast('/')
        return _installed.value.any { it.id == id } || (_server.value as? Server.Running)?.id == id
    }

    /**
     * A chat with [selectedModelId] uses the bridge's short "offline" agent: a model on this phone with Quick replies on.
     * That agent has a few lines of system prompt and no tools, so the phone reads ~200 tokens before answering instead
     * of OpenCode's full prompt and tool list (~6,400 tokens: about a minute for the smallest model, several for others).
     */
    fun quickChat(selectedModelId: String?): Boolean = _quick.value && isOfflineModel(selectedModelId)

    /**
     * Makes sure OpenCode knows the provider that carries the downloaded models. The save runs on every scan and
     * on every start, but when it fails (the bridge was not up yet during app start) the failure is silent — and
     * every offline chat then dies with a provider OpenCode has never heard of. Sending is where the bridge is
     * definitely running, so a chat re-checks and re-saves here before it asks anything of the model.
     * Never throws: an unverifiable bridge (null) is left alone rather than breaking the send.
     */
    suspend fun ensureProvider(): Boolean = withContext(Dispatchers.IO) {
        val client = OpenCodeBridgeClient()
        val existing = runCatching { client.customProviders().getOrNull() }.getOrNull()
            ?.firstOrNull { it.base_url.trimEnd('/') == BASE_URL || it.name == PROVIDER_NAME }
        if (existing != null) return@withContext true
        if (existing == null && _installed.value.isEmpty()) return@withContext false
        runCatching { connectOpenCode(null, _contextSize.value) }
        runCatching { client.customProviders().getOrNull() }
            .getOrNull()?.any { it.base_url.trimEnd('/') == BASE_URL || it.name == PROVIDER_NAME } == true
    }

    /** The llama-server process is still alive (it can be killed by the system when the phone runs out of memory). */
    fun serverAlive(): Boolean = app != null && pidAlive() != null

    /**
     * Makes sure [selectedModelId] runs on this phone before a chat sends it a message: starts it (or switches to it)
     * when it is stopped, crashed or another model runs. [onStatus] gets the loading progress about every second.
     * Null once it answers, otherwise why it can not run.
     */
    suspend fun ensureRunning(selectedModelId: String, onStatus: (String) -> Unit): String? {
        val id = selectedModelId.substringAfterLast('/')
        val now = _server.value
        if (now is Server.Running && now.id == id && withContext(Dispatchers.IO) { pidAlive() != null && healthy() }) return null
        val m = _installed.value.firstOrNull { it.id == id } ?: return L.offlineAi.chatModelMissing
        if (serverJob?.isActive != true) {
            _server.value = Server.Starting(m.id, m.name, L.offlineAi.loadingModel)
            start(m)
        }
        val deadline = System.currentTimeMillis() + 420_000
        while (System.currentTimeMillis() < deadline) {
            when (val s = _server.value) {
                is Server.Running -> if (s.id == id) { delay(1500); return null }
                is Server.Failed -> return s.message
                is Server.Starting -> onStatus(s.line)
                is Server.Installing -> onStatus(s.line)
                Server.Stopped -> onStatus(L.offlineAi.loadingModel)
            }
            // another model was still loading: once it is up, switch to this one
            if (serverJob?.isActive != true && (_server.value as? Server.Running)?.id.let { it != null && it != id }) {
                _server.value = Server.Starting(m.id, m.name, L.offlineAi.loadingModel)
                start(m)
            }
            delay(1000)
        }
        return L.offlineAi.serverTimeout
    }

    /**
     * Threads for llama.cpp: the phone's fast cores only. Its default (every core) makes the fast cores wait for the
     * slow ones at each step, which on big.LITTLE phones is much slower than the fast cores alone.
     */
    private fun fastCores(): Int {
        val all = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val freqs = (0 until all).mapNotNull { i ->
            runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
        }
        if (freqs.size < 2) return (all / 2).coerceIn(2, 4)
        val top = freqs.max()
        return freqs.count { it >= top * 0.75 }.coerceIn(2, 8).coerceAtMost(all)
    }

    /** What this phone's llama-server accepts (its --help), read once per start: options are only added when known. */
    private suspend fun serverHelp(): String =
        runCatching { sh("llama-server --help 2>&1 | head -c 300000", 30).output }.getOrDefault("")

    private fun appendLog(line: String) = _log.update { (it + line).takeLast(300) }

    // ------------------------------------------------------------------ catalog

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).followRedirects(true).build()
    }

    private fun parseCatalog(text: String) {
        val o = JSONObject(text)
        val arr = o.optJSONArray("models") ?: JSONArray()
        _catalog.value = (0 until arr.length()).mapNotNull { Model.from(arr.optJSONObject(it)) }
        _catalogState.value = CatalogState.Ready(o.optString("updated"))
    }

    /** Fetches the model list from Ai'sHub's GitHub release. */
    fun refreshCatalog() {
        scope.launch {
            if (_catalog.value.isEmpty()) _catalogState.value = CatalogState.Loading
            try {
                val text = http.newCall(Request.Builder().url(CATALOG_URL).build()).execute().use { r ->
                    if (r.code == 404) throw IOException(L.offlineAi.catalogNotPublished)
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    r.body?.string().orEmpty()
                }
                parseCatalog(text)
                sp?.edit()?.putString("catalog", text)?.apply()
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                // the last list stays usable offline
                _catalogState.value = if (_catalog.value.isNotEmpty()) CatalogState.Ready(L.offlineAi.savedList) else CatalogState.Failed(msg)
            }
        }
    }

    // ------------------------------------------------------------------ installed models

    private fun modelDir(id: String) = File(modelsDir(), id)

    private fun rescanInstalled() {
        val dirs = modelsDir().listFiles()?.filter { File(it, ".complete").isFile } ?: emptyList()
        _installed.value = dirs.mapNotNull { d -> runCatching { Model.from(JSONObject(File(d, "entry.json").readText())) }.getOrNull() }
            .sortedBy { it.name.lowercase() }
        // the chat's model picker reads OpenCode's provider: publish the set that is actually downloaded
        // (a finished download shows up at once, a deleted model disappears, a restart lists them all)
        scope.launch { runCatching { connectOpenCode(null, _contextSize.value) } }
    }

    fun isInstalled(id: String) = _installed.value.any { it.id == id }

    fun delete(id: String) {
        scope.launch {
            val s = _server.value
            if ((s is Server.Running && s.id == id) || (s is Server.Starting && s.id == id)) stopNow()
            if (_download.value?.id == id) downloadJob?.cancel()
            modelDir(id).deleteRecursively()
            rescanInstalled()
        }
    }

    /** Bytes of a started download kept on disk (it resumes from there). */
    fun partialBytes(id: String): Long =
        modelDir(id).listFiles()?.filter { it.name.endsWith(".download") || (it.isFile && it.name.endsWith(".gguf")) }?.sumOf { it.length() } ?: 0L

    // ------------------------------------------------------------------ download

    fun download(m: Model) {
        if (downloadJob?.isActive == true) return
        _downloadError.value = null
        downloadJob = scope.launch {
            val dir = modelDir(m.id).also { it.mkdirs() }
            try {
                val have = partialBytes(m.id)
                val need = (m.totalSize - have).coerceAtLeast(0) + 200L * 1024 * 1024
                if (m.totalSize > 0 && freeBytes() < need) {
                    throw IOException(L.offlineAi.notEnoughSpace(StorageSpace.format(need), StorageSpace.format(freeBytes())))
                }
                val files = listOfNotNull(m.model, m.mmproj)
                val total = m.totalSize
                var base = 0L
                _download.value = Download(m.id, m.name, have, total)
                for (f in files) {
                    val target = File(dir, f.file)
                    if (!target.isFile || (f.size > 0 && target.length() != f.size)) {
                        fetch(f, File(dir, f.file + ".download"), target) { done, verifying ->
                            _download.value = Download(m.id, m.name, base + done, total, verifying)
                        }
                    }
                    base += target.length()
                }
                File(dir, "entry.json").writeText(m.toJson().toString(2))
                File(dir, ".complete").writeText(m.id)
                rescanInstalled()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _downloadError.value = m.id to (if (StorageSpace.isOutOfSpace(e)) StorageSpace.outOfSpaceMessage() else e.message ?: e.javaClass.simpleName)
            } finally {
                _download.value = null
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        _download.value = null
    }

    /** Downloads [f] (all its parts, one after another) into [tmp], resuming, then checks it and moves it to [target]. */
    private suspend fun fetch(f: ModelFile, tmp: File, target: File, progress: (Long, Boolean) -> Unit) {
        var have = tmp.length()
        if (f.size > 0 && have > f.size) { tmp.delete(); have = 0 }
        var partStart = 0L
        val buf = ByteArray(256 * 1024)
        for ((index, p) in f.parts.withIndex()) {
            val known = p.size > 0
            val partEnd = if (known) partStart + p.size else Long.MAX_VALUE
            if (known && have >= partEnd) { partStart = partEnd; continue }
            // an unknown-size part is only resumable when it is the last one
            if (!known && index < f.parts.size - 1) error("Part ${index + 1} has no size")
            val offset = have - partStart
            val req = Request.Builder().url(p.url).apply { if (offset > 0) header("Range", "bytes=$offset-") }.build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 416 && !known) return@use // already complete
                if (!resp.isSuccessful) throw IOException(L.offlineAi.downloadFailedHttp(resp.code))
                val body = resp.body ?: throw IOException(L.offlineAi.downloadFailedHttp(resp.code))
                body.byteStream().use { input ->
                    // the server ignored the range: skip what we already have
                    if (offset > 0 && resp.code == 200) {
                        var skip = offset
                        while (skip > 0) {
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), skip).toInt())
                            if (n < 0) throw IOException("Download ended early")
                            skip -= n
                        }
                    }
                    FileOutputStream(tmp, true).use { out ->
                        var shown = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            have += n
                            if (have - shown > 512 * 1024) { shown = have; progress(have, false) }
                        }
                    }
                }
            }
            if (known && have != partEnd) throw IOException(L.offlineAi.downloadIncomplete)
            partStart = if (known) partEnd else have
        }
        if (f.size > 0 && tmp.length() != f.size) throw IOException(L.offlineAi.downloadIncomplete)
        if (f.sha256.length == 64) {
            progress(have, true)
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(tmp).use { input ->
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            if (!sha.equals(f.sha256, ignoreCase = true)) {
                tmp.delete()
                throw IOException(L.offlineAi.checksumMismatch)
            }
        }
        target.delete()
        if (!tmp.renameTo(target)) throw IOException("Couldn't move ${f.file} into place")
    }

    /** A model from any direct GGUF link (and an optional mmproj link for photos/audio). */
    fun addCustom(url: String, mmprojUrl: String?, vision: Boolean, audio: Boolean, tools: Boolean): String? {
        val u = url.trim()
        if (!u.startsWith("https://")) return L.offlineAi.linkMustBeHttps
        val file = u.substringBefore('?').substringAfterLast('/').takeIf { it.endsWith(".gguf", true) } ?: return L.offlineAi.linkMustBeGguf
        val mm = mmprojUrl?.trim()?.takeIf { it.isNotBlank() }
        val mmFile = mm?.let {
            if (!it.startsWith("https://")) return L.offlineAi.linkMustBeHttps
            it.substringBefore('?').substringAfterLast('/').takeIf { n -> n.endsWith(".gguf", true) } ?: return L.offlineAi.linkMustBeGguf
        }
        val id = "custom-" + file.removeSuffix(".gguf").lowercase().replace(Regex("[^a-z0-9._-]"), "-").take(48)
        val caps = buildSet {
            add("chat"); if (tools) add("tools")
            if (vision && mmFile != null) { add("vision"); add("video") }
            if (audio && mmFile != null) add("audio")
        }
        val m = Model(
            id = id, name = file.removeSuffix(".gguf"), summary = L.offlineAi.customSummary, caps = caps, recommended = false,
            ramGb = 0.0, context = 8192, source = u, license = "",
            model = ModelFile(file, -1, "", listOf(Part(u, -1))),
            mmproj = if (mm != null && mmFile != null) ModelFile(if (mmFile.startsWith("mmproj")) mmFile else "mmproj-$mmFile", -1, "", listOf(Part(mm, -1))) else null
        )
        download(m)
        return null
    }

    // ------------------------------------------------------------------ the server

    private fun llamaServer() = File(LocalEnvironmentManager.getBinDir(ctx()), "llama-server")
    fun runtimeInstalled(): Boolean = app != null && llamaServer().isFile

    private suspend fun sh(command: String, timeout: Long = 60, onLine: ((String) -> Unit)? = null) =
        LocalEnvironmentManager.executeCommand(command, ctx(), timeoutSeconds = timeout, customEnv = mapOf("DEBIAN_FRONTEND" to "noninteractive"), onOutputLine = onLine)

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private fun pidAlive(): Int? {
        val pid = runCatching { pidFile().readText().trim().toInt() }.getOrNull() ?: return null
        return pid.takeIf { File("/proc/$it").exists() && runCatching { File("/proc/$it/cmdline").readText().contains("llama-server") }.getOrDefault(true) }
    }

    private fun healthy(): Boolean = try {
        OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).build()
            .newCall(Request.Builder().url("http://127.0.0.1:$PORT/health").build()).execute().use { it.code == 200 }
    } catch (_: Exception) { false }

    private fun readEnv(): Map<String, String> = runCatching {
        envFile().readLines().mapNotNull { l -> l.substringAfter("export ", l).split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1].trim('\'') } }.toMap()
    }.getOrDefault(emptyMap())

    /** After the app restarts: a server still running from before shows as running. */
    private fun detectRunning() {
        if (pidAlive() != null && healthy()) {
            val env = readEnv()
            val id = env["OFFLINE_AI_MODEL"].orEmpty()
            _server.value = Server.Running(id, env["OFFLINE_AI_NAME"].orEmpty(), null)
            // started by an older version, with slower options: start it again with the current ones
            if (env["OFFLINE_AI_TUNING"] != TUNING.toString()) _installed.value.firstOrNull { it.id == id }?.let { start(it) }
        }
    }

    /**
     * A server that dies after startup (the system kills it when the phone needs RAM) must not stay
     * "Running" on the screens while the picker already says "server stopped": pid death is immediate,
     * a process that stops answering /health needs a couple of misses (a busy llama can be slow).
     * Failed carries the reason from the log, so the screen shows why and the next send restarts it.
     */
    private fun watchServer() {
        scope.launch {
            var unhealthy = 0
            while (true) {
                delay(5_000)
                if (_server.value !is Server.Running) { unhealthy = 0; continue }
                if (pidAlive() == null) {
                    if (_server.value !is Server.Running) continue
                    val lines = runCatching { logFile().readLines().takeLast(25) }.getOrDefault(emptyList())
                    lines.forEach { appendLog(it) }
                    val reason = (lines.lastOrNull { it.contains("error", true) || it.contains("failed", true) }
                        ?: lines.lastOrNull().orEmpty()).take(200)
                    unhealthy = 0
                    _server.value = Server.Failed("The model server stopped" + (if (reason.isNotBlank()) ": $reason" else ""))
                    continue
                }
                if (healthy()) { unhealthy = 0; continue }
                unhealthy++
                if (unhealthy >= 2) {
                    if (_server.value !is Server.Running) continue
                    unhealthy = 0
                    _server.value = Server.Failed("The model server stopped answering")
                }
            }
        }
    }

    fun start(m: Model) {
        if (serverJob?.isActive == true) return
        serverJob = scope.launch {
            _log.value = emptyList()
            try {
                if (!LocalEnvironmentManager.isTermuxInstalled(ctx())) throw IOException(L.offlineAi.environmentMissing)
                if (!llamaServer().isFile) {
                    _server.value = Server.Installing(L.offlineAi.installingRuntime)
                    val cmd = "apt-get update && pkg install -y llama-cpp"
                    appendLog("$ $cmd")
                    val r = sh(cmd, 1500) { line -> if (line.isNotBlank()) { appendLog(line); _server.value = Server.Installing(line.take(120)) } }
                    if (!llamaServer().isFile) throw IOException(L.offlineAi.runtimeInstallFailed(r.exitCode))
                }
                stopNow()
                clearPort()
                val dir = modelDir(m.id)
                val modelPath = File(dir, m.model.file).absolutePath
                // a model bigger than what the phone can hold freezes the whole device while it loads —
                // the kernel thrashes before the server can answer — so refuse it with a clear card instead
                val modelBytes = File(modelPath).length()
                val ramGb = deviceRamGb()
                val limitGb = maxOf(ramGb - 5.0, ramGb * 0.45)
                if (modelBytes > 0 && modelBytes / 1_073_741_824.0 > limitGb) throw IOException(
                    L.offlineAi.modelTooBig(
                        (modelBytes / 1_073_741_824.0 * 10).toLong() / 10.0,
                        (ramGb * 10).toLong() / 10.0
                    )
                )
                val mmPath = m.mmproj?.let { File(dir, it.file) }?.takeIf { it.isFile }?.absolutePath
                val ctxSize = _contextSize.value
                val caps = m.caps.joinToString(",")
                envFile().writeText(buildString {
                    append("export OFFLINE_AI_PORT=$PORT\n")
                    append("export OFFLINE_AI_MODEL=${q(m.id)}\n")
                    append("export OFFLINE_AI_NAME=${q(m.name)}\n")
                    append("export OFFLINE_AI_CAPS=${q(caps)}\n")
                    append("export OFFLINE_AI_CONTEXT=$ctxSize\n")
                    append("export OFFLINE_AI_URL=${q(BASE_URL)}\n")
                    append("export OFFLINE_AI_TUNING=$TUNING\n")
                })
                val help = serverHelp()
                val threads = fastCores()
                val args = buildString {
                    append("llama-server -m ${q(modelPath)}")
                    if (mmPath != null) append(" --mmproj ${q(mmPath)}")
                    append(" --host 127.0.0.1 --port $PORT -c $ctxSize --alias ${q(m.id)} --jinja")
                    // the fast cores only, for answering and for reading the prompt
                    append(" -t $threads")
                    if ("--threads-batch" in help) append(" -tb $threads")
                    // thinking off: the model answers at once instead of first writing (hidden) thoughts.
                    // Quick replies also forces it off — its promise is answers in seconds, and a thinking
                    // model spends tens of seconds on hidden thoughts before the first visible word
                    if (!_thinking.value || _quick.value) when {
                        "--reasoning " in help || "--reasoning," in help || "-rea," in help -> append(" --reasoning off")
                        "--reasoning-budget" in help -> append(" --reasoning-budget 0")
                    }
                    // reuse what was already read of a chat when only its end changed
                    if ("--cache-reuse" in help) append(" --cache-reuse 256")
                    // the saved prompts kept in RAM (default several GB, too much for a phone)
                    if ("--cache-ram" in help) append(" --cache-ram 1024")
                }
                _server.value = Server.Starting(m.id, m.name, L.offlineAi.loadingModel)
                appendLog("$ $args")
                // llama-server's progress sits in its stdout buffer when redirected to a file — the screen then
                // shows the same sentence until the process ends (a dead one flushed, which is why errors were
                // visible but a live load was not). stdbuf -o0 writes through; absent stdbuf: plain run.
                val stdbuf = if (sh("command -v stdbuf >/dev/null 2>&1 && echo yes || echo no", 5).output.trim() == "yes") "stdbuf -o0 " else ""
                // loading reads gigabytes from storage: at low CPU/IO priority the phone stays usable
                // while it happens instead of freezing under the loader's own throughput
                val ionice = if (sh("command -v ionice >/dev/null 2>&1 && echo yes || echo no", 5).output.trim() == "yes") "ionice -c2 -n7 " else ""
                val launch = "cd \"\$HOME\" && nohup nice -n15 $ionice$stdbuf$args > ${q(logFile().absolutePath)} 2>&1 < /dev/null & echo \$! > ${q(pidFile().absolutePath)}"
                sh(launch, 20)
                // loading a few GB from storage can take a minute on a phone
                var started = System.currentTimeMillis()
                var lastLine = ""
                var retriedPort = false
                while (true) {
                    delay(1000)
                    val elapsed = (System.currentTimeMillis() - started) / 1000
                    val tail = runCatching { logFile().readLines().takeLast(6) }.getOrDefault(emptyList())
                    // a ticking second count: loading takes a while and the first server lines can sit in its
                    // buffer, so without this the screen looks frozen on the same sentence
                    val live = (tail.lastOrNull { it.isNotBlank() } ?: L.offlineAi.loadingModel) + "  · ${elapsed}s"
                    if (live != lastLine) { lastLine = live; _server.value = Server.Starting(m.id, m.name, live.take(140)) }
                    if (healthy()) break
                    if (pidAlive() == null) {
                        val lines = runCatching { logFile().readLines().takeLast(25) }.getOrDefault(emptyList())
                        lines.forEach { appendLog(it) }
                        // the useful line for a busy port names the bind/errno, not the generic HTTP exit after it
                        val reason = (lines.lastOrNull { l -> listOf("bind", "address", "errno", "listen").any { l.contains(it, true) } }
                            ?: lines.lastOrNull { it.contains("error", true) || it.contains("failed", true) }
                            ?: lines.lastOrNull().orEmpty())
                        val portClash = listOf("http server", "bind", "errno", "address").any { reason.contains(it, true) }
                        if (portClash && !retriedPort) {
                            retriedPort = true
                            appendLog("port $PORT was busy — clearing it and starting once more")
                            clearPort()
                            sh(launch, 20)
                            started = System.currentTimeMillis()
                            lastLine = ""
                            continue
                        }
                        throw IOException(L.offlineAi.serverStopped(reason.take(200)))
                    }
                    if (System.currentTimeMillis() - started > 300_000) throw IOException(L.offlineAi.serverTimeout)
                }
                appendLog("✓ ${m.name} → $BASE_URL")
                val note = connectOpenCode(m, ctxSize)
                _server.value = Server.Running(m.id, m.name, note)
                sp?.edit()?.putString("last_model", m.id)?.apply()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _server.value = Server.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /**
     * Frees the server port before a start. A nohup'd llama-server from an earlier run outlives the app, and a
     * stale pid file can point at an already-recycled pid (killing the wrong process): the new server then dies
     * in under a second with "exiting due to HTTP server error" — kill by pattern and by whatever holds the port.
     */
    private suspend fun clearPort() {
        sh(
            "pkill -9 -f llama-server 2>/dev/null; sleep 1; " +
                "for p in \$(ss -lptn 'sport = :$PORT' 2>/dev/null | grep -o 'pid=[0-9]*' | cut -d= -f2); do kill -9 \$p 2>/dev/null; done; true",
            15
        )
    }

    fun stop() {
        serverJob?.cancel()
        scope.launch { stopNow() }
    }

    private suspend fun stopNow() {
        val pid = pidAlive()
        if (pid != null) {
            sh("kill $pid 2>/dev/null; sleep 1; kill -9 $pid 2>/dev/null; true", 15)
        }
        pidFile().delete()
        _server.value = Server.Stopped
    }

    /**
     * Adds (or updates) OpenCode's "Offline AI (this phone)" provider with EVERY model downloaded to this phone — so
     * all of them show in the chat's model picker, not only whichever one happens to be running ([first] leads the
     * list). Kept in step by [rescanInstalled] on every download, delete and start. A note for the screen.
     */
    private suspend fun connectOpenCode(first: Model?, ctxSize: Int): String = withContext(Dispatchers.IO) {
        if (remote) return@withContext L.offlineAi.openCodeOnServer
        val client = OpenCodeBridgeClient()
        val existing = client.customProviders().getOrNull()?.firstOrNull { it.base_url.trimEnd('/') == BASE_URL || it.name == PROVIDER_NAME }
        val installed = _installed.value
        if (installed.isEmpty() && existing == null) return@withContext ""
        val order = listOfNotNull(first?.takeIf { f -> installed.any { it.id == f.id } }) +
            installed.filter { it.id != first?.id }
        val models = order.map { m ->
            OpenCodeCustomModel(
                id = m.id, name = "${m.name} (offline)", context_length = ctxSize.toLong(), max_output_tokens = 4096,
                // thinking on (and Quick replies off): its thoughts stream in the chat; Quick replies: no tools
                // and no thinking, so the prompt stays short and the answer starts at once
                reasoning = _thinking.value && !_quick.value, no_tools = !m.agent || _quick.value, images = m.vision
            )
        }
        val p = (existing ?: OpenCodeCustomProvider()).copy(
            name = PROVIDER_NAME, kind = "openai", base_url = BASE_URL, api_key = if (existing?.has_api_key == true) null else "offline",
            models = models
        )
        client.saveCustomProvider(p).fold(
            onSuccess = {
                // capabilities.tools=false lives in OPENCODE_CONFIG; a running server only re-reads
                // that on a full restart (location/reload alone leaves the old tool list live →
                // offline chats still run tools and hang on the no-tools model)
                if (first != null && models.any { it.no_tools }) {
                    client.restart().onFailure {
                        Log.w("OfflineAi", "could not restart OpenCode after saving no_tools: ${it.message}")
                    }
                }
                if (first != null) L.offlineAi.openCodeReady("${first.name} (offline)") else ""
            },
            onFailure = { L.offlineAi.openCodeFailed(it.message ?: "") }
        )
    }

    // ------------------------------------------------------------------ photo, video and audio tools

    private fun refreshTools() {
        val bin = LocalEnvironmentManager.getBinDir(ctx())
        _toolsInstalled.value = helperFile().isFile && File(bin, "ffmpeg").isFile && File(bin, "jq").isFile
        // keep the helper current after an app update
        if (helperFile().isFile) runCatching { writeHelper() }
    }

    fun installTools() {
        if (toolsJob?.isActive == true) return
        toolsJob = scope.launch {
            _toolsBusy.value = true
            _toolsLog.value = emptyList()
            try {
                val cmd = "apt-get update && pkg install -y ffmpeg imagemagick sox espeak jq curl"
                _toolsLog.update { it + "$ $cmd" }
                val r = sh(cmd, 1800) { line -> if (line.isNotBlank()) _toolsLog.update { (it + line).takeLast(300) } }
                writeHelper()
                refreshTools()
                _toolsLog.update { it + if (_toolsInstalled.value) "✓ offline-ai, ffmpeg, ImageMagick, SoX, eSpeak" else L.offlineAi.toolsFailed(r.exitCode) }
            } catch (e: Exception) {
                _toolsLog.update { it + (e.message ?: e.javaClass.simpleName) }
            } finally {
                _toolsBusy.value = false
            }
        }
    }

    private fun writeHelper() {
        val prefix = LocalEnvironmentManager.getPrefixDir(ctx()).absolutePath
        val text = ctx().assets.open("offline-ai/offline-ai.sh").bufferedReader().use { it.readText() }
            .replace("{{PREFIX}}", prefix)
        val f = helperFile()
        if (!f.isFile || f.readText() != text) {
            f.writeText(text)
            f.setExecutable(true, false)
        }
    }

    // ------------------------------------------------------------------ what agents are told

    /** First-message section for agents on this phone: the offline model and the media commands. Null when there is nothing. */
    fun promptSection(): String? {
        if (app == null || remote) return null
        val s = _server.value
        val tools = _toolsInstalled.value
        return buildString {
            append("## Offline AI and media tools on this phone (AiShub)\n")
            if (s is Server.Running) {
                val caps = readEnv()["OFFLINE_AI_CAPS"].orEmpty()
                append("- An offline model runs on this phone: ${s.name}, OpenAI-compatible at $BASE_URL (no internet needed; can: $caps).\n")
            } else {
                append("- An offline model can run on this phone (the user starts it in Settings → Offline AI); `offline-ai status` tells whether it is on.\n")
            }
            if (tools) {
                append("- Understanding media with it: `offline-ai see <image> [question]`, `offline-ai hear <audio> [instruction]` (transcribe/translate), `offline-ai watch <video> [question]`, `offline-ai ask <prompt>`, `offline-ai say <text> [out.wav]` (offline speech).\n")
                append("- Editing media: `ffmpeg`/`ffprobe` (video, audio), ImageMagick `magick` (photos), `sox` (audio), `espeak` (text to speech).")
            } else {
                append("- Photo, video and audio tools (`offline-ai`, ffmpeg, SoX, eSpeak) are not installed yet: tell the user to open Settings → Offline AI and tap Install under \"Photo, video and audio tools\".")
            }
        }
    }
}
