package com.aishub.data.media

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import com.aishub.data.local.LocalEnvironmentManager
import com.aishub.data.preferences.AuthPreferences
import com.aishub.i18n.L
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Making pictures with AI: free no-sign-up models (Pollinations) and the whole ComfyUI hub
 * (api.comfy.org, the user's own API key, 200+ image/video/audio models). Agents create media in chat with the
 * `image-gen` command (assets); results save under ~/.aishub/image-studio/out.
 */
object ImageStudio {
    private const val PREFS = "image_studio"
    private const val FREE_BASE = "https://image.pollinations.ai/prompt/"
    /** Free video/audio (Pollinations gen, anonymous free models; images stay on the classic keyless endpoint). */
    private const val FREE_GEN = "https://gen.pollinations.ai"
    private const val API = "https://api.comfy.org"
    const val KEYS_PAGE = "https://platform.comfy.org/profile/api-keys"
    const val BILLING_PAGE = "https://platform.comfy.org/settings/billing"

    enum class Kind { IMAGE, VIDEO, AUDIO }
    data class Model(val id: String, val name: String, val provider: String, val inputs: List<String>, val kinds: List<String>)
    data class Result(val file: File, val kind: Kind, val model: String?)

    private var app: Context? = null
    private var sp: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS).build()
    }
    /** Free video/audio renders can take minutes; the image endpoint stays on [http]. */
    private val freeMedia by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(600, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS).build()
    }
    private val download by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(600, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS).build()
    }

    private val _models = MutableStateFlow<List<Model>>(emptyList())
    val models: StateFlow<List<Model>> = _models.asStateFlow()

    private val _apiKeySet = MutableStateFlow(false)
    val apiKeySet: StateFlow<Boolean> = _apiKeySet.asStateFlow()

    private val _freeBusy = MutableStateFlow(false)
    val freeBusy: StateFlow<Boolean> = _freeBusy.asStateFlow()
    private val _freeResult = MutableStateFlow<Result?>(null)
    val freeResult: StateFlow<Result?> = _freeResult.asStateFlow()
    private val _freeError = MutableStateFlow<String?>(null)
    val freeError: StateFlow<String?> = _freeError.asStateFlow()
    private val _retryAfter = MutableStateFlow(0)
    /** Seconds until the free service allows the next picture (0 = now). */
    val retryAfter: StateFlow<Int> = _retryAfter.asStateFlow()

    private val _hubBusy = MutableStateFlow(false)
    val hubBusy: StateFlow<Boolean> = _hubBusy.asStateFlow()
    private val _stage = MutableStateFlow<String?>(null)
    val stage: StateFlow<String?> = _stage.asStateFlow()
    private val _hubResult = MutableStateFlow<Result?>(null)
    val hubResult: StateFlow<Result?> = _hubResult.asStateFlow()
    private val _hubError = MutableStateFlow<String?>(null)
    val hubError: StateFlow<String?> = _hubError.asStateFlow()

    private val _toolsReady = MutableStateFlow(false)
    val toolsReady: StateFlow<Boolean> = _toolsReady.asStateFlow()
    private val _toolsBusy = MutableStateFlow(false)
    val toolsBusy: StateFlow<Boolean> = _toolsBusy.asStateFlow()
    private val _toolsLog = MutableStateFlow<List<String>>(emptyList())
    val toolsLog: StateFlow<List<String>> = _toolsLog.asStateFlow()

    private var freeJob: Job? = null
    private var hubJob: Job? = null
    private var toolsJob: Job? = null
    private var retryJob: Job? = null
    private var freeCall: okhttp3.Call? = null
    private var hubCall: okhttp3.Call? = null
    @Volatile private var cancelUrl: String? = null
    @Volatile private var cancelled = false
    private val openapiCache = mutableMapOf<String, JSONObject?>()
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    val remote: Boolean get() = AuthPreferences.currentRemoteMode

    fun init(context: Context) {
        if (app != null) return
        val a = context.applicationContext
        app = a
        val p = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        sp = p
        _apiKeySet.value = !p.getString("api_key", null).isNullOrBlank()
        _lastModel.value = p.getString("last_model", "") ?: ""
        scope.launch {
            loadCatalog()
            refreshTools()
            if (_apiKeySet.value) writeShellConfig(p.getString("api_key", null))
            // ChatGPT-style: agents generate in chat with image-gen — install it without a Settings page.
            if (!_toolsReady.value && !remote) installTools()
        }
    }

    private fun ctx(): Context = app ?: error("ImageStudio.init was not called")
    private fun home(): File = LocalEnvironmentManager.getHomeDir(ctx())
    private fun stateDir(): File = File(home(), ".aishub/image-studio")
    fun outDir(): File = File(stateDir(), "out").apply { mkdirs() }

    private val _lastModel = MutableStateFlow("")
    val lastModel: StateFlow<String> = _lastModel.asStateFlow()
    fun rememberModel(id: String) {
        _lastModel.value = id
        sp?.edit()?.putString("last_model", id)?.apply()
    }

    // ------------------------------------------------------------------ catalog

    private fun loadCatalog() {
        val text = runCatching {
            ctx().assets.open("image-studio/models.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return
        val arr = runCatching { JSONObject(text).getJSONArray("models") }.getOrNull() ?: return
        val list = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                val kinds = o.optJSONArray("kinds")?.let { ja ->
                    (0 until ja.length()).mapNotNull { ja.optString(it).takeIf(String::isNotBlank) }
                } ?: emptyList()
                add(
                    Model(
                        id = id,
                        name = o.optString("name").ifBlank { id },
                        provider = o.optString("provider"),
                        inputs = o.optString("inputs").split(',').map(String::trim).filter(String::isNotBlank),
                        kinds = kinds
                    )
                )
            }
        }
        _models.value = list
        // the shell's `image-gen models` reads this flat copy
        runCatching {
            stateDir().mkdirs()
            File(stateDir(), "models.txt").writeText(
                list.filter { "text" in it.inputs }
                    .joinToString("\n") { "${it.id}\t${it.name}\t${it.kinds.joinToString(",")}" }
            )
        }
    }

    // ------------------------------------------------------------------ API key

    fun setApiKey(raw: String, onDone: (Boolean, String?) -> Unit) {
        val key = raw.trim()
        if (key.isEmpty()) { onDone(false, L.imageStudio.needKey); return }
        scope.launch {
            try {
                http.newCall(Request.Builder().url("$API/v2/models?limit=1").header("X-API-Key", key).build())
                    .execute().use { r ->
                        when {
                            r.isSuccessful -> {
                                sp?.edit()?.putString("api_key", key)?.apply()
                                _apiKeySet.value = true
                                writeShellConfig(key)
                                onDone(true, null)
                            }
                            r.code == 401 || r.code == 403 -> onDone(false, L.imageStudio.badKey)
                            else -> onDone(false, L.imageStudio.keyCheckFailed(r.code))
                        }
                    }
            } catch (_: IOException) {
                onDone(false, L.imageStudio.noNetwork)
            }
        }
    }

    fun clearApiKey() {
        sp?.edit()?.remove("api_key")?.apply()
        _apiKeySet.value = false
        runCatching { File(stateDir(), "config").delete() }
    }

    private fun writeShellConfig(key: String?) = runCatching {
        stateDir().mkdirs()
        val f = File(stateDir(), "config")
        if (key.isNullOrBlank()) f.delete() else f.writeText("COMFY_KEY=${q(key)}\n")
    }

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    // ------------------------------------------------------------------ free tier (Pollinations)

    /**
     * Free generation with no sign-up. [kind] is "image" (classic keyless FLUX endpoint), "video" or "audio"
     * (Pollinations gen — anonymous free models; a 401/402 says the free slot needs a free key or the hub).
     */
    fun generateFree(prompt: String, model: String, aspect: String, kind: String = "image") {
        if (_freeBusy.value || _retryAfter.value > 0) return
        val p = prompt.trim()
        if (p.isEmpty()) { _freeError.value = L.imageStudio.needPrompt; return }
        val want = when (kind) {
            "video" -> Kind.VIDEO
            "audio" -> Kind.AUDIO
            else -> Kind.IMAGE
        }
        val (w, h) = when (aspect) {
            "16:9" -> 1280 to 720
            "9:16" -> 720 to 1280
            "4:3" -> 1024 to 768
            else -> 1024 to 1024
        }
        _freeBusy.value = true
        _freeError.value = null
        cancelled = false
        freeJob = scope.launch {
            try {
                val enc = URLEncoder.encode(p, "UTF-8").replace("+", "%20")
                val seed = (System.currentTimeMillis() % 1_000_000).toInt()
                val url = when (want) {
                    Kind.IMAGE -> "$FREE_BASE$enc?width=$w&height=$h&model=$model&seed=$seed&nologo=true"
                    // video/audio: Pollinations gen (anonymous free models; longer wait for a render)
                    else -> "$FREE_GEN/${if (want == Kind.VIDEO) "video" else "audio"}/$enc?seed=$seed"
                }
                val client = if (want == Kind.IMAGE) http else freeMedia
                val call = client.newCall(Request.Builder().url(url).build())
                freeCall = call
                call.execute().use { r ->
                    when {
                        r.code == 401 || r.code == 402 -> {
                            if (r.code == 402) {
                                val secs = r.header("Retry-After")?.trim()?.toIntOrNull() ?: 45
                                if (secs in 1..600) startRetryCountdown(secs)
                                _freeError.value = L.imageStudio.rateLimited(secs.coerceIn(1, 600))
                            } else {
                                _freeError.value = L.imageStudio.freeNeedsKey
                            }
                        }
                        !r.isSuccessful -> _freeError.value = L.imageStudio.freeError(r.code)
                        else -> {
                            val ct = r.header("Content-Type").orEmpty().lowercase()
                            val bytes = r.body?.bytes()
                            val okType = when (want) {
                                Kind.IMAGE -> ct.startsWith("image") || ct.isEmpty()
                                Kind.VIDEO -> ct.startsWith("video") || ct.startsWith("application/json") || ct.isEmpty()
                                Kind.AUDIO -> ct.startsWith("audio") || ct.startsWith("application/json") || ct.isEmpty()
                            }
                            if (bytes == null || bytes.isEmpty() || !okType) {
                                _freeError.value = L.imageStudio.freeUnexpected
                            } else {
                                // JSON body (async job or error) is not a media file — surface a clear message
                                val asText = if (ct.contains("json") || bytes.size < 2000 &&
                                    bytes.decodeToString(0, minOf(bytes.size, 64)).trimStart().startsWith("{")
                                ) bytes.decodeToString() else null
                                if (asText != null) {
                                    val needsKey = asText.contains("\"code\":401") || asText.contains("unauthorized") ||
                                        asText.contains("api key") || asText.contains("API key")
                                    _freeError.value = if (needsKey) L.imageStudio.freeNeedsKey
                                    else L.imageStudio.freeUnexpected
                                } else {
                                    val ext = extFor(ct.ifBlank {
                                        when (want) {
                                            Kind.VIDEO -> "video/mp4"
                                            Kind.AUDIO -> "audio/mpeg"
                                            else -> "image/jpeg"
                                        }
                                    }, "")
                                    val f = File(outDir(), "free-${System.currentTimeMillis()}.$ext")
                                    f.writeBytes(bytes)
                                    pruneOut()
                                    _freeResult.value = Result(f, want, null)
                                }
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                if (!cancelled) _freeError.value = L.imageStudio.noNetwork
            } finally {
                _freeBusy.value = false
                freeCall = null
                cancelled = false
            }
        }
    }

    private fun startRetryCountdown(seconds: Int) {
        retryJob?.cancel()
        _retryAfter.value = seconds.coerceIn(1, 600)
        retryJob = scope.launch {
            while (_retryAfter.value > 0) {
                delay(1000)
                _retryAfter.update { (it - 1).coerceAtLeast(0) }
            }
        }
    }

    // ------------------------------------------------------------------ ComfyUI hub (queued runs)

    fun generateHub(modelId: String, prompt: String) {
        if (_hubBusy.value) return
        val key = sp?.getString("api_key", null).orEmpty()
        if (key.isBlank()) { _hubError.value = L.imageStudio.needKey; return }
        val p = prompt.trim()
        if (p.isEmpty()) { _hubError.value = L.imageStudio.needPrompt; return }
        if (modelId.isBlank()) { _hubError.value = L.imageStudio.needModel; return }
        rememberModel(modelId)
        _hubBusy.value = true
        _hubError.value = null
        _hubResult.value = null
        _stage.value = L.imageStudio.queued
        cancelled = false
        cancelUrl = null
        hubJob = scope.launch {
            try {
                // the model's input shape differs per model: its own openapi.json first, then the two known shapes
                val bodies = bodiesFor(p, openapiBody(modelId, key, p))
                var accepted: JSONObject? = null
                var last422: String? = null
                for (body in bodies) {
                    when (val res = postRequest(modelId, key, body)) {
                        is Post.Ok -> { accepted = res.json; break }
                        is Post.Retry -> last422 = res.detail
                        is Post.Fail -> { if (res.message.isNotEmpty()) _hubError.value = res.message; return@launch }
                    }
                }
                val runObj = accepted ?: run {
                    _hubError.value = last422?.takeIf { it.isNotBlank() } ?: L.imageStudio.noResult
                    return@launch
                }
                val responseUrl = absUrl(runObj.optString("response_url"))
                val statusUrl = absUrl(runObj.optString("status_url"))
                cancelUrl = absUrl(runObj.optString("cancel_url")).ifBlank { null }
                if (responseUrl.isBlank()) { _hubError.value = L.imageStudio.noResult; return@launch }

                val deadline = System.currentTimeMillis() + 10 * 60_000L
                if (statusUrl.isNotBlank()) {
                    var waiting = true
                    while (waiting && !cancelled && System.currentTimeMillis() < deadline) {
                        when (val s = pollStatus(statusUrl, key)) {
                            Status.Done -> waiting = false
                            Status.Failed -> return@launch
                            Status.NoEndpoint -> waiting = false
                            is Status.Running -> {
                                _stage.value = if (s.queued) L.imageStudio.queued else L.imageStudio.running
                                delay(s.waitMs)
                            }
                        }
                    }
                    if (waiting) {
                        if (!cancelled) _hubError.value = L.imageStudio.timedOut
                        return@launch
                    }
                }

                // collect the result: 200 = the run's output, 202 = still running
                var media: Fetched.Media? = null
                var json: String? = null
                while (media == null && json == null && !cancelled && System.currentTimeMillis() < deadline) {
                    when (val f = fetchResult(responseUrl, key)) {
                        is Fetched.Media -> media = f
                        is Fetched.Json -> json = f.text
                        Fetched.StillRunning -> { _stage.value = L.imageStudio.running; delay(2000) }
                        is Fetched.Error -> { if (f.message.isNotEmpty()) _hubError.value = f.message; return@launch }
                    }
                }
                if (media == null && json == null) {
                    if (!cancelled) _hubError.value = L.imageStudio.timedOut
                    return@launch
                }

                var sourceUrl = ""
                val (bytes, mime) = when {
                    media != null -> media.bytes to media.contentType
                    else -> {
                        val m = findMediaUrl(json!!) ?: run {
                            if (!cancelled) _hubError.value = L.imageStudio.noResult
                            return@launch
                        }
                        sourceUrl = m
                        if (m.startsWith("data:")) {
                            val comma = m.indexOf(',')
                            val head = m.substring(5, comma.coerceAtLeast(5))
                            val mimeOfData = head.substringBefore(';').ifBlank { "application/octet-stream" }
                            val decoded = Base64.decode(m.substring(comma + 1), Base64.DEFAULT)
                            decoded to mimeOfData
                        } else {
                            val d = downloadUrl(m) ?: return@launch
                            d
                        }
                    }
                }
                if (bytes.isEmpty()) {
                    if (!cancelled) _hubError.value = L.imageStudio.noResult
                    return@launch
                }
                val kind = kindOf(mime, sourceUrl)
                val slug = modelId.substringAfterLast('/').replace(Regex("[^A-Za-z0-9_-]"), "-").take(40)
                val ext = extFor(mime, sourceUrl.ifBlank { bytesExt(bytes) })
                val f = File(outDir(), "$slug-${System.currentTimeMillis()}.$ext")
                f.writeBytes(bytes)
                pruneOut()
                _hubResult.value = Result(f, kind, modelId)
            } catch (e: IOException) {
                if (!cancelled) _hubError.value = L.imageStudio.noNetwork
            } finally {
                _hubBusy.value = false
                _stage.value = null
                hubCall = null
                cancelUrl = null
                cancelled = false
            }
        }
    }

    fun cancel() {
        cancelled = true
        freeCall?.cancel()
        hubCall?.cancel()
        freeJob?.cancel()
        hubJob?.cancel()
        val u = cancelUrl
        if (u != null) scope.launch {
            runCatching {
                http.newCall(Request.Builder().url(u).post("{}".toRequestBody(JSON_TYPE)).build()).execute().close()
            }
        }
        _freeBusy.value = false
        _hubBusy.value = false
        _stage.value = null
        _freeError.value = null
        _hubError.value = null
        retryJob?.cancel()
        _retryAfter.value = 0
    }

    private sealed interface Post {
        data class Ok(val json: JSONObject) : Post
        data class Retry(val detail: String) : Post
        data class Fail(val message: String) : Post
    }

    private fun postRequest(modelId: String, key: String, body: String): Post {
        val req = Request.Builder()
            .url("$API/v2/models/$modelId/requests")
            .header("X-API-Key", key)
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .post(body.toRequestBody(JSON_TYPE))
            .build()
        return try {
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                when {
                    r.code == 201 || r.isSuccessful ->
                        runCatching { JSONObject(text) }.fold({ Post.Ok(it) }, { Post.Fail("HTTP ${r.code}: empty body") })
                    r.code == 422 -> Post.Retry(detailOf(text))
                    r.code == 401 || r.code == 403 -> Post.Fail(L.imageStudio.badKey)
                    r.code == 402 -> Post.Fail(L.imageStudio.noCredits)
                    else -> Post.Fail("HTTP ${r.code}: ${detailOf(text)}")
                }
            }
        } catch (e: IOException) {
            if (cancelled) Post.Fail("") else Post.Fail(L.imageStudio.noNetwork)
        }
    }

    private sealed interface Status {
        object Done : Status
        /** Failed — [_hubError] is already set (or cancelled: stays null). */
        object Failed : Status
        /** The API sent no status endpoint: poll [Fetched] on response_url instead. */
        object NoEndpoint : Status
        data class Running(val queued: Boolean, val waitMs: Long) : Status
    }

    private fun pollStatus(url: String, key: String): Status = try {
        http.newCall(Request.Builder().url(url).header("X-API-Key", key).build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            when {
                r.code == 404 || r.code == 405 -> Status.NoEndpoint
                r.code == 401 || r.code == 403 -> { _hubError.value = L.imageStudio.badKey; Status.Failed }
                r.code == 402 -> { _hubError.value = L.imageStudio.noCredits; Status.Failed }
                !r.isSuccessful -> { _hubError.value = "HTTP ${r.code}: ${detailOf(text)}"; Status.Failed }
                else -> {
                    val st = runCatching { JSONObject(text).optString("status") }.getOrDefault("").uppercase()
                    val wait = r.header("Retry-After")?.trim()?.toIntOrNull()?.coerceIn(1, 30)?.times(1000L) ?: 2000L
                    when {
                        st.contains("COMPL") || st.contains("SUCCE") -> Status.Done
                        st.contains("FAIL") || st.contains("CANCEL") || st.contains("ERROR") -> {
                            _hubError.value = L.imageStudio.failed(detailOf(text).ifBlank { st })
                            Status.Failed
                        }
                        else -> Status.Running(st.contains("QUE"), wait)
                    }
                }
            }
        }
    } catch (e: IOException) {
        if (cancelled) Status.Failed else run {
            _hubError.value = L.imageStudio.noNetwork
            Status.Failed
        }
    }

    private sealed interface Fetched {
        data class Media(val bytes: ByteArray, val contentType: String) : Fetched
        data class Json(val text: String) : Fetched
        object StillRunning : Fetched
        data class Error(val message: String) : Fetched
    }

    private fun fetchResult(url: String, key: String): Fetched = try {
        download.newCall(Request.Builder().url(url).header("X-API-Key", key).build()).execute().use { r ->
            val ct = r.header("Content-Type").orEmpty().lowercase()
            when {
                r.code == 202 -> Fetched.StillRunning
                !r.isSuccessful -> Fetched.Error("HTTP ${r.code}: ${detailOf(r.body?.string().orEmpty())}")
                ct.startsWith("image/") || ct.startsWith("video/") || ct.startsWith("audio/") ->
                    Fetched.Media(r.body?.bytes() ?: ByteArray(0), ct)
                else -> Fetched.Json(r.body?.string().orEmpty())
            }
        }
    } catch (e: IOException) {
        if (cancelled) Fetched.Error("") else Fetched.Error(L.imageStudio.noNetwork)
    }

    /** Downloads a result URL the API pointed at; null sets [_hubError]. */
    private fun downloadUrl(url: String): Pair<ByteArray, String>? = try {
        val call = download.newCall(Request.Builder().url(url).build())
        hubCall = call
        call.execute().use { r ->
            if (!r.isSuccessful) {
                if (!cancelled) _hubError.value = "HTTP ${r.code}"
                null
            } else {
                (r.body?.bytes() ?: ByteArray(0)) to r.header("Content-Type").orEmpty().lowercase()
            }
        }
    } catch (e: IOException) {
        if (!cancelled) _hubError.value = L.imageStudio.noNetwork
        null
    }

    // ------------------------------------------------------------------ request bodies

    /** `{textField + required defaults}` from the model's openapi.json, or null when unavailable. */
    private fun openapiBody(modelId: String, key: String, prompt: String): String? {
        val doc = openapiDoc(modelId, key) ?: return null
        val schemas = mutableListOf<Pair<JSONObject, List<String>>>()
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    val props = node.optJSONObject("properties")
                    if (props != null) {
                        val required = node.optJSONArray("required")?.let { arr ->
                            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
                        } ?: emptyList()
                        schemas += props to required
                    }
                    node.keys().forEach { walk(node.get(it)) }
                }
                is JSONArray -> for (i in 0 until node.length()) walk(node.get(i))
            }
        }
        walk(doc)
        if (schemas.isEmpty()) return null
        val priority = listOf("prompt", "text", "instruction", "message", "caption")
        var field: String? = priority.firstOrNull { pr -> schemas.any { (props, _) -> props.has(pr) } }
        if (field == null) {
            field = schemas.asSequence()
                .flatMap { (props, required) -> required.asSequence().map { r -> r to props.optJSONObject(r) } }
                .firstOrNull { (_, spec) -> spec?.optString("type") == "string" }?.first
        }
        if (field == null) {
            field = schemas.asSequence()
                .flatMap { (props, _) -> props.keys().asSequence().map { n -> n to props.optJSONObject(n) } }
                .firstOrNull { (_, spec) -> spec?.optString("type") == "string" }?.first
        }
        if (field == null) return null
        return JSONObject().put(field, prompt).toString()
    }

    /** The bodies to try for one run: openapi-derived (when available), the prompt shape, the content shape. */
    private fun bodiesFor(prompt: String, openapi: String?): List<String> {
        val out = mutableListOf<String>()
        if (openapi != null) out += openapi
        val plain = JSONObject().put("prompt", prompt).toString()
        if (plain !in out) out += plain
        val content = JSONObject().put(
            "content",
            JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
        ).toString()
        if (content !in out) out += content
        return out
    }

    private fun openapiDoc(modelId: String, key: String): JSONObject? {
        synchronized(openapiCache) { if (openapiCache.containsKey(modelId)) return openapiCache[modelId] }
        val doc = try {
            http.newCall(
                Request.Builder().url("$API/v2/models/$modelId/openapi.json").header("X-API-Key", key).build()
            ).execute().use { r -> if (r.isSuccessful) runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrNull() else null }
        } catch (_: Exception) { null }
        synchronized(openapiCache) { openapiCache[modelId] = doc }
        return doc
    }

    private fun absUrl(u: String): String = when {
        u.isBlank() -> ""
        u.startsWith("http") -> u
        else -> API + if (u.startsWith("/")) u else "/$u"
    }

    private fun detailOf(text: String): String {
        if (text.isBlank()) return ""
        val j = runCatching { JSONObject(text) }.getOrNull() ?: return text.take(300)
        return (j.optJSONObject("error")?.optString("message")?.takeIf(String::isNotBlank)
            ?: j.optString("detail").takeIf(String::isNotBlank)
            ?: j.optString("message").takeIf(String::isNotBlank)
            ?: j.optString("error").takeIf(String::isNotBlank)
            ?: text).take(300)
    }

    // ------------------------------------------------------------------ result parsing

    /** First URL the result points at: keys with "url" first, then media-looking URLs, then any URL / data: URI. */
    private fun findMediaUrl(text: String): String? {
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: runCatching { JSONArray(text) }.getOrNull()
            ?: return text.trim().takeIf { it.startsWith("http") || it.startsWith("data:") }
        val preferred = mutableListOf<String>()
        val any = mutableListOf<String>()
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> node.keys().forEach { k ->
                    val v = node.get(k)
                    if (v is String && (v.startsWith("http") || v.startsWith("data:"))) {
                        if (k.contains("url", true) || k in setOf("output", "file", "result", "image", "video", "audio")) {
                            preferred += v
                        } else any += v
                    } else walk(v)
                }
                is JSONArray -> for (i in 0 until node.length()) walk(node.get(i))
            }
        }
        walk(root)
        val all = preferred + any
        val mediaExt = Regex(
            "\\.(png|jpe?g|webp|gif|mp4|webm|mov|mkv|mp3|wav|m4a|ogg|opus|flac)(\\?|$)",
            RegexOption.IGNORE_CASE
        )
        return all.firstOrNull { it.startsWith("data:") || mediaExt.containsMatchIn(it) } ?: all.firstOrNull()
    }

    private fun kindOf(mime: String, source: String): Kind {
        val m = (mime + " " + source).lowercase()
        return when {
            m.contains("video") || Regex("\\.(mp4|webm|mov|mkv)(\\?|$)").containsMatchIn(m) -> Kind.VIDEO
            m.contains("audio") || Regex("\\.(mp3|wav|m4a|ogg|opus|flac)(\\?|$)").containsMatchIn(m) -> Kind.AUDIO
            else -> Kind.IMAGE
        }
    }

    private fun extFor(mime: String, source: String): String {
        val fromMime = when {
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("mp4") -> "mp4"
            mime.contains("webm") -> "webm"
            mime.contains("mp3") || mime.contains("mpeg") -> "mp3"
            mime.contains("wav") -> "wav"
            mime.contains("m4a") || mime.contains("mp4a") -> "m4a"
            mime.contains("ogg") || mime.contains("opus") -> "ogg"
            else -> ""
        }
        if (fromMime.isNotBlank()) return fromMime
        val fromSource = Regex("\\.(png|jpe?g|webp|gif|mp4|webm|mov|mp3|wav|m4a|ogg|flac)(?=\\?|$)", RegexOption.IGNORE_CASE)
            .find(source)?.groupValues?.get(1)?.lowercase()?.let { if (it == "jpeg") "jpg" else it }
        return fromSource ?: run {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime.substringBefore('/'))?.let { return it }
            "jpg"
        }
    }

    private fun bytesExt(bytes: ByteArray): String = when {
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
        bytes.size > 3 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "png"
        bytes.size > 11 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WEBP" -> "webp"
        bytes.size > 5 && String(bytes, 0, 3) == "GIF" -> "gif"
        bytes.size > 11 && String(bytes, 4, 4) == "ftyp" -> "mp4"
        else -> "jpg"
    }

    private fun pruneOut() = runCatching {
        val files = outDir().listFiles()?.filter { it.isFile && !it.name.startsWith(".") }
        if (files != null && files.size > 50) files.sortedByDescending { it.lastModified() }.drop(50).forEach { it.delete() }
    }

    // ------------------------------------------------------------------ gallery

    /** Saves the result into Pictures/Movies/Music → AiShub. False when storage isn't writable. */
    fun saveToGallery(context: Context, r: Result): Boolean {
        return try {
            val bytes = r.file.readBytes()
            if (bytes.isEmpty()) return false
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(r.file.extension.lowercase())
                ?: when (r.kind) {
                    Kind.IMAGE -> "image/jpeg"
                    Kind.VIDEO -> "video/mp4"
                    Kind.AUDIO -> "audio/mpeg"
                }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val (collection, dir) = when (r.kind) {
                    Kind.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Pictures/AiShub"
                    Kind.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Movies/AiShub"
                    Kind.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Music/AiShub"
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, r.file.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(collection, values) ?: return false
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                val base = when (r.kind) {
                    Kind.IMAGE -> Environment.DIRECTORY_PICTURES
                    Kind.VIDEO -> Environment.DIRECTORY_MOVIES
                    Kind.AUDIO -> Environment.DIRECTORY_MUSIC
                }
                val dir = File(Environment.getExternalStoragePublicDirectory(base), "AiShub").apply { mkdirs() }
                File(dir, r.file.name).writeBytes(bytes)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    fun savedMessage(r: Result): String = when (r.kind) {
        Kind.IMAGE -> L.imageStudio.savedPicture
        Kind.VIDEO -> L.imageStudio.savedVideo
        Kind.AUDIO -> L.imageStudio.savedAudio
    }

    // ------------------------------------------------------------------ the image-gen command

    private fun helperFile() = File(LocalEnvironmentManager.getBinDir(ctx()), "image-gen")

    private fun refreshTools() {
        val bin = LocalEnvironmentManager.getBinDir(ctx())
        val tools = File(bin, "curl").isFile && File(bin, "jq").isFile
        if (tools) runCatching { writeHelper() }
        _toolsReady.value = tools && helperFile().isFile
    }

    fun installTools() {
        if (toolsJob?.isActive == true) return
        toolsJob = scope.launch {
            _toolsBusy.value = true
            _toolsLog.value = emptyList()
            try {
                val cmd = "apt-get update -q && pkg install -y curl jq"
                _toolsLog.update { it + "$ $cmd" }
                val r = sh(cmd, 900) { line -> if (line.isNotBlank()) _toolsLog.update { (it + line).takeLast(300) } }
                writeHelper()
                refreshTools()
                _toolsLog.update {
                    it + if (_toolsReady.value) "✓ image-gen, curl, jq" else L.imageStudio.toolsFailed(r.exitCode)
                }
            } catch (e: Exception) {
                _toolsLog.update { it + (e.message ?: e.javaClass.simpleName) }
            } finally {
                _toolsBusy.value = false
            }
        }
    }

    private suspend fun sh(command: String, timeout: Long = 60, onLine: ((String) -> Unit)? = null) =
        LocalEnvironmentManager.executeCommand(
            command, ctx(), timeoutSeconds = timeout,
            customEnv = mapOf("DEBIAN_FRONTEND" to "noninteractive"), onOutputLine = onLine
        )

    private fun writeHelper() {
        val prefix = LocalEnvironmentManager.getPrefixDir(ctx()).absolutePath
        val text = ctx().assets.open("image-gen/image-gen.sh").bufferedReader().use { it.readText() }
            .replace("{{PREFIX}}", prefix)
        val f = helperFile()
        if (!f.isFile || f.readText() != text) {
            f.parentFile?.mkdirs()
            f.writeText(text)
            f.setExecutable(true, false)
        }
    }

    /** First-message section for agents: generate pictures/video/audio in the chat when the user asks. */
    fun promptSection(): String? {
        if (app == null || remote) return null
        val tools = _toolsReady.value
        return buildString {
            append("## Make pictures, video and audio in this chat\n")
            append("- When the user asks for an image, picture, video, clip, audio, music or voiceover, create it yourself with `image-gen` — do not only describe it or say you cannot.\n")
            append("- Free (no key for pictures): `image-gen \"prompt\"` · `image-gen --video \"prompt\"` · `image-gen --audio \"prompt\"` (Pollinations; video/audio may need a free key at enter.pollinations.ai). One at a time; if busy, wait the seconds given and retry.\n")
            append("- Hub models (own ComfyUI key, if one is saved): `image-gen --model <model-id> \"prompt\"`; `image-gen models [image|video|audio]` lists ids.\n")
            if (tools) {
                append("- Output is under ~/.aishub/image-studio/out and the command prints `file://<path>` — show that media in your reply (![caption](path) or the path alone so the chat renders/plays it).\n")
                append("- If the free service is rate-limited or needs a key, say so briefly and offer the ComfyUI hub only if a key is already saved.")
            } else {
                append("- The image-gen command is installing in the background; if it is not ready yet, tell the user generation will be available in a moment, then retry `image-gen status`.")
            }
        }
    }
}
