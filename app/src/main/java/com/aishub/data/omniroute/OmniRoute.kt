package com.aishub.data.omniroute

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.aishub.data.agent.opencode.OpenCodeBridgeClient
import com.aishub.data.agent.opencode.OpenCodeCustomModel
import com.aishub.data.agent.opencode.OpenCodeCustomProvider
import com.aishub.data.local.LocalEnvironmentManager
import com.aishub.i18n.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OmniRoute (github.com/cheaper-inference/OmniRoute): a self-hosted, MIT-licensed gateway that puts
 * the free tiers of dozens of AI providers behind one OpenAI-compatible endpoint on this phone.
 *
 * Ai'sHub's one tap does the whole chain:
 *  1. **install** — `npm install -g omniroute` in this phone's Linux environment (Node.js is fetched
 *     with `pkg` when missing), the same environment Claude Code and the offline tools live in;
 *  2. **start** — `omniroute` on http://127.0.0.1:20128 (bound to 127.0.0.1), watched by pid + probe;
 *  3. **connect** — every model the gateway lists (plus its `auto` router) is saved as OpenCode's
 *     custom provider "OmniRoute (free models)", so the models show in the model picker at once.
 *
 * The gateway's own free providers (Pollinations, OpenCode Free, Kiro… several need no signup) are
 * connected once in its dashboard — the card links there. On later app starts [ensureStartedOnce]
 * brings a previously installed gateway back up and refreshes its model list.
 */
object OmniRoute {
    const val PORT = 20128
    const val BASE_URL = "http://127.0.0.1:$PORT/v1"
    const val DASHBOARD_URL = "http://127.0.0.1:$PORT"
    const val PROVIDER_NAME = "OmniRoute (free models)"
    /** Arena (Free): the arena.ai models the gateway proxies under the `lma/` prefix, kept as their own provider. */
    const val ARENA_NAME = "Arena (Free)"
    const val PACKAGE = "omniroute"
    /** Lifecycle scripts npm blocks unless allow-listed — the exact set its own warning prints for this tree. */
    private const val SCRIPTS = "omniroute,keytar,@parcel/watcher,@swc/core,esbuild"
    /** Exec bits npm can leave off: the linked bin, its target, and node itself (the bin's shebang). */
    private fun chmodBins() =
        "chmod +x \$(command -v $PACKAGE 2>/dev/null) \$(readlink -f \$(command -v $PACKAGE 2>/dev/null) 2>/dev/null) " +
            "\$(command -v node 2>/dev/null) 2>/dev/null; true"

    sealed class State {
        object Checking : State()
        object Stopped : State()
        /** Installing or starting; [Busy.label] says which. */
        class Busy(val label: String) : State()
        class Running(val note: String?) : State()
        class Failed(val why: String) : State()
    }

    private val _state = MutableStateFlow<State>(State.Checking)
    val state: StateFlow<State> = _state.asStateFlow()
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private var app: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var pidFile: File? = null
    private var logFile: File? = null
    @Volatile private var autoStarted = false

    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        val dir = File(context.filesDir, "omniroute").also { it.mkdirs() }
        pidFile = File(dir, "omniroute.pid")
        logFile = File(dir, "omniroute.log")
        scope.launch { detect() }
    }

    private fun ctx(): Context = app ?: error("OmniRoute.init was not called")

    /** npm -g links the package's bin into the environment's bin dir. */
    fun installed(): Boolean {
        val a = app ?: return false
        return File(LocalEnvironmentManager.getBinDir(a), PACKAGE).isFile ||
            File(LocalEnvironmentManager.getPrefixDir(a), "lib/node_modules/$PACKAGE").isDirectory
    }

    private suspend fun sh(command: String, timeout: Long = 60, onLine: ((String) -> Unit)? = null) =
        LocalEnvironmentManager.executeCommand(command, ctx(), timeoutSeconds = timeout, onOutputLine = onLine)

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private fun appendLog(line: String) {
        _log.value = (_log.value + line).takeLast(300)
    }

    private fun pidAlive(): Int? {
        val pid = runCatching { pidFile?.readText()?.trim()?.toInt() }.getOrNull() ?: return null
        return pid.takeIf {
            File("/proc/$it").exists() &&
                runCatching { File("/proc/$it/cmdline").readText().contains(PACKAGE) }.getOrDefault(true)
        }
    }

    private fun healthy(): Boolean = try {
        OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).build()
            .newCall(Request.Builder().url("$BASE_URL/models").build()).execute().use { it.isSuccessful }
    } catch (_: Exception) {
        false
    }

    /** After the app restarts: a gateway still running from before shows as running. */
    fun detect() {
        _state.value = if (pidAlive() != null && healthy()) State.Running(null) else State.Stopped
    }

    /**
     * Called once when OpenCode first reports READY: brings an already-installed gateway back up and
     * refreshes its model list, so the free models are there without the user doing anything.
     */
    fun ensureStartedOnce() {
        if (autoStarted) return
        autoStarted = true
        if (!installed()) return
        scope.launch {
            if (healthy()) {
                _state.value = State.Running(null)
                runCatching { connectOpenCode() }
                    .onSuccess { _state.value = State.Running(it) }
            } else start()
        }
    }

    /** One tap: install (when missing) → start → connect the models to OpenCode. */
    fun install() {
        if (job?.isActive == true) return
        job = scope.launch {
            _log.value = emptyList()
            try {
                _state.value = State.Busy(L.opencode.providers.omnirouteInstalling)
                if (!LocalEnvironmentManager.isTermuxInstalled(ctx())) throw IOException(L.offlineAi.environmentMissing)
                if (sh("command -v npm", 20).exitCode != 0) {
                    val cmd = "pkg install -y nodejs-lts"
                    appendLog("$ $cmd")
                    val r = sh(cmd, 1500) { l -> if (l.isNotBlank()) appendLog(l) }
                    if (r.exitCode != 0 || sh("command -v npm", 20).exitCode != 0) {
                        throw IOException(L.opencode.providers.omnirouteNodeFailed(r.exitCode))
                    }
                }
                if (!installed()) {
                    // npm blocks a package's install scripts unless they are allow-listed; without them
                    // omniroute's tree never builds its native/platform pieces and the binary can not run
                    var cmd = "npm install -g --allow-scripts=$SCRIPTS $PACKAGE"
                    appendLog("$ $cmd")
                    var r = sh(cmd, 1500) { l -> if (l.isNotBlank()) appendLog(l) }
                    if (r.exitCode != 0) {
                        cmd = "npm install -g $PACKAGE" // an older npm that does not know --allow-scripts
                        appendLog("$ $cmd")
                        r = sh(cmd, 1500) { l -> if (l.isNotBlank()) appendLog(l) }
                    }
                    if (!installed()) throw IOException(L.opencode.providers.omnirouteInstallFailed(r.exitCode))
                    appendLog("✓ OmniRoute")
                }
                startNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val why = e.message ?: e.javaClass.simpleName
                appendLog("✗ $why")
                _state.value = State.Failed(why)
            }
        }
    }

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            _log.value = emptyList()
            try {
                if (!installed()) throw IOException(L.opencode.providers.omnirouteNotInstalled)
                startNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val why = e.message ?: e.javaClass.simpleName
                appendLog("✗ $why")
                _state.value = State.Failed(why)
            }
        }
    }

    private suspend fun startNow() {
        _state.value = State.Busy(L.opencode.providers.omnirouteStarting)
        if (healthy()) {
            val note = runCatching { connectOpenCode() }.getOrNull()
            _state.value = State.Running(note)
            return
        }
        stopNow()
        // npm can link the global bin without its execute bit, and installed() then skips reinstalling forever:
        // every Retry then dies with "env: 'omniroute': Permission denied". Repair the mode first; when the binary
        // is still missing or not runnable, force npm to relink it.
        val bin = sh(
            "N=\$(command -v node 2>/dev/null || true); [ -n \"\$N\" ] && chmod +x \"\$N\" 2>/dev/null; " +
                "B=\$(command -v $PACKAGE 2>/dev/null || true); " +
                "if [ -n \"\$B\" ]; then chmod +x \"\$B\" \"\$(readlink -f \"\$B\" 2>/dev/null || true)\" 2>/dev/null; fi; " +
                "T=\$(readlink -f \"\$B\" 2>/dev/null || true); " +
                "if [ -n \"\$T\" ] && [ -f \"\$T\" ] && [ -x \"\$T\" ]; then echo BIN_OK; else echo BIN_BAD; fi", 30)
        if (!bin.output.contains("BIN_OK")) {
            var cmd = "npm install -g --force --allow-scripts=$SCRIPTS $PACKAGE"
            appendLog("$ $cmd")
            var r = sh(cmd, 1500) { l -> if (l.isNotBlank()) appendLog(l) }
            if (r.exitCode != 0) {
                cmd = "npm install -g --force $PACKAGE"
                appendLog("$ $cmd")
                sh(cmd, 1500) { l -> if (l.isNotBlank()) appendLog(l) }
            }
            sh(chmodBins(), 20)
        }
        // run the gateway through node itself: npm's linked bin can lose its exec bit on this
        // filesystem ("env: 'omniroute': Permission denied") — node reads the script without it
        val launch = "cd \"\$HOME\" && N=\$(command -v node) && B=\$(readlink -f \$(command -v omniroute)) && " +
            "nohup env OMNIROUTE_SERVER_HOST=127.0.0.1 \"\$N\" \"\$B\" " +
            "> ${q(logFile!!.absolutePath)} 2>&1 < /dev/null & echo \$! > ${q(pidFile!!.absolutePath)}"
        appendLog(runCatching {
            sh("echo \"node=\$(command -v node) bin=\$(readlink -f \$(command -v omniroute) 2>/dev/null)\"", 10).output.trim()
        }.getOrDefault(""))
        sh(launch, 20)
        var started = System.currentTimeMillis()
        var lastLine = ""
        var healed = false
        while (true) {
            delay(1000)
            val tail = runCatching { logFile!!.readLines().takeLast(6) }.getOrDefault(emptyList())
            tail.lastOrNull { it.isNotBlank() }?.let { if (it != lastLine) { lastLine = it; appendLog(it) } }
            if (healthy()) break
            if (pidAlive() == null) {
                val lines = runCatching { logFile!!.readLines().takeLast(25) }.getOrDefault(emptyList())
                val reason = lines.lastOrNull { it.contains("error", true) || it.contains("failed", true) }
                    ?: lines.lastOrNull().orEmpty()
                // an existing install can be linked but unrunnable: npm blocked its install scripts, so the
                // binary never got what it needs and every Retry dies with "env: 'omniroute': Permission
                // denied". Reinstall once with exactly the scripts npm's warning asks for, chmod, try again.
                if (!healed && reason.contains("Permission denied", true)) {
                    healed = true
                    appendLog("✗ $reason")
                    val cmd = "npm install -g --force --allow-scripts=$SCRIPTS $PACKAGE"
                    appendLog("$ $cmd")
                    sh(cmd, 1500) { l -> if (l.isNotBlank()) appendLog(l) }
                    sh(chmodBins(), 20)
                    appendLog("$ launch")
                    sh(launch, 20)
                    started = System.currentTimeMillis()
                    continue
                }
                lines.forEach { appendLog(it) }
                throw IOException(L.opencode.providers.omnirouteStartFailed(reason.take(200)))
            }
            if (System.currentTimeMillis() - started > 90_000) {
                throw IOException(L.opencode.providers.omnirouteStartFailed("timeout"))
            }
        }
        val note = runCatching { connectOpenCode() }
            .fold({ it }, { L.opencode.providers.omnirouteStartFailed(it.message ?: "connect failed") })
        appendLog("✓ $BASE_URL")
        _state.value = State.Running(note)
    }

    fun stop() {
        if (job?.isActive == true) return
        job = scope.launch {
            stopNow()
            _state.value = State.Stopped
        }
    }

    private suspend fun stopNow() {
        val pid = pidAlive()
        if (pid != null) {
            sh("kill $pid 2>/dev/null; sleep 1; kill -9 $pid 2>/dev/null; true", 15)
        }
        pidFile?.delete()
    }

    /**
     * Saves (or refreshes) OpenCode's provider with every model the gateway lists, plus its `auto`
     * router that picks a free model per request. Returns the note for the card.
     */
    suspend fun connectOpenCode(): String = withContext(Dispatchers.IO) {
        val client = OpenCodeBridgeClient()
        val fetched = client.fetchModels("openai", BASE_URL, "omniroute").getOrDefault(emptyList())
        val auto = OpenCodeCustomModel(
            id = "auto", name = "OmniRoute · auto (routes to any connected free model)",
            context_length = 131072, max_output_tokens = 8192
        )
        val models = (listOf(auto) + fetched.filter { it.id != "auto" }).distinctBy { it.id }
        val existing = client.customProviders().getOrNull()
            ?.firstOrNull { it.base_url.trimEnd('/') == BASE_URL || it.name == PROVIDER_NAME }
        val p = (existing ?: OpenCodeCustomProvider()).copy(
            name = PROVIDER_NAME, kind = "openai", base_url = BASE_URL,
            api_key = if (existing?.has_api_key == true) null else "omniroute",
            models = models
        )
        val note = client.saveCustomProvider(p).fold(
            onSuccess = { L.opencode.providers.omnirouteConnected(models.size) },
            onFailure = { throw it }
        )
        // an already-added Arena (Free) rides along: its model list refreshes with the gateway's
        runCatching { refreshArena() }
        note
    }

    /** Refreshes an already-added Arena (Free) provider's model list; a no-op when it was never added. */
    private suspend fun refreshArena() {
        val client = OpenCodeBridgeClient()
        val existing = client.customProviders().getOrNull()?.firstOrNull { it.name == ARENA_NAME } ?: return
        val arena = client.fetchModels("openai", BASE_URL, "omniroute").getOrDefault(emptyList())
            .filter { it.id.startsWith("lma/") }.distinctBy { it.id }
        if (arena.isEmpty()) return
        client.saveCustomProvider(existing.copy(models = arena.sortedBy { it.id }))
    }

    /**
     * Adds (or refreshes) Arena (Free) as its own OpenCode provider: every model the gateway lists
     * under the `lma/` prefix,
     * after one real chat proves the Arena connection is enabled and its session cookie still answers —
     * a disabled connection or a dead cookie fails here with the gateway's own words instead of saving
     * models that can not answer.
     */
    suspend fun connectArena(): Result<String> = withContext(Dispatchers.IO) {
        if (!healthy()) return@withContext Result.failure(IOException(L.opencode.providers.omniRouteNotRunning))
        // OmniRoute's own CLI re-tests the connection; a passing test is what activates a fresh one
        runCatching { sh("omniroute providers test lmarena >/dev/null 2>&1 || true", 90) }
        val client = OpenCodeBridgeClient()
        val fetched = client.fetchModels("openai", BASE_URL, "omniroute").getOrElse {
            return@withContext Result.failure(IOException(L.opencode.providers.omniRouteNotRunning))
        }
        val arena = fetched.filter { it.id.startsWith("lma/") }.distinctBy { it.id }
        if (arena.isEmpty()) return@withContext Result.failure(IOException(L.opencode.providers.arenaNoModels))
        chatProbe(arena.first().id).onFailure { return@withContext Result.failure(it) }
        val existing = client.customProviders().getOrNull()?.firstOrNull { it.name == ARENA_NAME }
        val p = (existing ?: OpenCodeCustomProvider()).copy(
            name = ARENA_NAME, kind = "openai", base_url = BASE_URL,
            api_key = "omniroute", models = arena.sortedBy { it.id }
        )
        client.saveCustomProvider(p).map { L.opencode.providers.arenaConnected(arena.size) }
    }

    /** One tiny chat straight through the gateway: proves the Arena connection is enabled and the cookie answers. */
    private suspend fun chatProbe(model: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject()
                .put("model", model)
                .put("max_tokens", 8)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Say hi.")))
                .toString()
            val req = Request.Builder().url("$BASE_URL/chat/completions")
                .header("Authorization", "Bearer omniroute")
                .header("Content-Type", "application/json")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            OkHttpClient.Builder()
                .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
                .build().newCall(req).execute().use { r ->
                    if (r.isSuccessful) return@use
                    val err = (runCatching { r.body?.string() }.getOrNull() ?: "")
                        .replace(Regex("\\s+"), " ").take(220)
                    throw IOException(L.opencode.providers.arenaNotAnswering(err.ifBlank { "HTTP ${r.code}" }))
                }
        }
    }

    /** The gateway's own dashboard: connect the free providers there (several need no signup). */
    fun openDashboard(context: Context) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DASHBOARD_URL))) }
    }
}
