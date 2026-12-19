package com.aishub.data.agent.opencode

import android.app.Application
import android.util.Log
import com.aishub.data.agent.AgentChatBackend
import com.aishub.data.agent.ChatSessionStore
import com.aishub.data.remote.dto.AskQuestionResponseItemDto
import com.aishub.domain.model.AgentKind
import com.aishub.domain.model.AiModel
import com.aishub.domain.model.ChatAttachment
import com.aishub.domain.model.ChatMessage
import com.aishub.domain.model.Conversation
import com.aishub.domain.model.ToolCall
import com.aishub.data.agent.claude.isBridgeUnreachable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.SecureRandom
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import com.aishub.i18n.L
import com.aishub.ui.homescreen.ago

/** Whether OpenCode can be used, as the chat screen and the settings show it. */
enum class OpenCodeState(private val labelText: () -> String) {
    CHECKING({ L.agent.openCodeChatBackend.checking }),
    READY({ L.agent.openCodeChatBackend.ready }),
    NOT_INSTALLED({ L.agent.openCodeChatBackend.notInstalled }),
    DISABLED({ L.agent.openCodeChatBackend.turnedOffOnTheServer }),
    OUTDATED({ L.agent.openCodeChatBackend.serverUpdateNeeded }),
    OFFLINE({ L.agent.openCodeChatBackend.serverOffline }),
    ERROR({ L.agent.openCodeChatBackend.error });
    val label: String get() = labelText()

    /** Sending a message cannot work in this state. */
    val isBlocking get() = this == NOT_INSTALLED || this == DISABLED || this == OUTDATED || this == OFFLINE
}

/** One agent of OpenCode (build, plan, or the user's own). */
data class OpenCodeAgent(val id: String, val name: String, val description: String)

/** A provider OpenCode knows (built-in integration or a custom one). */
data class OpenCodeProviderInfo(val id: String, val name: String)

/**
 * OpenCode chat backend. The bridge runs one `opencode serve` for every OpenCode chat; this class reads sessions and
 * their messages from its API, follows its live event stream (one connection for all chats), and sends prompts,
 * stops, approvals and answers. [OpenCodeTranscript] turns the open chat into the shared chat UI's messages.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OpenCodeChatBackend(
    private val application: Application,
    private val backendScope: CoroutineScope,
    private val store: ChatSessionStore,
    val prefs: OpenCodePreferences,
    val client: OpenCodeBridgeClient = OpenCodeBridgeClient(),
    /** Model and agent picked in this backend become the defaults for new chats (false for Jarvis' own chat). */
    private val rememberChoices: Boolean = true,
    /** Extra permission rules for every chat of this backend (Jarvis' chat: no question forms nobody sees). */
    private val extraRules: List<JsonObject> = emptyList()
) : AgentChatBackend {

    override val kind = AgentKind.OPENCODE

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    override val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()
    override val currentConversation: StateFlow<Conversation?> = store.currentConversation.asStateFlow()
    // OpenCode keeps its own message state like Claude: the other agents never touch it
    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    override val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()
    private val _conversationError = MutableStateFlow<String?>(null)
    override val conversationError: StateFlow<String?> = _conversationError.asStateFlow()
    private val _isStreaming = MutableStateFlow(false)
    override val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()
    private val _isLoadingConversation = MutableStateFlow(false)
    override val isLoadingConversation: StateFlow<Boolean> = _isLoadingConversation.asStateFlow()

    /** A turn of the chat on screen is running (also while it waits for an approval). */
    val isCurrentChatActivelyRunning: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _state = MutableStateFlow(OpenCodeState.CHECKING)
    val state: StateFlow<OpenCodeState> = _state.asStateFlow()
    private val _status = MutableStateFlow<OpenCodeStatus?>(null)
    /** The bridge's last status answer (version, binary, error). */
    val status: StateFlow<OpenCodeStatus?> = _status.asStateFlow()

    private val _allModels = MutableStateFlow<List<AiModel>>(emptyList())
    /** Every model OpenCode offers, including the ones turned off in Settings → OpenCode → Providers. */
    val allModels: StateFlow<List<AiModel>> = _allModels.asStateFlow()
    private val _availableModels = MutableStateFlow<List<AiModel>>(emptyList())
    /** The models in the picker: [allModels] minus the turned-off models and providers. */
    val availableModels: StateFlow<List<AiModel>> = _availableModels.asStateFlow()
    /** Every provider's probe result (asked with the models): is the endpoint answering right now, and what limit it reports. */
    private val _providerLive = MutableStateFlow<Map<String, ProviderLive>>(emptyMap())
    val providerLive: StateFlow<Map<String, ProviderLive>> = _providerLive.asStateFlow()
    /** Bumped when a probe or a chat's outcome changes what [liveOf] says; the picker listens to draw it again. */
    private val _liveVersion = MutableStateFlow(0)
    val liveVersion: StateFlow<Int> = _liveVersion.asStateFlow()
    /** What the last chat did with a model: time, worked or not, and the first line of the error when it did not. */
    private val lastOutcome = java.util.concurrent.ConcurrentHashMap<String, Outcome>()
    /** OpenCode's default model ("provider/model"), from the last model refresh. */
    private var defaultModelId: String? = null
    val hiddenModels: StateFlow<Set<String>> = prefs.hiddenModels
    val hiddenProviders: StateFlow<Set<String>> = prefs.hiddenProviders
    private val _modelsError = MutableStateFlow<String?>(null)
    val modelsError: StateFlow<String?> = _modelsError.asStateFlow()
    private val _isRefreshingModels = MutableStateFlow(false)
    val isRefreshingModels: StateFlow<Boolean> = _isRefreshingModels.asStateFlow()
    private val _selectedModelId = MutableStateFlow(prefs.model.value)
    /** "provider/model" of the chat on screen (blank until OpenCode's default is known). */
    val selectedModelId: StateFlow<String> = _selectedModelId.asStateFlow()
    private val _providers = MutableStateFlow<List<OpenCodeProviderInfo>>(emptyList())
    val providers: StateFlow<List<OpenCodeProviderInfo>> = _providers.asStateFlow()

    private val _modelVariants = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    /** Each model's thinking levels ("provider/model" → OpenCode's variant ids: "low", "high", "none"…), from the model list. */
    val modelVariants: StateFlow<Map<String, List<String>>> = _modelVariants.asStateFlow()
    private val _variant = MutableStateFlow<String?>(null)
    /** Thinking level of the chat on screen (a variant of its model); null = the model's default. */
    val variant: StateFlow<String?> = _variant.asStateFlow()

    private val _agents = MutableStateFlow<List<OpenCodeAgent>>(emptyList())
    val agents: StateFlow<List<OpenCodeAgent>> = _agents.asStateFlow()
    private val _agent = MutableStateFlow(prefs.agent.value)
    /** Agent of the chat on screen (build / plan / …). */
    val agent: StateFlow<String> = _agent.asStateFlow()
    val permissionMode: StateFlow<String> = prefs.permissionMode

    private val _pendingPermissions = MutableStateFlow<List<OpenCodeTranscript.Permission>>(emptyList())
    val pendingPermissions: StateFlow<List<OpenCodeTranscript.Permission>> = _pendingPermissions.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    /** Retry / compaction notice of the chat on screen. */
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _cliJob = MutableStateFlow<OpenCodeCliJob?>(null)
    /** The last install / update of OpenCode started from the app. */
    val cliJob: StateFlow<OpenCodeCliJob?> = _cliJob.asStateFlow()

    private val _connectedProviders = MutableStateFlow<List<String>>(emptyList())
    /** Providers the user connected a key/account to (sign-in integrations and keyed custom gateways): when the app has to pick another model on its own, theirs come first — the key is what the user connected it for. */
    private val connectedIds = MutableStateFlow<Set<String>>(emptySet())
    /** Set when the user connects a provider: the chat's model moves to its free models once the fresh list is in. */
    @Volatile
    private var pendingProvider: String? = null
    /** Names of the built-in providers that have a saved key (OpenCode's own free models need none). */
    val connectedProviders: StateFlow<List<String>> = _connectedProviders.asStateFlow()

    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toasts: SharedFlow<String> = _toasts

    /** Called after each finished turn. */
    var onTurnFinished: () -> Unit = {}

    // ---- below: only touched on [worker]
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val transcript = OpenCodeTranscript().also { t ->
        t.onToolsRefused = { _selectedModelId.value.takeIf { it.contains('/') && it !in prefs.chatOnlyModels.value }?.let { prefs.addChatOnlyModel(it) } }
        t.onTurnFailed = { err -> attachedId?.let { onTurnFailed(it, err) } }
        t.onUsage = { id, tokens -> prefs.recordUsage(id, tokens) }
    }
    private var attachedId: String? = null
    /** Sessions that exist on the server (a new chat exists only in the app until its first message). */
    private val created = HashSet<String>()
    private val running = HashSet<String>()
    private val localConversations = LinkedHashMap<String, Conversation>()
    private var loopJob: Job? = null
    private var eventsJob: Job? = null
    private var emitJob: Job? = null
    private var refreshJob: Job? = null
    private var connected = false
    // when the open chat's turn last started (System.nanoTime), and when its last event came (System.currentTimeMillis)
    private var turnStartedAt = 0L
    private var lastActivityAt = 0L
    /** Wall-clock of the first model-output event this turn (0 = the provider produced nothing yet). */
    private var firstOutputAt = 0L
    /** Wall-clock of the last streaming compaction delta (0 = none yet): proof the summary is alive. */
    private var lastCompactionDeltaAt = 0L
    /** When a provider-scheduled retry may run (System.currentTimeMillis): a rate-limited provider asks to wait
     * longer than the stall limit ("try again in 106s"), so the watchdog holds its error until that retry can run. */
    @Volatile private var retryResumeAt = 0L
    // ---- offline/stream diagnostics: a ring of pipeline facts, shown in-chat on the first stall (debug build).
    // It answers, from one screenshot: did the prompt POST land, did the stream stay up, which events arrived,
    // and what the watchdog decided. The same lines go to logcat under the OfflineDiag tag.
    private val diagLock = Any()
    private val diagRing = ArrayDeque<String>()
    @Volatile private var diagCardShown = false
    @Volatile private var diagExecSeen = false
    private var diagSendSeq = 0
    private var diagLastType = ""
    private var diagSuppressed = 0
    private fun diag(line: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
        synchronized(diagLock) {
            diagRing.addLast("$t $line")
            while (diagRing.size > 60) diagRing.removeFirst()
        }
        Log.i("OfflineDiag", line)
    }
    /** Event types collapse into "×N" bursts so the ring keeps the events that matter. */
    private fun diagEvent(type: String) {
        synchronized(diagLock) {
            if (type == diagLastType) {
                diagSuppressed++
                return
            }
            if (diagSuppressed > 0) {
                diagRing.addLast("… $diagLastType ×$diagSuppressed")
                diagSuppressed = 0
            }
            diagLastType = type
        }
        diag("ev $type")
    }
    private fun diagTail(head: Int = 26): String = synchronized(diagLock) {
        if (diagSuppressed > 0) {
            diagRing.addLast("… $diagLastType ×$diagSuppressed")
            diagSuppressed = 0
        }
        diagRing.toList().takeLast(head).joinToString("\n")
    }
    /** The agent each chat has on OpenCode, as far as known: the short [OFFLINE_AGENT] is set and unset per message. */
    private val sessionAgents = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** [modelId] can not take OpenCode's tools: its provider refused them once (remembered). */
    private fun isChatOnly(modelId: String): Boolean = modelId in prefs.chatOnlyModels.value

    /**
     * A model that must get the bridge's short [CHAT_AGENT] instead of the build agent: OpenCode says it can not
     * take tools (AI Horde's whole live list, merged by the gateway — a provider that refuses tools is also
     * remembered per model in [isChatOnly]), or it sits behind a free gateway whose API can not carry the build
     * harness however capable the model is: Inferway and Kitani list no tools parameter. APIsFreeLLM's free-ai is
     * deliberately not here — it finishes build-agent chats with tools in the probe on every run, so it works like
     * any other model, REA included; and a model that merely SAYS "uncensored" behind the user's own gateway
     * (OmniRoute) keeps its tools.
     */
    private fun isUncensoredFree(modelId: String): Boolean {
        // any model OpenCode marks capabilities.tools=false (AI Horde's merge, a provider that refused them)
        val m = _allModels.value.firstOrNull { it.id == modelId }
        if (m?.noTools == true) return true
        // free gateways whose API has no tool support at all — the short chat prompt only, whatever the model could do
        val pid = providerOf(modelId).lowercase()
        return pid.contains("inferway") || pid.contains("kitani")
    }
    private var watchdogJob: Job? = null
    // retries counted for chats that are not open (the open one counts in its transcript)
    private val retriesBySession = HashMap<String, Int>()

    // ------------------------------------------------------------------ "/" menu: OpenCode's commands and skills

    private val _slashCommands = MutableStateFlow<List<com.aishub.data.remote.SlashCommandItem>>(emptyList())
    /** OpenCode's commands (/init, /review…) and skills for the "/" menu, of the open chat's folder. */
    val slashCommands: StateFlow<List<com.aishub.data.remote.SlashCommandItem>> = _slashCommands.asStateFlow()
    @Volatile private var commandNames: Set<String> = emptySet()
    @Volatile private var skillIds: Set<String> = emptySet()
    private var slashJob: Job? = null

    /**
     * Reads OpenCode's commands and skills for the open chat's folder (else the active project). OpenCode builds its skill
     * list a few seconds after it starts, so an empty answer is asked again.
     */
    fun refreshSlashCommands() {
        slashJob?.cancel()
        slashJob = backendScope.launch {
            delay(300) // a burst of skill.updated / command.updated events makes one read
            val dir = store.currentConversation.value?.takeIf { it.agent == AgentKind.OPENCODE }?.let { workspacePath(it) }
                ?: defaultWorkspaceUri().removePrefix("file://").takeIf { it.startsWith("/") }
            val q = dir?.let { "?directory=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
            for (attempt in 0 until 4) {
                val commands = client.get("/command$q").getOrNull()?.obj()?.a("data").orEmpty().mapNotNull { it.obj() }
                val skills = client.get("/skill$q").getOrNull()?.obj()?.a("data").orEmpty().mapNotNull { it.obj() }
                if (skills.isEmpty() && attempt < 3) {
                    delay(3_000)
                    continue
                }
                val cmdItems = commands.mapNotNull { c ->
                    val n = c.str("name") ?: return@mapNotNull null
                    com.aishub.data.remote.SlashCommandItem(n, "/$n", c.str("description").orEmpty(), type = "command")
                }
                val skillItems = skills.mapNotNull { sk ->
                    val id = sk.str("id") ?: return@mapNotNull null
                    if (cmdItems.any { it.name == id }) return@mapNotNull null
                    com.aishub.data.remote.SlashCommandItem(
                        id, "/$id",
                        (sk.str("description").orEmpty()).lines().firstOrNull { it.isNotBlank() }.orEmpty(),
                        type = "skill", argumentHint = L.agent.openCodeChatBackend.whatToDo
                    )
                }
                commandNames = cmdItems.map { it.name }.toSet()
                skillIds = skillItems.map { it.name }.toSet()
                _slashCommands.value = cmdItems + skillItems.sortedBy { it.name.lowercase() }
                break
            }
        }
    }

    // ------------------------------------------------------------------ lifecycle

    /** OpenCode is enabled: check the server, load models and chats, follow the event stream. */
    fun start() {
        if (loopJob?.isActive == true) return
        loopJob = backendScope.launch {
            refreshStatus()
            refreshModels()
            refreshAgents()
            refreshSlashCommands()
            while (isActive) {
                refreshSessions()
                delay(if (_state.value == OpenCodeState.READY) 60_000 else 15_000)
                if (_state.value != OpenCodeState.READY) refreshStatus()
                // The first refreshModels() can run while the server is still booting (right
                // after a crash): without this retry the picker stays on "No models" forever.
                if (_state.value == OpenCodeState.READY && _allModels.value.isEmpty()) refreshModels()
            }
        }
        eventsJob = backendScope.launch(worker) {
            client.events(
                onConnected = {
                    diag("stream connected")
                    backendScope.launch(worker) {
                        connected = true
                        if (_state.value != OpenCodeState.READY) refreshStatus()
                        resync()
                    }
                },
                onDisconnected = { e ->
                    diag("stream disconnected: ${e?.message ?: "no error"}")
                    connected = false
                    if (e is OpenCodeUnavailableException) {
                        _state.value = if (e.disabled) OpenCodeState.DISABLED else OpenCodeState.OUTDATED
                    } else if (_state.value == OpenCodeState.READY) {
                        // the stream dropped (bridge stopped?): READY is never re-checked otherwise, so the dot stayed green
                        backendScope.launch(worker) { if (_state.value == OpenCodeState.READY) refreshStatus() }
                    }
                }
            ).collect { handleEvent(it) }
        }
    }

    /** OpenCode was turned off: stop everything and forget its chats. */
    fun stop() {
        loopJob?.cancel(); loopJob = null
        eventsJob?.cancel(); eventsJob = null
        detach()
        _conversations.value = emptyList()
        backendScope.launch(worker) { localConversations.clear() }
    }

    /** Leaves the chat on screen (another agent's chat opens). */
    fun detach() {
        _isStreaming.value = false
        _isLoadingConversation.value = false
        _pendingPermissions.value = emptyList()
        _notice.value = null
        backendScope.launch(worker) {
            attachedId = null
            transcript.reset("")
            _messages.value = emptyList()
        }
    }

    override fun retryConnections() {
        backendScope.launch {
            refreshStatus(showProgress = true)
            refreshModels()
            refreshSessions()
        }
    }

    override fun checkpointKey(message: ChatMessage): String? =
        message.id.takeIf { message.role == com.aishub.domain.model.MessageRole.USER && it.isNotBlank() }

    override fun onAppForegrounded() {
        backendScope.launch {
            if (_state.value != OpenCodeState.READY) refreshStatus()
            refreshSessions()
            backendScope.launch(worker) { attachedId?.takeIf { it in created }?.let { reload(it, latestOnly = true) } }
        }
    }

    /**
     * Asks the bridge whether OpenCode is there. Right after the app starts the local server is still coming up: an
     * unreachable bridge then keeps "Checking…" and is asked again every 2 s (like Claude Code and Antigravity's
     * start-up grace) instead of showing OpenCode as unavailable. [showProgress]: a re-check the user asked for shows
     * "Checking…" meanwhile (the periodic one does not, so the state does not flicker).
     */
    suspend fun refreshStatus(showProgress: Boolean = false) {
        if (showProgress && _state.value != OpenCodeState.READY) _state.value = OpenCodeState.CHECKING
        var result = client.status()
        while (result.exceptionOrNull()?.isBridgeUnreachable() == true &&
            com.aishub.data.agent.claude.BridgeStartup.isStartingUp()
        ) {
            if (_state.value != OpenCodeState.READY) _state.value = OpenCodeState.CHECKING
            delay(2_000)
            result = client.status()
        }
        if (result.isSuccess) com.aishub.data.agent.claude.BridgeStartup.markReached()
        result
            .onSuccess { st ->
                _status.value = st
                _state.value = if (st.installed) OpenCodeState.READY else OpenCodeState.NOT_INSTALLED
                // a previously installed OmniRoute gateway comes back with the server (once per start)
                if (st.installed) com.aishub.data.omniroute.OmniRoute.ensureStartedOnce()
            }
            .onFailure { e ->
                _state.value = when {
                    e is OpenCodeUnavailableException && e.disabled -> OpenCodeState.DISABLED
                    e is OpenCodeUnavailableException && e.outdated -> OpenCodeState.OUTDATED
                    e is java.io.IOException -> OpenCodeState.OFFLINE
                    else -> OpenCodeState.ERROR
                }
                _status.value = OpenCodeStatus(error = e.message)
                if (_state.value == OpenCodeState.OFFLINE) recoverLocalServer()
            }
    }

    /** The server went away (app crash, install, reboot): bring it back instead of waiting for the user. */
    private var lastServerRecoverAt = 0L
    private var lastEmptyHealAt = 0L
    private fun recoverLocalServer() {
        val now = System.currentTimeMillis()
        if (now - lastServerRecoverAt < 30_000) return
        lastServerRecoverAt = now
        try {
            if (com.aishub.data.preferences.AuthPreferences.currentRemoteMode) return
            if (!com.aishub.data.local.LocalEnvironmentManager.isInstalled(application)) return
            if (!com.aishub.data.local.LocalServerManager.hasServerScript(application)) return
            if (!com.aishub.data.agent.AgentPreferences.hasChosenSync(application)) return
            val serverUp = com.aishub.data.local.LocalServerManager.status.value.let {
                it is com.aishub.data.local.LocalServerStatus.Running || it is com.aishub.data.local.LocalServerStatus.Starting
            }
            if (serverUp) {
                // the server session runs but the bridge is not answering: a restart starts the bridge again
                Log.w(TAG, "OpenCode offline while the server is up — restarting the server session")
                com.aishub.data.local.LocalServerManager.restartServer(application)
            } else {
                Log.w(TAG, "OpenCode offline and no server session — starting the server")
                com.aishub.data.local.LocalServerManager.startServer(application, forceRestart = false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "server recovery failed: ${e.message}")
        }
    }

    /** Installs ([action] "install") or updates ("update") OpenCode on the server and follows the job's log. */
    fun startCliJob(action: String) {
        backendScope.launch {
            client.startCliJob(action)
                .onSuccess { job ->
                    _cliJob.value = job
                    while (isActive) {
                        delay(1_500)
                        val j = client.cliJob().getOrNull() ?: continue
                        _cliJob.value = j
                        if (!j.running) {
                            val ok = j.exit_code == 0
                            _toasts.tryEmit(if (ok) "OpenCode ${if (action == "install") "installed" else "is up to date"}" else "OpenCode $action failed")
                            refreshStatus()
                            if (ok) {
                                refreshModels()
                                refreshAgents()
                                refreshSessions()
                            }
                            break
                        }
                    }
                }
                .onFailure { _toasts.tryEmit("Could not start the $action: ${it.message}") }
        }
    }

    /** Picks up a job that is still running (the settings page was reopened). */
    fun refreshCliJob() {
        backendScope.launch { client.cliJob().getOrNull()?.let { _cliJob.value = it } }
    }

    fun restartServer(onDone: (String?) -> Unit = {}) {
        backendScope.launch {
            val r = client.restart()
            refreshStatus()
            refreshModels()
            onDone(r.exceptionOrNull()?.message)
        }
    }

    // ------------------------------------------------------------------ models, agents, sessions

    fun refreshModels() {
        backendScope.launch {
            _isRefreshingModels.value = true
            try {
                client.get("/integration").getOrNull().obj().a("data")?.let { list ->
                    val connected = list.mapNotNull { it.obj() }
                        .filter { it.a("connections").orEmpty().isNotEmpty() }
                    _connectedProviders.value = connected.map { it.str("name") ?: it.str("id").orEmpty() }
                    // sign-in integrations + custom gateways saved with a key: the providers whose keys are in use
                    val ids = connected.mapNotNull { o -> o.str("id")?.takeIf { it.isNotBlank() } }.toMutableSet()
                    client.customProviders().getOrNull().orEmpty()
                        .filter { it.has_api_key && it.id.isNotBlank() }
                        .forEach { ids += it.id }
                    connectedIds.value = ids
                }
                val providerNames = client.get("/provider").getOrNull().obj().a("data").orEmpty()
                    .mapNotNull { p -> p.obj()?.let { OpenCodeProviderInfo(it.str("id") ?: return@mapNotNull null, it.str("name") ?: it.str("id")!!) } }
                _providers.value = providerNames
                val names = providerNames.associate { it.id to it.name }
                val default = client.get("/model/default").getOrNull().obj().o("data")
                val defaultId = default?.let { "${it.str("providerID")}/${it.str("id")}" }
                client.get("/model")
                    .onSuccess { res ->
                        val list = res.obj().a("data").orEmpty().mapNotNull { it.obj() }
                            .filter { (it.str("type") ?: "chat") == "chat" && it.bool("enabled") != false && it.str("status") != "deprecated" }
                            .filter { !isNotChatModel(it.str("id").orEmpty(), it.str("name")) }
                            // OpenCode's prompt and tools (~6,400 tokens) do not fit a tiny context (Groq's ALLaM 2 7B: 4,096):
                            // such a model only fails; a model on this phone has its own short agent
                            .filter { m ->
                                val ctx = m.o("limit").long("context") ?: 0L
                                ctx == 0L || ctx >= MIN_CONTEXT ||
                                    com.aishub.data.offline.OfflineAi.isOfflineModel("${m.str("providerID")}/${m.str("id")}")
                            }
                            .map { m ->
                                val provider = m.str("providerID").orEmpty()
                                val id = "$provider/${m.str("id")}"
                                val free = m.a("cost").orEmpty().firstOrNull().obj()?.let { c -> (c.dbl("input") ?: 1.0) == 0.0 && (c.dbl("output") ?: 1.0) == 0.0 } == true ||
                                    m.str("id").orEmpty().endsWith(":free") || m.str("id").orEmpty().endsWith("-free")
                                AiModel(
                                    id = id,
                                    displayName = m.str("name") ?: m.str("id").orEmpty(),
                                    description = buildString {
                                        append(names[provider] ?: provider)
                                        m.o("limit").long("context")?.takeIf { it > 0 }?.let { append(L.agent.openCodeChatBackend.valueKContext(it / 1000)) }
                                        if (free) append(L.agent.openCodeChatBackend.free)
                                    },
                                    isDefault = id == defaultId,
                                    isFree = free,
                                    key = id,
                                    baseName = names[provider] ?: provider,
                                    supportsThinking = m.o("capabilities").bool("reasoning") == true || m.o("compatibility").str("reasoningField") != null,
                                    // OpenCode does not pass images to a model whose input lacks "image" (it tells the model it cannot read them)
                                    supportsImages = m.o("capabilities").a("input")?.let { input ->
                                        input.any { (it as? JsonPrimitive)?.content?.startsWith("image") == true }
                                    },
                                    noTools = m.o("capabilities").bool("tools") == false
                                )
                            }
                            .sortedWith(compareBy({ !it.isDefault }, { it.baseName.lowercase() }, { it.displayName.lowercase() }))
                        _modelVariants.value = res.obj().a("data").orEmpty().mapNotNull { it.obj() }.associate { m ->
                            "${m.str("providerID").orEmpty()}/${m.str("id")}" to m.a("variants").orEmpty().mapNotNull { v -> v.obj().str("id") }
                        }.filterValues { it.isNotEmpty() }
                        _allModels.value = list
                        defaultModelId = defaultId
                        // A truly empty list means no provider is left (the free no-key gateways are
                        // removed when they fail): put them back so the picker is not stuck on
                        // "No models". VERSION-1 (never 0) keeps the first-version cleanup off.
                        if (list.isEmpty() && System.currentTimeMillis() - lastEmptyHealAt > 60_000) {
                            lastEmptyHealAt = System.currentTimeMillis()
                            Log.w(TAG, "model list is empty — re-adding the free no-key gateways")
                            prefs.freeNoKeyVersion = FreeNoKeyProviders.VERSION - 1
                        }
                        publishModels()
                        addFreeNoKeyOnce()
                    }
                    .onFailure { _modelsError.value = it.message }
                // the models are in: ask every endpoint one cheap GET, so the picker can show what is up right now
                probeProviders()
            } finally {
                _isRefreshingModels.value = false
            }
        }
    }

    /**
     * Free AI out of the box: the first time OpenCode answers (and again when the app's list of keyless free gateways
     * changes, [FreeNoKeyProviders.VERSION]), those gateways are added or refreshed with their free models, so the app
     * has many free models right away; gateways that turned out not to work in a chat are taken out. In between, one
     * the user removes stays removed (Settings > OpenCode > Providers adds it again).
     */
    private fun addFreeNoKeyOnce() {
        if (prefs.freeNoKeyVersion >= FreeNoKeyProviders.VERSION) return
        // the first version added every gateway by itself, the slow ones too: those come out once
        val firstVersionAdded = prefs.freeNoKeyAutoAdded && prefs.freeNoKeyVersion == 0
        prefs.freeNoKeyVersion = FreeNoKeyProviders.VERSION
        backendScope.launch {
            val saved = client.customProviders().getOrNull()
            if (saved == null) { prefs.freeNoKeyVersion = 0; return@launch }
            var changed = 0
            saved.filter { c ->
                FreeNoKeyProviders.isRetired(c) ||
                    (firstVersionAdded && FreeNoKeyProviders.ALL.any { !it.autoAdd && FreeNoKeyProviders.saved(listOf(c), it) != null })
            }.forEach { p ->
                client.deleteCustomProvider(p.id).onSuccess { changed++ }
            }
            FreeNoKeyProviders.ALL.filter { it.autoAdd }.forEach { p ->
                FreeNoKeyProviders.add(client, p).onSuccess { changed += it }
            }
            prefs.freeNoKeyAutoAdded = true
            if (changed > 0) {
                // capabilities.tools=false lives in OPENCODE_CONFIG; a running server only re-reads that on a full
                // restart (location/reload alone leaves the old tool list live → uncensored chats still run tools)
                client.restart()
                    .onFailure { Log.w(TAG, "could not restart OpenCode after free providers: ${it.message}") }
                refreshModels()
            }
        }
    }

    /** One provider's answer to the picker's probe: reachable or not, how fast, and the limit it reported. */
    data class ProviderLive(
        val state: LiveState,
        val latencyMs: Long? = null,
        val error: String? = null,
        val limit: String? = null
    )

    /** How a provider answered the probe: HTTP counts as reachable (only a connection error is DOWN). */
    enum class LiveState { CHECKING, UP, DOWN, KEY, UNKNOWN }

    /** What one model's status line says: [text] in [tone], plus the endpoint's limit and the last chat's outcome. */
    data class ModelLive(val tone: LiveTone, val text: String, val limit: String? = null, val last: String? = null)

    /** The status line's color group (the picker maps it to a color). */
    enum class LiveTone { GOOD, WARN, BAD, NEUTRAL, INFO }

    private data class Outcome(val at: Long, val ok: Boolean, val note: String = "")

    /** Short timeouts: the picker must not hang on a dead gateway. */
    private val probeClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    /**
     * Asks every provider's endpoint one cheap GET so the picker shows what is up *right now*: any HTTP answer counts
     * as reachable (a wrong path is still a living server), a rate-limit header is kept as the limit left, and only a
     * connection error is "down". A built-in provider has no endpoint of its own here — it is shown from the list of
     * providers with a saved key instead ("key connected" / "not tested yet").
     */
    fun probeProviders() {
        backendScope.launch {
            val models = _allModels.value
            if (models.isEmpty()) return@launch
            val providers = models.map { providerOf(it.id) }.distinct()
            _providerLive.value = providers.associateWith { ProviderLive(LiveState.CHECKING) }
            _liveVersion.update { it + 1 }
            val customs = client.customProviders().getOrNull().orEmpty().associateBy { it.id }
            val connected = connectedIds.value
            val probed = providers.map { pid ->
                async(Dispatchers.IO) {
                    val offline = models.any {
                        providerOf(it.id) == pid && com.aishub.data.offline.OfflineAi.isOfflineModel(it.id)
                    }
                    pid to when {
                        offline -> ProviderLive(
                            state = if (com.aishub.data.offline.OfflineAi.serverAlive()) LiveState.UP else LiveState.DOWN,
                            error = if (com.aishub.data.offline.OfflineAi.serverAlive()) null
                            else L.opencode.model.serverStopped
                        )
                        else -> {
                            val base = customs[pid]?.base_url?.trimEnd('/')
                            if (base.isNullOrBlank()) {
                                ProviderLive(if (pid in connected) LiveState.KEY else LiveState.UNKNOWN)
                            } else {
                                probeEndpoint(base)
                            }
                        }
                    }
                }
            }.awaitAll().toMap()
            _providerLive.value = probed
            _liveVersion.update { it + 1 }
        }
    }

    /** One GET on the provider's models endpoint: any HTTP answer is "reachable" with its latency; the limit headers are kept. */
    private suspend fun probeEndpoint(base: String): ProviderLive {
        val urls = buildList {
            add("$base/models")
            if (!base.endsWith("/v1")) add("$base/v1/models")
        }
        var lastError: String? = null
        for (url in urls) {
            val started = System.currentTimeMillis()
            val res = runCatching {
                probeClient.newCall(Request.Builder().url(url).get().build()).execute().use { r -> r.code to r.headers }
            }
            val err = res.exceptionOrNull()
            if (err != null) {
                lastError = err.message?.lineSequence()?.firstOrNull()?.trim()?.take(60)
                    ?: L.opencode.model.unreachable
                continue
            }
            val (code, headers) = res.getOrThrow()
            return ProviderLive(
                state = LiveState.UP,
                latencyMs = System.currentTimeMillis() - started,
                limit = limitText(headers, code)
            )
        }
        return ProviderLive(state = LiveState.DOWN, error = lastError ?: L.opencode.model.unreachable)
    }

    /** The limit a models endpoint reports on its response, as the picker shows it (null when it reports none). */
    private fun limitText(h: Headers, code: Int): String? {
        val parts = mutableListOf<String>()
        val retryAfter = h["retry-after"]?.trim()?.toLongOrNull()
        if (code == 429) parts += L.opencode.model.limitRetry(dur((retryAfter ?: 60L) * 1000))
        val remaining = (h["x-ratelimit-remaining-requests"] ?: h["x-ratelimit-remaining"])?.trim()?.toLongOrNull()
        if (remaining != null) parts += L.opencode.model.limitRequests(remaining)
        val resetRaw = (h["x-ratelimit-reset-seconds"] ?: h["x-ratelimit-reset"])?.trim()
        if (remaining != null && !resetRaw.isNullOrBlank()) {
            val resetMs = resetRaw.toLongOrNull()?.let { n ->
                when {
                    n > 1_000_000_000L -> n * 1000 // epoch seconds
                    n > 1_000_000L -> n // epoch millis
                    else -> System.currentTimeMillis() + n * 1000 // seconds until reset
                }
            } ?: runCatching { java.time.Instant.parse(resetRaw).toEpochMilli() }.getOrNull()
            val delta = (resetMs ?: 0L) - System.currentTimeMillis()
            if (resetMs != null && delta in 1..86_400_000L) parts += L.opencode.model.limitReset(dur(delta))
        }
        return parts.joinToString(" · ").ifBlank { null }
    }

    /** A short duration for a status line: "45s", "12m", "3h", "2d". */
    private fun dur(ms: Long): String = when {
        ms < 60_000L -> L.opencode.model.durS((ms / 1000).coerceAtLeast(1))
        ms < 3_600_000L -> L.opencode.model.durM(ms / 60_000)
        ms < 86_400_000L -> L.opencode.model.durH(ms / 3_600_000)
        else -> L.opencode.model.durD(ms / 86_400_000)
    }

    /**
     * The picker's line under [modelId]: the endpoint's probe (or "checking"), a cooldown, what the last chat did and
     * the limit the endpoint reports. Null when there is nothing to say yet.
     */
    fun liveOf(modelId: String): ModelLive? {
        val now = System.currentTimeMillis()
        val rest = (resting[modelId] ?: 0L).takeIf { it > now }
        val out = lastOutcome[modelId]
        val live = _providerLive.value[providerOf(modelId)]
        if (com.aishub.data.offline.OfflineAi.isOfflineModel(modelId)) {
            return if (com.aishub.data.offline.OfflineAi.serverAlive()) {
                ModelLive(LiveTone.INFO, L.opencode.model.liveDevice)
            } else {
                ModelLive(LiveTone.WARN, L.opencode.model.liveDeviceDown)
            }
        }
        val probed: ModelLive = when (live?.state) {
            LiveState.CHECKING -> ModelLive(LiveTone.NEUTRAL, L.opencode.model.liveChecking)
            LiveState.UP -> ModelLive(
                LiveTone.GOOD,
                live.latencyMs?.let { L.opencode.model.liveUp(it) } ?: L.opencode.model.liveUpPlain
            )
            LiveState.DOWN -> ModelLive(LiveTone.BAD, L.opencode.model.liveDown(live.error ?: L.opencode.model.unreachable))
            LiveState.KEY -> ModelLive(LiveTone.GOOD, L.opencode.model.liveKey)
            LiveState.UNKNOWN, null -> ModelLive(LiveTone.NEUTRAL, L.opencode.model.liveUnknown)
        }
        if (rest == null && out == null && live == null) return null
        val text = when {
            rest != null -> L.opencode.model.restingFor(dur(rest - now))
            else -> probed.text
        }
        val tone = when {
            rest != null -> LiveTone.WARN
            else -> probed.tone
        }
        val last = out?.let {
            val when_ = ago(it.at)
            if (it.ok) L.opencode.model.lastWorked(when_)
            else L.opencode.model.lastFailed(when_) +
                it.note.takeIf { n -> n.isNotBlank() }?.let { n -> " · $n" }.orEmpty()
        }
        return ModelLive(tone = tone, text = text, limit = live?.limit, last = last)
    }

    /** The provider id of a "provider/model" id. */
    fun providerOf(modelId: String): String = modelId.substringBefore('/')

    fun isModelVisible(modelId: String): Boolean =
        providerOf(modelId) !in prefs.hiddenProviders.value && modelId !in prefs.hiddenModels.value &&
            modelId !in prefs.brokenModels.value

    /** Turns one model on or off in the picker. */
    fun setModelEnabled(modelId: String, enabled: Boolean) {
        prefs.setHiddenModels(if (enabled) prefs.hiddenModels.value - modelId else prefs.hiddenModels.value + modelId)
        publishModels()
    }

    /** Turns a whole provider on or off in the picker; its models keep their own on/off for when it is back on. */
    fun setProviderEnabled(providerId: String, enabled: Boolean) {
        prefs.setHiddenProviders(if (enabled) prefs.hiddenProviders.value - providerId else prefs.hiddenProviders.value + providerId)
        publishModels()
    }

    /** Turns every model of a provider on or off at once. */
    fun setProviderModelsEnabled(providerId: String, enabled: Boolean) {
        val ids = _allModels.value.map { it.id }.filter { providerOf(it) == providerId }.toSet()
        prefs.setHiddenModels(if (enabled) prefs.hiddenModels.value - ids else prefs.hiddenModels.value + ids)
        publishModels()
    }

    /**
     * The user connected [providerId] (a pasted key or a sign-in): the chat moves to its free models as soon as the
     * fresh list is in, so the key is used right away instead of the chat staying on a busy keyless model. Never a
     * paid model by itself; a chat already on a paid model stays where it is.
     */
    fun selectModelOf(providerId: String) {
        pendingProvider = providerId
        refreshModels()
    }

    /**
     * Puts the turned-on models of [allModels] in the picker, and picks the chat's model again when it is gone:
     * what was picked before (if still there), else OpenCode's default, else the first one.
     */
    private fun publishModels() {
        val all = _allModels.value
        val list = all.filter { isModelVisible(it.id) }
        _availableModels.value = list
        _modelsError.value = when {
            all.isEmpty() -> L.agent.openCodeChatBackend.noModelsConnectAProviderIn
            list.isEmpty() -> L.agent.openCodeChatBackend.allModelsAreTurnedOffTurn
            else -> null
        }
        val cur = _selectedModelId.value
        val curOk = cur.isNotBlank() && list.any { it.id == cur }
        // a provider the user just connected: the chat moves to its free models (never to a paid one by itself)
        pendingProvider?.let { provider ->
            pendingProvider = null
            if (!curOk || _allModels.value.firstOrNull { it.id == cur }?.isFree == true) {
                list.filter { providerOf(it.id) == provider && it.isFree && it.id !in prefs.brokenModels.value }
                    .minWithOrNull(compareBy({ rank(it.id) }, { it.displayName.lowercase() }))
                    ?.let { m ->
                        _selectedModelId.value = m.id
                        _variant.value = rememberedVariant(m.id)
                        return
                    }
            }
        }
        if (!curOk) {
            val pick = prefs.model.value.takeIf { p -> list.any { it.id == p } }
                // nothing picked yet: the free model known to work best (OpenCode's default is often a free model whose
                // shared limit is used up)
                ?: list.filter { it.isFree && rank(it.id) < FreeNoKeyProviders.BEST.size }.minByOrNull { rank(it.id) }?.id
                ?: defaultModelId?.takeIf { d -> list.any { it.id == d } }
                ?: list.firstOrNull()?.id.orEmpty()
            if (store.currentConversation.value?.agent != AgentKind.OPENCODE || store.currentConversation.value?.id !in createdSnapshot()) {
                _selectedModelId.value = pick
                _variant.value = rememberedVariant(pick)
            }
        }
    }

    private fun createdSnapshot(): Set<String> = synchronized(created) { created.toSet() }

    fun refreshAgents() {
        backendScope.launch {
            client.get("/agent").onSuccess { res ->
                _agents.value = res.obj().a("data").orEmpty().mapNotNull { it.obj() }
                    .filter { it.bool("hidden") != true && it.str("mode") != "subagent" }
                    .map { OpenCodeAgent(it.str("id").orEmpty(), it.str("name") ?: it.str("id").orEmpty(), it.str("description").orEmpty()) }
            }
        }
    }

    suspend fun refreshSessions() {
        val res = client.get("/session?limit=200&parentID=null").getOrElse { return }
        // sub-agent sessions (made by the task tool) have a parentID: the sidebar nests them under their chat
        val all = client.get("/session?limit=300").getOrNull()
        val active = client.get("/session/active").getOrNull().obj().o("data")
        val roots = res.obj().a("data").orEmpty().mapNotNull { it.obj() }
        val children = all.obj().a("data").orEmpty().mapNotNull { it.obj() }.filter { !it.str("parentID").isNullOrBlank() }
        val list = (roots + children).mapNotNull { s -> conversationOf(s, active) }.distinctBy { it.id }
        backendScope.launch(worker) {
            synchronized(created) { list.forEach { created.add(it.id) } }
            running.clear()
            active?.keys?.let { running.addAll(it) }
            val serverIds = list.map { it.id }.toSet()
            localConversations.keys.removeAll(serverIds)
            publishConversations(list)
        }
    }

    private var lastServerList: List<Conversation> = emptyList()

    private fun publishConversations(serverList: List<Conversation>? = null) {
        if (serverList != null) lastServerList = serverList
        val merged = (localConversations.values + lastServerList.map { c -> c.copy(isRunning = c.id in running) })
            .distinctBy { it.id }
            .sortedByDescending { it.updatedAt }
        _conversations.value = merged
    }

    private fun conversationOf(s: JsonObject, active: JsonObject?): Conversation? {
        val id = s.str("id") ?: return null
        val dir = s.o("location").str("directory").orEmpty()
        return Conversation(
            id = id,
            title = s.str("title")?.let { com.aishub.data.remote.PromptExpansion.cleanTitle(it) }?.takeIf { it.isNotBlank() } ?: "New Chat",
            modelId = OpenCodeTranscript.modelRef(s.o("model")).orEmpty(),
            sessionId = id,
            createdAt = s.o("time").long("created") ?: 0L,
            updatedAt = s.o("time").long("updated") ?: 0L,
            isRunning = active?.containsKey(id) == true,
            workspaceUri = if (dir.isBlank()) "" else "file://$dir",
            parentConversationId = s.str("parentID")?.takeIf { it.isNotBlank() },
            // a sub-agent session is named after its task; the agent that ran it (e.g. "explore") labels it
            subagentRole = s.str("parentID")?.takeIf { it.isNotBlank() }?.let { s.str("title")?.takeIf { t -> t.isNotBlank() } ?: s.str("agent") },
            subagentTypeName = s.str("parentID")?.takeIf { it.isNotBlank() }?.let { s.str("agent") },
            agent = AgentKind.OPENCODE,
            archived = s.o("time").long("archived") != null
        )
    }

    // ------------------------------------------------------------------ AgentChatBackend

    override fun startNewChat() {
        val id = newId("ses", descending = true)
        val conv = Conversation(
            id = id,
            title = "New Chat",
            modelId = _selectedModelId.value,
            sessionId = id,
            workspaceUri = defaultWorkspaceUri(),
            agent = AgentKind.OPENCODE
        )
        _selectedModelId.value = prefs.model.value.takeIf { p -> _availableModels.value.any { it.id == p } } ?: _selectedModelId.value
        _variant.value = rememberedVariant(_selectedModelId.value)
        _agent.value = prefs.agent.value
        store.currentConversation.value = conv.copy(modelId = _selectedModelId.value)
        _conversationError.value = null
        _isLoadingConversation.value = false
        _isStreaming.value = false
        _pendingPermissions.value = emptyList()
        _notice.value = null
        backendScope.launch(worker) {
            attachedId = id
            transcript.reset(id)
            emitNow()
        }
    }

    /** The folder of the fresh chat (nothing sent yet). */
    fun setWorkspaceOfNewChat(path: String) {
        val conv = store.currentConversation.value ?: return
        if (conv.agent != AgentKind.OPENCODE || conv.id in createdSnapshot() || path.isBlank()) return
        store.currentConversation.value = conv.copy(workspaceUri = if (path.startsWith("file://")) path else "file://$path")
    }

    override fun selectConversation(id: String) {
        val conv = _conversations.value.find { it.id == id }
            ?: Conversation(id = id, title = L.agent.openCodeChatBackend.opencodeChat, sessionId = id, agent = AgentKind.OPENCODE)
        store.currentConversation.value = conv
        if (conv.modelId.isNotBlank()) _selectedModelId.value = conv.modelId
        _variant.value = null
        _conversationError.value = null
        _isLoadingConversation.value = true
        _pendingPermissions.value = emptyList()
        _notice.value = null
        _messages.value = emptyList()
        backendScope.launch(worker) {
            attachedId = id
            transcript.reset(id)
            synchronized(created) { created.add(id) }
            reload(id)
            _isLoadingConversation.value = false
        }
    }

    /**
     * Loads the chat's messages, pending approvals and questions from OpenCode (on [worker]).
     *
     * [latestOnly] (a reply just ended, the app came back, the event stream reconnected): only what may have changed is
     * read, the newest page of messages, and merged into what the chat already shows, instead of every message of the
     * chat again. When that page doesn't reach back to a message already shown (more changed than one page), the rest
     * is read as in a full load.
     */
    private suspend fun reload(id: String, latestOnly: Boolean = false) {
        val reloadStartedAt = System.nanoTime()
        val items = mutableListOf<JsonObject>()
        var res = client.get("/session/$id/message?limit=200&order=desc")
        var pages = 0
        var merge = false
        while (true) {
            val body = res.getOrElse { e ->
                if (attachedId == id) _conversationError.value = L.agent.openCodeChatBackend.couldNotLoadThisChatMessage(e.message)
                return
            }.obj()
            val page = body.a("data").orEmpty().mapNotNull { it.obj() }
            items.addAll(page)
            val next = body.o("cursor").str("next")
            if (page.isEmpty() || next.isNullOrBlank() || ++pages >= 10) break
            // the newest page reaches back to what is shown: nothing older changed
            if (latestOnly && pages == 1 && attachedId == id && transcript.reachesKnown(page)) {
                merge = true
                break
            }
            res = client.get("/session/$id/message?limit=200&cursor=${java.net.URLEncoder.encode(next, "UTF-8")}")
        }
        val active = client.get("/session/active").getOrNull().obj().o("data")?.containsKey(id) == true
        val sessionInfo = client.get("/session/$id").getOrNull().obj().o("data")
        val perms = client.get("/session/$id/permission").getOrNull().obj().a("data").orEmpty().mapNotNull { it.obj() }
        val forms = client.get("/session/$id/form").getOrNull().obj().a("data").orEmpty().mapNotNull { it.obj() }
        if (attachedId != id) return
        // a turn started while this was loading (a message sent right after the last reply): the snapshot is older than
        // what is on screen, and the turn's end loads it again
        if (!active && transcript.isTurnActive && turnStartedAt > reloadStartedAt) return
        if (merge) transcript.mergeHistory(items, active) else transcript.loadHistory(items, active)
        transcript.pendingPermissions.clear()
        transcript.pendingForms.clear()
        for (p in perms) permissionOf(p)?.let { transcript.addPermission(it) }
        for (f in forms) {
            if (f.o("state").str("status")?.let { it != "pending" } == true) continue
            val fid = f.str("id") ?: continue
            transcript.addForm(OpenCodeTranscript.Form(fid, id, f.str("title").orEmpty(), f.a("fields").orEmpty().mapNotNull { it.obj() },
                f.o("metadata") ?: JsonObject(emptyMap())))
        }
        sessionInfo?.let { s ->
            OpenCodeTranscript.modelRef(s.o("model"))?.let {
                _selectedModelId.value = it
                _variant.value = s.o("model").str("variant")
            }
            s.str("agent")?.let { a ->
                sessionAgents[id] = a
                // the short agent for a model on this phone is picked by the app per message, never shown as the choice
                if (a !in APP_AGENTS) _agent.value = a
            }
        }
        if (active) {
            running.add(id)
            lastActivityAt = System.currentTimeMillis()
            startWatchdog()
        } else running.remove(id)
        emitNow()
    }

    private fun permissionOf(p: JsonObject): OpenCodeTranscript.Permission? {
        val id = p.str("id") ?: return null
        return OpenCodeTranscript.Permission(
            id = id,
            sessionId = p.str("sessionID").orEmpty(),
            action = p.str("action").orEmpty(),
            resources = p.a("resources").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
            save = p.a("save").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
            toolCallId = p.o("source").str("id"),
            messageId = p.o("source").str("messageID"),
            metadata = p.o("metadata") ?: JsonObject(emptyMap())
        )
    }

    /** Everything that may have been missed while the event stream was down. */
    private suspend fun resync() {
        diag("resync: reloading sessions + attached chat")
        refreshSessions()
        attachedId?.takeIf { it in createdSnapshot() }?.let { reload(it, latestOnly = true) }
    }

    override fun sendMessage(content: String) {
        // every message counts toward today's per-gateway usage (the picker's daily-limit line)
        prefs.recordRequest(_selectedModelId.value)
        val atts = store.attachments.value
        if (content.isBlank() && atts.isEmpty()) return
        val conv = store.currentConversation.value ?: return
        if (conv.agent != AgentKind.OPENCODE) {
            _toasts.tryEmit("This chat is not an OpenCode chat — the message was not sent.")
            return
        }
        if (_state.value.isBlocking) {
            _toasts.tryEmit("OpenCode is not available: ${_state.value.label}. Check Settings → OpenCode.")
            return
        }
        // An empty picker means the model list never arrived: reload it and say so instead of
        // posting into a session with no model, where the reply would stall with no feedback.
        // a model on this phone never needs the cloud picker: an empty or failed model list must
        // not block sending to Offline AI (it is chosen and served locally)
        if (!com.aishub.data.offline.OfflineAi.isOfflineModel(_selectedModelId.value) &&
            (_allModels.value.isEmpty() || _selectedModelId.value.isBlank())) {
            refreshModels()
            _toasts.tryEmit("No model is loaded yet — reloading the model list. Try sending again in a few seconds.")
            return
        }
        store.attachments.value = emptyList()
        // a prompt the user sends starts the count of automatic model switches again (an automatic resend does not)
        if (autoResending) autoResending = false else autoSwitches = 0
        val text = content.trim()
        val title = if (conv.title == "New Chat" || conv.title.isBlank()) {
            val first = com.aishub.data.remote.PromptExpansion.collapse(text.ifBlank { L.agent.openCodeChatBackend.attachment }).lines().firstOrNull { it.isNotBlank() } ?: L.agent.openCodeChatBackend.chat
            first.take(40) + if (first.length > 40) "..." else ""
        } else conv.title
        val updated = conv.copy(title = title, updatedAt = System.currentTimeMillis(), modelId = _selectedModelId.value)
        store.currentConversation.value = updated
        _isStreaming.value = true
        _conversationError.value = null
        val msgId = newId("msg", descending = false)
        backendScope.launch(worker) {
            if (attachedId != conv.id) {
                attachedId = conv.id
                transcript.reset(conv.id)
            }
            // OpenCode was still replying in this chat: the message waits in its queue (its checkpoint is mid-turn)
            val busy = transcript.isTurnActive
            // images show as previews, other files sent by the app by name; files by path come from the text's list
            val images = atts.filter { it.isImage && !it.base64.isNullOrBlank() }
            transcript.addLocalPrompt(msgId, text, atts.filter { !it.reference && it !in images }.map { it.name }, images)
            turnStartedAt = System.nanoTime()
            lastActivityAt = System.currentTimeMillis()
            firstOutputAt = 0L
            startWatchdog()
            emitNow()
            // a model on this phone (Offline AI): started first when it is not running, else OpenCode would wait for
            // a server that is not there and the chat would only say "no answer" after a while
            val offlineModel = _selectedModelId.value
            diagCardShown = false
            diagExecSeen = false
            diagSendSeq++
            retryResumeAt = 0
            diag("send model=$offlineModel conv=${conv.id}")
            // pre-execution net: launched BEFORE the prompt POST, so even a post that blocks forever (or an
            // ensureRunning that goes quiet) surfaces the ring after ~25s of no activity — the watchdog can
            // not see any of this because no turn ever starts
            val seq = diagSendSeq
            backendScope.launch(worker) {
                while (seq == diagSendSeq && !diagExecSeen && !diagCardShown && attachedId == conv.id) {
                    delay(10_000)
                    if (System.currentTimeMillis() - lastActivityAt < 25_000) continue
                    diagCardShown = true
                    diag("no execution.started and no activity for 25s — pre-execution stall")
                    transcript.addError("Offline diag (debug build)", diagTail())
                    emitNow()
                    break
                }
            }
            if (com.aishub.data.offline.OfflineAi.isOfflineModel(offlineModel)) {
                // the provider with the downloaded models must exist in OpenCode: a save that failed at app
                // start (bridge not up yet) would fail EVERY offline send with an unknown provider — reconnect
                // it here, the one place the bridge is definitely running
                val hadProvider = com.aishub.data.offline.OfflineAi.ensureProvider()
                diag("offline provider present=$hadProvider")
                var shown: String? = null
                val why = com.aishub.data.offline.OfflineAi.ensureRunning(offlineModel) { line ->
                    lastActivityAt = System.currentTimeMillis()
                    if (line != shown) {
                        shown = line
                        transcript.setNotice(L.agent.openCodeChatBackend.startingTheOfflineModel(line.take(120)))
                        emitNow()
                    }
                }
                if (shown != null) { transcript.setNotice(null); emitNow() }
                lastActivityAt = System.currentTimeMillis()
                diag("ensureRunning → ${if (why == null) "model running" else "FAILED: $why"}")
                if (why != null) {
                    fail(msgId, L.agent.openCodeChatBackend.theOfflineModelIsNotRunning, java.io.IOException(why))
                    return@launch
                }
            }
            // Offline AI with Quick replies: the bridge's short agent (a few lines of prompt, no tools) instead of the
            // chosen one, whose prompt and tool list (~6,400 tokens) the phone would read for minutes before answering
            // a model that can not take tools (its provider refused them before): the bridge's
            // short no-tools agent, since OpenCode sends its tool list to every model.
            // Free gateways that can not carry tools at all (AI Horde's queue caps, Inferway/Kitani's API) also get
            // the short chat agent; free-ai keeps the build agent — the probe finishes its tool chats every run.
            val agentNow = when {
                com.aishub.data.offline.OfflineAi.quickChat(offlineModel) -> OFFLINE_AGENT
                isChatOnly(offlineModel) -> CHAT_AGENT
                isUncensoredFree(offlineModel) -> CHAT_AGENT
                else -> _agent.value
            }
            if (conv.id !in createdSnapshot()) {
                localConversations[conv.id] = updated
                running.add(conv.id)
                publishConversations()
                val body = buildJsonObject {
                    put("id", conv.id)
                    workspacePath(conv)?.let { dir -> put("location", buildJsonObject { put("directory", dir) }) }
                    modelRefJson(_selectedModelId.value, _variant.value)?.let { put("model", it) }
                    if (agentNow.isNotBlank() && agentNow != "build") put("agent", agentNow)
                    // permissions must follow agentNow: session rules override the agent's, so Build's
                    // ask/auto shell rules would re-open tools on the short chat agent (junk "Done" replies)
                    sessionRules(prefs.permissionMode.value, agentNow)?.let { put("permissions", it) }
                }
                val r = client.post("/session", body)
                if (r.isFailure) {
                    fail(msgId, L.agent.openCodeChatBackend.couldNotStartTheOpencodeChat, r.exceptionOrNull())
                    return@launch
                }
                synchronized(created) { created.add(conv.id) }
                sessionAgents[conv.id] = agentNow
            } else {
                running.add(conv.id)
                publishConversations()
                // the model was switched to or from one on this phone: the chat changes to or from the short agent
                val had = sessionAgents[conv.id]
                val agentChanged = (had == null && agentNow in APP_AGENTS) || (had != null && had != agentNow)
                // session rules override the agent's, so Build's ask/auto must not re-open tools on chat/offline:
                // re-applied every send (permissions PATCH is cheap and safe)
                val forceNoTools = agentNow in APP_AGENTS
                diag("session reuse: agentNow=$agentNow agentChanged=$agentChanged forceNoTools=$forceNoTools")
                // agent is only re-forced when it actually changed — POSTing /agent every turn can
                // drop the session's model (a separate endpoint) and leave prompts modelless
                if (agentChanged) {
                    val agentResult = client.post("/session/${conv.id}/agent", buildJsonObject { put("agent", agentNow) })
                    if (agentResult.isSuccess) {
                        sessionAgents[conv.id] = agentNow
                        // agent change may clear the model — re-set it so the prompt has a model
                        modelRefJson(_selectedModelId.value, _variant.value)?.let { ref ->
                            client.post("/session/${conv.id}/model", buildJsonObject { put("model", ref) })
                        }
                    } else {
                        val err = agentResult.exceptionOrNull()?.message
                        Log.w(TAG, "could not set the agent $agentNow on ${conv.id}: $err")
                        _toasts.tryEmit("Could not switch to $agentNow: $err")
                    }
                }
                if (agentChanged || forceNoTools) {
                    client.api(
                        "PATCH", "/session/${conv.id}",
                        buildJsonObject {
                            put("permissions", sessionRules(prefs.permissionMode.value, agentNow) ?: JsonArray(emptyList()))
                        }
                    ).onFailure {
                        Log.w(TAG, "could not deny tools on ${conv.id}: ${it.message}")
                        _toasts.tryEmit("Could not block tools: ${it.message}")
                    }
                }
            }
            // project checkpoint (when on): the files right before OpenCode gets the message
            if (busy) com.aishub.data.checkpoint.ProjectCheckpoints.beforeTurnInBackground(AgentKind.OPENCODE, conv.id, updated.workspaceUri, msgId, text)
            else com.aishub.data.checkpoint.ProjectCheckpoints.beforeTurn(AgentKind.OPENCODE, conv.id, updated.workspaceUri, msgId, text)
            val files = mutableListOf<JsonObject>()
            val notes = mutableListOf<String>()
            for (a in atts) attachmentPart(a, files, notes)
            val promptText = (listOf(text) + notes).filter { it.isNotBlank() }.joinToString("\n\n")
            // "/name …" picked from the "/" menu: one of OpenCode's commands runs through its command call (OpenCode
            // stores the command's own prompt as the message, so the typed one is dropped); a skill is attached
            val typed = com.aishub.data.remote.PromptExpansion.collapse(text).trim()
            val slashName = Regex("^/([A-Za-z0-9_.:-]+)(\\s|$)").find(typed)?.groupValues?.get(1)
            if (slashName != null && slashName in commandNames) {
                val args = typed.removePrefix("/$slashName").trim()
                val r = client.post("/session/${conv.id}/command", buildJsonObject {
                    put("name", slashName)
                    put("text", (listOf(args) + notes).filter { it.isNotBlank() }.joinToString("\n\n"))
                    if (files.isNotEmpty()) put("files", JsonArray(files))
                })
                if (r.isFailure) fail(msgId, L.agent.openCodeChatBackend.opencodeDidNotRunSlashname(slashName), r.exceptionOrNull())
                else {
                    transcript.dropLocal(msgId)
                    emitNow()
                }
                return@launch
            }
            val promptBody = buildJsonObject {
                put("id", msgId)
                put("text", promptText.ifBlank { "See the attached file." })
                if (files.isNotEmpty()) put("files", JsonArray(files))
                if (slashName != null && slashName in skillIds) put("skills", buildJsonArray { add(buildJsonObject { put("id", slashName) }) })
            }
            var r = client.post("/session/${conv.id}/prompt", promptBody)
            if (r.isFailure) {
                // The server's handler can crash before answering (a500 with an err_ ref): confirm the message did
                // not land — it may have been taken after all — and when it truly was not, try once more, so one
                // transient crash never loses what the user typed
                if (messageLanded(conv.id, msgId)) r = Result.success(JsonNull)
                else if (r.exceptionOrNull() is OpenCodeApiException &&
                    (r.exceptionOrNull() as OpenCodeApiException).code >= 500) {
                    delay(1_500)
                    r = client.post("/session/${conv.id}/prompt", promptBody)
                }
            }
            diag("prompt POST → ${if (r.isSuccess) "ok" else "FAIL: ${r.exceptionOrNull()?.message}"}")
            if (r.isFailure) fail(msgId, L.agent.openCodeChatBackend.opencodeDidNotTakeTheMessage, r.exceptionOrNull())
        }
    }

    private fun attachmentPart(a: ChatAttachment, files: MutableList<JsonObject>, notes: MutableList<String>) {
        // its own data, or (a picture shown from a saved file) the file's
        val b64 = com.aishub.data.media.InlineMediaStore.base64Of(a)
        // a file by path is already listed in the message's text; only an image's shrunk copy is sent itself
        if (a.reference && b64.isNullOrBlank()) return
        val mime = a.mimeType ?: if (a.isImage) "image/png" else "application/octet-stream"
        if (b64.isNullOrBlank()) {
            if (a.path.startsWith("/")) notes.add("Attached file: ${a.path}")
            return
        }
        if (a.isImage || mime.startsWith("image/")) {
            files.add(buildJsonObject {
                put("uri", "data:$mime;base64,$b64")
                put("name", a.name)
                put("source", buildJsonObject { put("type", "inline") })
            })
            return
        }
        // other files never come inline any more: they go by path (see AttachedFiles)
        notes.add("(The attachment ${a.name} could not be sent)")
    }

    /** Whether the server already has [msgId] in this session (a prompt POST can fail after the message was taken). */
    private suspend fun messageLanded(sessionId: String, msgId: String): Boolean =
        client.get("/session/$sessionId/message?limit=200&order=desc").getOrNull()
            ?.obj()?.a("data").orEmpty().any { it.obj().str("id") == msgId }

    private suspend fun fail(msgId: String, title: String, e: Throwable?) {
        Log.w(TAG, "$title: ${e?.message}")
        transcript.removeLocalPrompt(msgId)
        // the diag ring travels with every failure card so one screenshot shows the pipeline state
        diagCardShown = true
        transcript.addError(title, errorDetail(e) + "\n\n" + diagTail())
        attachedId?.let { running.remove(it) }
        publishConversations()
        emitNow()
        _isStreaming.value = false
    }

    /**
     * What the error banner shows: the server's own message and its `err_…` ref, plus the end of the OpenCode
     * server's log (the bridge keeps the recent lines) — "check server logs" must not be a dead end on a phone,
     * where the user has no terminal open next to it.
     */
    private suspend fun errorDetail(e: Throwable?): String {
        val base = e?.message ?: L.agent.openCodeChatBackend.unknownError
        if (e !is OpenCodeApiException) return base
        // the log is a bonus: a bridge that does not answer within a moment must not hold the banner back
        val logs = withTimeoutOrNull(3_000) { client.status() }?.getOrNull()?.logs.orEmpty()
            .filter { it.isNotBlank() }.takeLast(6)
        val ref = e.ref?.let { " ($it)" } ?: ""
        return base + ref + if (logs.isEmpty()) "" else
            "\n" + L.agent.openCodeChatBackend.serverLogLines(logs.joinToString("\n"))
    }

    /** Stops a chat's turn, open or not. */
    suspend fun interrupt(id: String): Result<Unit> {
        transcript.noteAppInterrupt()
        return client.post("/session/$id/interrupt").map { }
    }

    override fun stopStreaming() {
        val id = store.currentConversation.value?.takeIf { it.agent == AgentKind.OPENCODE }?.id ?: return
        backendScope.launch {
            transcript.noteAppInterrupt()
            client.post("/session/$id/interrupt").onFailure { _toasts.tryEmit("Could not stop: ${it.message}") }
        }
    }

    override fun deleteConversation(id: String) {
        backendScope.launch {
            val existed = id in createdSnapshot()
            val r = if (existed) client.api("DELETE", "/session/$id") else Result.success(JsonNull)
            if (r.isFailure) {
                _toasts.tryEmit("Could not delete the chat: ${r.exceptionOrNull()?.message}")
                return@launch
            }
            backendScope.launch(worker) {
                localConversations.remove(id)
                lastServerList = lastServerList.filter { it.id != id }
                synchronized(created) { created.remove(id) }
                publishConversations()
            }
            if (store.currentConversation.value?.id == id) startNewChat()
        }
    }

    override fun forkConversation(id: String) {
        backendScope.launch {
            client.post("/session/$id/fork", buildJsonObject { })
                .onSuccess { res ->
                    val newId = res.obj().o("data").str("id") ?: res.obj().str("id")
                    refreshSessions()
                    if (newId != null) selectConversation(newId)
                }
                .onFailure { _toasts.tryEmit("Could not copy the chat: ${it.message}") }
        }
    }

    /** Chats already checked for a title in this run of the app. */
    private val titleChecked = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * OpenCode names a new chat itself right after the first message, but only when its title call works: when it fails
     * (no small model, quota, …) the chat keeps no title and the app's first-message title stays. After the first reply,
     * once: if OpenCode set no title by then, one is made with the chat's own model in a single stateless call (only the
     * first message, no chat context) and saved as the chat's title.
     */
    private fun titleIfMissing(sessionId: String) {
        val prompts = transcript.userPrompts()
        if (prompts.size != 1 || !titleChecked.add(sessionId)) return
        val raw = prompts.first()
        val typed = com.aishub.data.remote.PromptExpansion.cleanTitle(raw).trim()
        val files = com.aishub.data.files.AttachedFiles.parse(raw).map { it.path.substringAfterLast('/') }
        val subject = listOfNotNull(
            typed.takeIf { it.isNotBlank() },
            files.takeIf { it.isNotEmpty() }?.let { "Attached files: " + it.joinToString(", ") }
        ).joinToString("\n").take(900)
        if (subject.isBlank()) return
        val model = modelRefJson(_selectedModelId.value)
        backendScope.launch {
            delay(6_000)
            val current = client.get("/session/$sessionId").getOrNull().obj().o("data").str("title")
            if (!current.isNullOrBlank()) return@launch
            // one stateless call with just this prompt (the chat's own context would be its whole system prompt, tools
            // and history); an OpenCode without it gets no title rather than that heavy call
            val text = client.post("/experimental/generate/text", buildJsonObject {
                put("prompt", "Name this conversation for a list of past chats: reply with a title of three to five words and " +
                    "nothing else (one line, no quotes, no trailing period). Name the subject; do not answer the request.\n\n" +
                    "First message:\n$subject")
                model?.let { put("model", it) }
            }).getOrNull().obj().o("data").str("text") ?: return@launch
            val title = com.aishub.data.remote.PromptExpansion.cleanTitle(text).lines().firstOrNull { it.isNotBlank() }
                ?.trim()?.trim('"', '\'', '`')?.removeSuffix(".")?.take(60)?.takeIf { it.isNotBlank() } ?: return@launch
            client.api("PATCH", "/session/$sessionId", buildJsonObject { put("title", title) })
                .onSuccess { backendScope.launch(worker) { applyTitle(sessionId, title) } }
                .onFailure { Log.w(TAG, "could not save the title of $sessionId: ${it.message}") }
        }
    }

    /** A chat's new title, in the list and on the open chat. */
    private fun applyTitle(sessionId: String, title: String) {
        lastServerList = lastServerList.map { if (it.id == sessionId) it.copy(title = title) else it }
        localConversations[sessionId]?.let { localConversations[sessionId] = it.copy(title = title) }
        publishConversations()
        store.currentConversation.value?.takeIf { it.id == sessionId }?.let { store.currentConversation.value = it.copy(title = title) }
    }

    fun renameConversation(id: String, title: String) {
        backendScope.launch {
            client.api("PATCH", "/session/$id", buildJsonObject { put("title", title) })
                .onSuccess { refreshSessions() }
                .onFailure { _toasts.tryEmit("Could not rename: ${it.message}") }
        }
    }

    /** Archives / unarchives a chat (`PATCH /session/{id}` with `archived`); the session.(un)archived event refreshes the list. */
    fun setArchived(id: String, archived: Boolean) {
        backendScope.launch {
            if (id !in createdSnapshot()) return@launch
            client.api("PATCH", "/session/$id", buildJsonObject { put("archived", archived) })
                .onSuccess { refreshSessions() }
                .onFailure { _toasts.tryEmit("Could not ${if (archived) "archive" else "unarchive"} the chat: ${it.message}") }
        }
    }

    /**
     * Messages of a chat that is not open (export / share from the sidebar). Paged like [reload]: OpenCode rejects a
     * `limit` above 200. Throws when OpenCode can not be reached or refuses, so callers show the real error.
     */
    suspend fun loadMessages(id: String): List<ChatMessage> {
        val items = mutableListOf<JsonObject>()
        var body = client.get("/session/$id/message?limit=200&order=desc").getOrThrow().obj()
        var pages = 0
        while (true) {
            val page = body.a("data").orEmpty().mapNotNull { it.obj() }
            items.addAll(page)
            val next = body.o("cursor").str("next")
            if (page.isEmpty() || next.isNullOrBlank() || ++pages >= 10) break
            body = client.get("/session/$id/message?limit=200&cursor=${java.net.URLEncoder.encode(next, "UTF-8")}").getOrThrow().obj()
        }
        val t = OpenCodeTranscript(id)
        t.loadHistory(items, active = false)
        return t.toChatMessages(id)
    }

    // ------------------------------------------------------------------ chat controls

    fun selectModel(modelId: String) {
        _selectedModelId.value = modelId
        _variant.value = rememberedVariant(modelId)
        if (rememberChoices) prefs.setModel(modelId)
        val conv = store.currentConversation.value?.takeIf { it.agent == AgentKind.OPENCODE } ?: return
        store.currentConversation.value = conv.copy(modelId = modelId)
        if (conv.id !in createdSnapshot()) return
        val ref = modelRefJson(modelId, _variant.value) ?: return
        backendScope.launch {
            client.post("/session/${conv.id}/model", buildJsonObject { put("model", ref) })
                .onFailure { _toasts.tryEmit("Could not switch the model: ${it.message}") }
        }
    }

    /**
     * Sets how much the chat's model thinks: one of its variants ([modelVariants]), "none" for no thinking where the model
     * has it, null for its default. Remembered per model for new chats; applies to the next message of this chat.
     */
    fun setVariant(variant: String?) {
        val modelId = _selectedModelId.value
        _variant.value = variant
        if (rememberChoices) prefs.setVariant(modelId, variant)
        val conv = store.currentConversation.value?.takeIf { it.agent == AgentKind.OPENCODE } ?: return
        if (conv.id !in createdSnapshot()) return
        val ref = modelRefJson(modelId, variant) ?: return
        backendScope.launch {
            client.post("/session/${conv.id}/model", buildJsonObject { put("model", ref) })
                .onFailure { _toasts.tryEmit("Could not change thinking: ${it.message}") }
        }
    }

    /** The level last picked for [modelId], while the model still has it. */
    private fun rememberedVariant(modelId: String): String? =
        prefs.variantFor(modelId)?.takeIf { v -> _modelVariants.value[modelId]?.contains(v) != false }

    /** Cancels a provider sign-in that was left open (the settings sheet closed). */
    fun cancelSignIn(integrationId: String, attemptId: String) {
        backendScope.launch { client.cancelOAuth(integrationId, attemptId) }
    }

    /** Switches the model of any chat (open or not); applies to its next message. */
    suspend fun switchModelOf(sessionId: String, modelId: String): Result<Unit> {
        val ref = modelRefJson(modelId, rememberedVariant(modelId)) ?: return Result.failure(IllegalArgumentException("Not an OpenCode model id: $modelId"))
        return client.post("/session/$sessionId/model", buildJsonObject { put("model", ref) }).map { }
    }

    fun selectAgent(agentId: String) {
        _agent.value = agentId
        if (rememberChoices) prefs.setAgent(agentId)
        val conv = store.currentConversation.value?.takeIf { it.agent == AgentKind.OPENCODE } ?: return
        if (conv.id !in createdSnapshot()) return
        backendScope.launch {
            client.post("/session/${conv.id}/agent", buildJsonObject { put("agent", agentId) })
                .onSuccess { sessionAgents[conv.id] = agentId }
                .onFailure { _toasts.tryEmit("Could not switch to $agentId: ${it.message}") }
            client.api("PATCH", "/session/${conv.id}", buildJsonObject { put("permissions", sessionRules(prefs.permissionMode.value, agentId) ?: JsonArray(emptyList())) })
        }
    }

    fun setPermissionMode(mode: String) {
        prefs.setPermissionMode(mode)
        val conv = store.currentConversation.value?.takeIf { it.agent == AgentKind.OPENCODE } ?: return
        if (conv.id !in createdSnapshot()) return
        backendScope.launch {
            client.api("PATCH", "/session/${conv.id}", buildJsonObject { put("permissions", sessionRules(mode, _agent.value) ?: JsonArray(emptyList())) })
                .onFailure { _toasts.tryEmit("Could not change approvals: ${it.message}") }
        }
    }

    // ------------------------------------------------------------------ approvals & questions

    /** [decision]: "once", "always" or "reject". */
    fun replyPermission(requestId: String, decision: String, message: String? = null) {
        backendScope.launch(worker) {
            val perm = transcript.pendingPermissions[requestId]
            val sid = perm?.sessionId?.ifBlank { null } ?: attachedId ?: return@launch
            transcript.removePermission(requestId, rejected = decision == "reject")
            emitNow()
            client.post("/session/$sid/permission/$requestId/reply", buildJsonObject {
                put("decision", decision)
                if (!message.isNullOrBlank()) put("message", message)
            }).onFailure { e ->
                _toasts.tryEmit("Could not answer the request: ${e.message}")
                reload(sid)
            }
        }
    }

    fun approveTool(toolCall: ToolCall) = permissionForTool(toolCall.id) { replyPermission(it, "once") }
    fun rejectTool(toolCall: ToolCall, reason: String?) = permissionForTool(toolCall.id) { replyPermission(it, "reject", reason) }

    private fun permissionForTool(toolCallId: String, action: (String) -> Unit) {
        backendScope.launch(worker) {
            transcript.pendingPermissions.values
                .firstOrNull { it.toolCallId != null && OpenCodeTranscript.safeId(it.toolCallId) == toolCallId }
                ?.let { action(it.id) }
        }
    }

    fun submitChoices(toolCall: ToolCall, responses: List<AskQuestionResponseItemDto>) {
        backendScope.launch(worker) {
            val form = transcript.pendingForms.values.firstOrNull { OpenCodeTranscript.formToolId(it.id) == toolCall.id } ?: return@launch
            val answer = buildJsonObject {
                // the answers come in the order of the questions (two questions may have the same text)
                val byPosition = responses.size == form.questionKeys.size
                for ((i, r) in responses.withIndex()) {
                    if (r.skipped == true) continue
                    val key = (if (byPosition) form.questionKeys[i] else null) ?: form.keyByPrompt[r.question] ?: continue
                    val field = form.fields.firstOrNull { it.str("key") == key } ?: continue
                    val picked = r.selectedOptionIds.orEmpty()
                    val write = r.writeInResponse?.trim().orEmpty()
                    when (field.str("type")) {
                        "multiselect" -> put(key, buildJsonArray {
                            picked.forEach { add(JsonPrimitive(it)) }
                            if (write.isNotBlank()) add(JsonPrimitive(write))
                        })
                        "boolean" -> picked.firstOrNull()?.let { put(key, it == "true") }
                        "number", "integer" -> write.toDoubleOrNull()?.let { n ->
                            if (field.str("type") == "integer") put(key, n.toLong()) else put(key, n)
                        }
                        else -> {
                            val v = write.ifBlank { picked.joinToString(", ") }
                            if (v.isNotBlank()) put(key, v)
                        }
                    }
                }
            }
            transcript.removeForm(form.id)
            emitNow()
            client.post("/session/${form.sessionId}/form/${form.id}/reply", buildJsonObject { put("answer", answer) })
                .onFailure { e ->
                    _toasts.tryEmit("Could not send the answer: ${e.message}")
                    reload(form.sessionId)
                }
        }
    }

    fun cancelChoices(toolCall: ToolCall) {
        backendScope.launch(worker) {
            val form = transcript.pendingForms.values.firstOrNull { OpenCodeTranscript.formToolId(it.id) == toolCall.id } ?: return@launch
            transcript.removeForm(form.id)
            emitNow()
            client.api("DELETE", "/session/${form.sessionId}/form/${form.id}")
        }
    }

    // ------------------------------------------------------------------ stuck turns

    /**
     * Watches the open chat's turn while it waits for the model: some providers (e.g. a busy NVIDIA NIM model) never
     * answer and OpenCode waits forever. After [STALL_NOTICE_MS] of silence the notice says so; after [STALL_MS] the
     * turn is stopped with an error card. Running commands and requests waiting for the user do not count.
     */
    /** No-delta budget for the current compaction:30s — the same first-token patience as a reply (the summary
     *  prompt is as big as the chat, so a slow provider can legitimately take that long before its first delta)
     *  — then60/120/240s on retries; the90s wall-clock cap still bounds every attempt. */
    private fun compactionWindowMs(): Long {
        val attempt = transcript.compactionAttempts.coerceIn(1, 4)
        return COMPACTION_TIMEOUT_BASE_MS * (1L shl (attempt - 1))
    }

    private fun startWatchdog() {
        if (watchdogJob?.isActive == true) return
        watchdogJob = backendScope.launch(worker) {
            var noticeShown = false
            diag("watchdog armed (offline limit ${OFFLINE_STALL_MS / 60_000}m, online ${STALL_MS / 1000}s)")
            while (isActive && transcript.isTurnActive) {
                delay(2_000)
                val id = attachedId ?: break
                if (!transcript.isTurnActive) break
                val quiet = System.currentTimeMillis() - lastActivityAt
                // A compaction whose end event never comes would hold the chat on "Compacting…"
                // forever: isWaitingOnModel is false while compacting, so the limits below never
                // see it. The window is WALL-CLOCK since compaction start (NOT silence): a slow
                // summary keeps streaming events, which reset any quiet-based timer — that is
                // exactly how a4-minute trickle escaped the previous build. First attempt is
                // released after ~30s with no deltas (then 60/120/240s — a reply gets the same
                // first-token patience), and the recovery below runs in the same
                // tick — error card, hung model rested, another model asked again.
                var compactionReleased = false
                val compactionAge = if (transcript.compacting) System.currentTimeMillis() - transcript.compactingSince else 0L
                // progress-aware: a summary that is actively streaming deltas is ALIVE — each delta
                // restarts the short window (dead, no deltas yet: the window runs from the start);
                // the wall-clock age is the hard cap so a slow trickle still cannot hold the chat
                // forever. A model on this phone gets the patient windows: local CPU work always
                // finishes, so only a DEAD local server releases early (then the offline restart
                // branch below takes over in the same tick); the hard cap stays OFFLINE_STALL_MS.
                val sinceCompactionProgress = if (transcript.compacting)
                    System.currentTimeMillis() - maxOf(transcript.compactingSince, lastCompactionDeltaAt) else 0L
                val offlineCompact = com.aishub.data.offline.OfflineAi.isOfflineModel(_selectedModelId.value)
                val compactStuck = if (offlineCompact)
                    (!com.aishub.data.offline.OfflineAi.serverAlive() && quiet >= STALL_NOTICE_MS) || compactionAge >= OFFLINE_STALL_MS
                else
                    sinceCompactionProgress >= compactionWindowMs() || compactionAge >= STALL_MS
                if (transcript.compacting && compactStuck) {
                    diag("watchdog: compaction attempt ${transcript.compactionAttempts} age ${compactionAge}ms sinceProgress ${sinceCompactionProgress}ms offline=$offlineCompact — releasing and recovering now")
                    transcript.releaseStuckCompaction()
                    compactionReleased = true
                    emitNow()
                }
                if (!transcript.isWaitingOnModel) {
                    if (noticeShown) { transcript.setNotice(null); noticeShown = false; emitNow() }
                    continue
                }
                // a model on this phone reads the whole prompt (system prompt, tools, the chat so far) on the CPU before
                // its first word: minutes for a long chat, so it gets far longer, unless its server died meanwhile
                val offline = com.aishub.data.offline.OfflineAi.isOfflineModel(_selectedModelId.value)
                // a provider that answered "rate limited, try again in Ns" gets its own retry first: the limit
                // waits with it (capped at MAX_RETRY_WAIT_MS per turn) and its busy message stays on screen
                val nowMs = System.currentTimeMillis()
                val sinceTurnMs = (System.nanoTime() - turnStartedAt) / 1_000_000
                val retryHoldMs = (retryResumeAt - nowMs).coerceAtLeast(0L)
                    .takeIf { sinceTurnMs < MAX_RETRY_WAIT_MS } ?: 0L
                val baseLimit = if (offline) OFFLINE_STALL_MS else STALL_MS
                val limit = baseLimit + retryHoldMs
                // no first token at all = the provider accepted the prompt and then went silent (a
                // dead request never streams anything): a short window instead of the full stall
                // limit — online only (a model on the phone legitimately reads for minutes first),
                // and not for AI Horde, whose volunteer queue can hold a request silent for a minute
                // before the first token (the quiet limit still bounds the wait)
                val hordeQueued = _selectedModelId.value.contains("koboldcpp/")
                val noTokenLimit = if (!offline && !hordeQueued) NO_FIRST_TOKEN_MS + retryHoldMs else Long.MAX_VALUE
                val model = _selectedModelId.value.substringAfter('/').ifBlank { L.agent.openCodeChatBackend.theModel }
                when {
                    // retry events refresh lastActivityAt, so a fast retry loop against a DEAD local
                    // server starves the quiet-based restart (the "retrying almost 10 times" log): the
                    // first retry of this turn against a dead server restarts it instead. Before
                    // execution.started the counters are from the previous turn — quiet keeps those out.
                    offline && (quiet >= STALL_NOTICE_MS || (diagExecSeen && transcript.retries > 0)) &&
                        !com.aishub.data.offline.OfflineAi.serverAlive() -> {
                        diag("watchdog: offline server DEAD at ${quiet}ms quiet — restart+resend (autoSwitch=$autoSwitches)")
                        // Android closed the model to free memory: start it again and ask the same question once
                        // more (counted like an automatic model switch, a few max) instead of leaving the chat dead
                        transcript.setNotice(null)
                        emitNow()
                        interrupt(id)
                        if (autoSwitches < MAX_AUTO_SWITCHES) {
                            autoSwitches++
                            _toasts.tryEmit(L.agent.openCodeChatBackend.restartingTheOfflineModel)
                            resendLast(id, null)
                        } else {
                            transcript.addError(L.agent.openCodeChatBackend.theOfflineModelIsNotRunning, L.agent.openCodeChatBackend.theOfflineModelStopped)
                            emitNow()
                        }
                        break
                    }
                    compactionReleased || (firstOutputAt == 0L && quiet >= noTokenLimit) || quiet >= limit -> {
                        // a compression release AFTER the model already answered this prompt: the reply is on
                        // screen — a slow summary must not paint a "no answer" card or rest a model that is
                        // clearly working. The turn continues; if it is truly wedged the quiet limits above
                        // (bounded by STALL_MS) still end it with the honest message below.
                        if (compactionReleased && firstOutputAt != 0L) { emitNow(); continue }
                        val deadForMs = when {
                            compactionReleased -> compactionAge
                            firstOutputAt == 0L && !hordeQueued -> NO_FIRST_TOKEN_MS
                            else -> STALL_MS
                        }
                        diag("watchdog LIMIT at ${quiet}ms (offline=$offline, compactionReleased=$compactionReleased, noFirstToken=${firstOutputAt == 0L})")
                        transcript.addError(
                            L.agent.openCodeChatBackend.noAnswerFromTheModel,
                            (if (offline) L.agent.openCodeChatBackend.offlineModelDidNotAnswerForMinutes(model, baseLimit / 60_000)
                            else L.agent.openCodeChatBackend.modelDidNotAnswerForSeconds(model, deadForMs / 1000)) + "\n\n" + diagTail()
                        )
                        transcript.setNotice(null)
                        emitNow()
                        interrupt(id)
                        // A model that never answered must not leave the chat dead: the usual failure flow takes
                        // over — rest this model, pick one that works, ask again (counted per prompt, a few max)
                        if (!offline) onTurnFailed(id, buildJsonObject {
                            put("type", "provider.no-answer")
                            put("message", L.agent.openCodeChatBackend.noAnswerFromTheModel)
                        })
                        break
                    }
                    quiet >= STALL_NOTICE_MS -> {
                        // the provider's own retry is pending: its "busy, retry in Ns" message stays on screen
                        if (retryHoldMs > 0L) continue
                        transcript.setNotice(
                            if (offline) L.agent.openCodeChatBackend.theOfflineModelIsReading(quiet / 1000)
                            else L.agent.openCodeChatBackend.waitingForTheModelToAnswer(quiet / 1000)
                        )
                        noticeShown = true
                        if (offline && !diagCardShown) {
                            // debug build: the first stall notice pins a diag snapshot into the chat (screenshot it)
                            diagCardShown = true
                            diag("stall snapshot: quiet=${quiet}ms waiting=true serverAlive=${com.aishub.data.offline.OfflineAi.serverAlive()}")
                            transcript.addError("Offline diag (debug build)", diagTail())
                        }
                        emitNow()
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ a model that fails: switch and ask again

    private enum class Failure { TOOLS, BROKEN, LIMIT, ACCOUNT, OTHER }

    /** Models that hit a limit or kept failing, with when they may be picked again (System.currentTimeMillis). */
    private val resting = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Failures counted per model this session: [FAILS_TO_HIDE] and the model is hidden as broken (restorable in Settings). */
    private val failCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** Automatic switches made for the newest prompt of the open chat; a prompt the user sends sets it back to 0. */
    @Volatile private var autoSwitches = 0
    @Volatile private var autoResending = false

    private fun errorText(err: JsonObject): String =
        (err.str("message").orEmpty() + " " + err.o("response").str("body").orEmpty()).lowercase().replace("`", "")

    private fun classify(err: JsonObject): Failure? {
        val type = err.str("type").orEmpty().lowercase()
        val text = errorText(err)
        fun has(vararg s: String) = s.any { text.contains(it) }
        return when {
            transcript.isToolsRefused(err) -> Failure.TOOLS
            type == "provider.no-route" || has(
                "not supported with this model", "is not supported for this model", "unsupported parameter", "prompt too long",
                "too long for", "context length", "context_length", "maximum context", "context window", "reduce the length",
                "too many tokens", "model_not_found", "does not exist", "no endpoints found", "model not found", "unknown model",
                "invalid model", "not a valid model", "decommissioned", "no longer supported", "paid_model_auth_required",
                "sign in to use this model", "not a chat model", "requires a non-empty"
            ) -> Failure.BROKEN
            type.contains("limit") || type.contains("quota") || has(
                "allowance", "quota", "rate limit", "rate_limit", "too many requests", "limit reached", "limit has been reached",
                "limit exceeded", "exceeded your", "insufficient", "credits", "billing", "try again later", "retry in", "overloaded"
            ) -> Failure.LIMIT
            type.contains("auth") || err.long("status") == 401L || err.long("status") == 403L -> Failure.ACCOUNT
            type.startsWith("provider") -> Failure.OTHER
            // a connection dropped or a stream died mid-answer: the model may be fine, so another one is asked
            has("fetch failed", "econnreset", "socket hang up", "connection reset", "stream closed", "terminated",
                "timed out", "timeout") -> Failure.OTHER
            else -> null
        }
    }

    /** How long a model that hit a limit rests: what the provider said ("retry in 3600 seconds"), else a guess. */
    private fun restMillis(err: JsonObject, kind: Failure): Long {
        val said = Regex("(?:retry|try again)\\D{0,20}?(\\d{1,6})\\s*(s|sec|second|m|min|minute|h|hour)").find(errorText(err))
        if (said != null) {
            val n = said.groupValues[1].toLong()
            val unit = said.groupValues[2]
            return n * when { unit.startsWith("h") -> 3_600_000L; unit.startsWith("m") -> 60_000L; else -> 1_000L }
        }
        val type = err.str("type").orEmpty()
        return when {
            kind == Failure.ACCOUNT -> 6 * 3_600_000L
            type.contains("rate-limit") -> 2 * 60_000L
            kind == Failure.LIMIT -> 60 * 60_000L
            else -> 5 * 60_000L
        }
    }

    /** How well a model is known to work in an OpenCode chat (lower first): checked by the CI probe's agent run. */
    private fun rank(modelId: String): Int {
        val id = modelId.substringAfter('/').lowercase()
        val i = FreeNoKeyProviders.BEST.indexOfFirst { it.lowercase() == id }
        return if (i >= 0) i else FreeNoKeyProviders.BEST.size
    }

    /** The model to try instead of [failed]: free for a free one, not resting, not broken, best known first. */
    /** Uncensored by name: the keyless abliterated gateways and the offline abliterated models. */
    private fun looksUncensored(id: String): Boolean {
        val s = id.lowercase()
        return "uncensored" in s || "abliterated" in s
    }

    private fun pickFallback(failed: String, otherProvider: Boolean): AiModel? {
        val now = System.currentTimeMillis()
        val failedFree = _allModels.value.firstOrNull { it.id == failed }?.isFree ?: true
        // An uncensored chat must not fall back to a model with guardrails: prefer another uncensored model
        // (a sibling on the same gateway counts — its limit may be per-model), and switch nowhere else
        val keepUncensored = looksUncensored(failed)
        val next = _availableModels.value
            .filter { m ->
                m.id != failed && (resting[m.id] ?: 0L) < now && m.id !in prefs.brokenModels.value &&
                    !com.aishub.data.offline.OfflineAi.isOfflineModel(m.id) &&
                    (!otherProvider || providerOf(m.id) != providerOf(failed) ||
                        (keepUncensored && looksUncensored(m.id))) &&
                    (!failedFree || m.isFree) &&
                    // an uncensored chat only ever falls back to another uncensored model — never to one with guardrails
                    (!keepUncensored || looksUncensored(m.id))
            }
            .sortedWith(compareBy(
                // uncensored first when the failed model was uncensored
                { if (keepUncensored && !looksUncensored(it.id)) 1 else 0 },
                // a provider the user connected a key to comes first: that key is what they connected it for
                { if (it.id.substringBefore('/') in connectedIds.value) 0 else 1 },
                { rank(it.id) },
                { if (providerOf(it.id) == providerOf(failed)) 1 else 0 }
            ))
            .firstOrNull()
        return next
    }

    /**
     * The open chat's turn failed. When the model is the reason (a limit, something it does not support, a prompt that
     * does not fit, a model that is gone), Ai'sHub switches to a free model that works and asks again by itself, a few
     * times at most per prompt, instead of leaving the user with an error.
     */
    private fun onTurnFailed(sid: String, err: JsonObject) {
        val failed = _selectedModelId.value
        // A model on this phone never falls back to another provider — but the usual reason its chat just
        // failed is the local server dying between ensureRunning and the answer: start it again and ask the
        // same question once more (counted like any automatic recovery, a few max). With the server still
        // alive the error is real (prompt too long, a broken model file) and a restart would not help.
        if (com.aishub.data.offline.OfflineAi.isOfflineModel(failed)) {
            if (!com.aishub.data.offline.OfflineAi.serverAlive() && autoSwitches < MAX_AUTO_SWITCHES) {
                autoSwitches++
                _toasts.tryEmit(L.agent.openCodeChatBackend.restartingTheOfflineModel)
                resendLast(sid, failed)
            }
            return
        }
        if (!failed.contains('/')) return
        // the picker shows what the last chat did with this model, classified or not
        lastOutcome[failed] = Outcome(
            System.currentTimeMillis(), false,
            (err.str("message") ?: "").lineSequence().firstOrNull().orEmpty().trim().take(60)
        )
        _liveVersion.update { it + 1 }
        val kind = classify(err) ?: return
        // the auto-switch controller (Settings → OpenCode → Auto switch): off or0 = never switch models —
        // the failure is already recorded and the model rests; only the "ask again on another model" stops
        if (autoSwitches >= (if (prefs.autoSwitchEnabled()) prefs.autoSwitchMax() else 0)) return
        autoSwitches++
        val failedName = _allModels.value.firstOrNull { it.id == failed }?.displayName ?: failed.substringAfterLast('/')
        val reason = (err.str("message") ?: "").lineSequence().firstOrNull().orEmpty().take(90)
        if (kind == Failure.TOOLS) {
            // the model can only chat: it is chat-only now (onToolsRefused), so the same prompt goes again without tools
            _toasts.tryEmit(L.agent.openCodeChatBackend.autoToolsResent(failedName))
            resendLast(sid, null)
            return
        }
        // "remove the models that do not work": three failures in a session and the model is hidden as broken —
        // the picker drops it right away; Settings → OpenCode shows "failed models hidden" with a way to show them again.
        // A rate limit is the provider saying "later", not a model that does not work: it rests (the picker shows it
        // resting) and never collects a strike toward being hidden — free gateways limit every few messages
        val counted = kind != Failure.LIMIT
        val strikes = (failCounts[failed] ?: 0) + if (counted) 1 else 0
        if (counted) failCounts[failed] = strikes
        val hide = kind == Failure.BROKEN || (counted && strikes >= FAILS_TO_HIDE)
        val until = System.currentTimeMillis() + restMillis(err, kind)
        when {
            hide -> prefs.addBrokenModel(failed)
            // OpenCode Zen's free limit (and a rejected account) counts every model of the provider together
            err.str("type") == "provider.free-limit" || kind == Failure.ACCOUNT ->
                _allModels.value.filter { providerOf(it.id) == providerOf(failed) }.forEach { resting[it.id] = until }
            else -> resting[failed] = until
        }
        val next = pickFallback(failed, otherProvider = kind == Failure.LIMIT || kind == Failure.ACCOUNT)
            ?: pickFallback(failed, otherProvider = false)
        if (next == null) {
            _toasts.tryEmit(L.agent.openCodeChatBackend.autoNoOther(failedName, reason))
            if (hide) publishModels()
            return
        }
        _toasts.tryEmit(L.agent.openCodeChatBackend.autoSwitched(failedName, reason, next.displayName))
        resendLast(sid, next.id)
    }

    /** Takes the open chat back to right before its last prompt and sends it again, with [modelId] when given. */
    private fun resendLast(sid: String, modelId: String?) {
        backendScope.launch(worker) {
            // the failed turn settles first (OpenCode stops, the stored chat is read again)
            var waited = 0
            while (transcript.isTurnActive && waited < 15_000) { delay(250); waited += 250 }
            delay(600)
            if (attachedId != sid || transcript.isTurnActive) return@launch
            reload(sid)
            val prompt = transcript.lastPrompt()
            if (prompt == null || prompt.local || prompt.text.isBlank()) return@launch
            if (modelId != null) {
                _selectedModelId.value = modelId
                _variant.value = rememberedVariant(modelId)
                if (rememberChoices) prefs.setModel(modelId)
                store.currentConversation.value?.takeIf { it.id == sid }?.let { store.currentConversation.value = it.copy(modelId = modelId) }
                modelRefJson(modelId, _variant.value)?.let { ref ->
                    client.post("/session/$sid/model", buildJsonObject { put("model", ref) })
                }
                publishModels()
            }
            if (!revertTo(sid, prompt.id, restoreFiles = false)) return@launch
            reload(sid)
            autoResending = true
            withContextMain { sendMessage(prompt.text) }
        }
    }

    /** Lets every model be picked again (Settings: the ones that failed before may work now). */
    fun forgetFailedModels() {
        prefs.clearBrokenModels()
        resting.clear()
        _liveVersion.update { it + 1 }
        refreshModels()
    }

    // ------------------------------------------------------------------ retry & edit (OpenCode's revert)

    /** Asks again: the chat goes back to right before the prompt of reply [assistantMessageId] and sends it again. */
    fun regenerate(assistantMessageId: String) {
        backendScope.launch(worker) {
            val sid = attachedId ?: return@launch
            if (transcript.isTurnActive) { _toasts.tryEmit("Stop the reply first"); return@launch }
            val prompt = transcript.promptBefore(assistantMessageId)
            if (prompt == null || prompt.local) { _toasts.tryEmit("Nothing to retry here"); return@launch }
            if (!revertTo(sid, prompt.id, restoreFiles = false)) return@launch
            reload(sid)
            withContextMain { sendMessage(prompt.text) }
        }
    }

    /** Edits a sent prompt: the chat goes back to right before it (optionally restoring the files changed since) and its text returns to the input. */
    fun editMessage(userMessageId: String, restoreFiles: Boolean, onRestored: (String) -> Unit) {
        backendScope.launch(worker) {
            val sid = attachedId ?: return@launch
            if (transcript.isTurnActive) { _toasts.tryEmit("Stop the reply first"); return@launch }
            val prompt = transcript.userMessage(userMessageId)
            if (prompt == null || prompt.local) { _toasts.tryEmit("This message can't be edited yet"); return@launch }
            if (!revertTo(sid, prompt.id, restoreFiles)) return@launch
            reload(sid)
            withContextMain { onRestored(prompt.text) }
        }
    }

    private suspend fun revertTo(sid: String, messageId: String, restoreFiles: Boolean): Boolean {
        val staged = client.post("/session/$sid/revert/stage", buildJsonObject {
            put("messageID", messageId)
            put("files", restoreFiles)
        })
        val committed = if (staged.isSuccess) client.post("/session/$sid/revert/commit") else staged
        committed.onFailure {
            client.api("DELETE", "/session/$sid/revert")
            _toasts.tryEmit("Could not go back in the chat: ${it.message}")
        }
        return committed.isSuccess
    }

    private suspend fun withContextMain(block: () -> Unit) = kotlinx.coroutines.withContext(Dispatchers.Main) { block() }

    // ------------------------------------------------------------------ events

    private fun handleEvent(e: JsonObject) {
        val type = e.str("type") ?: run {
            Log.i("OfflineDiag", "ev <no type field> dropped: $e")
            return
        }
        diagEvent(type)
        val d = e.o("data") ?: JsonObject(emptyMap())
        val sid = d.str("sessionID") ?: d.o("form").str("sessionID")
        when (type) {
            "server.connected" -> return
            "skill.updated", "command.updated" -> refreshSlashCommands()
            "session.created", "session.deleted", "session.forked", "session.archived", "session.unarchived", "session.moved" -> scheduleRefresh()
            "session.execution.started" -> sid?.let {
                retriesBySession.remove(it)
                if (running.add(it)) publishConversations()
            }
            "session.retry.scheduled" -> if (sid != null && sid != attachedId) {
                val n = d.long("attempt")?.let { (it - 1).toInt() } ?: ((retriesBySession[sid] ?: 0) + 1)
                retriesBySession[sid] = n
                if (n > OpenCodeTranscript.MAX_RETRIES) backendScope.launch { interrupt(sid) }
            }
            "session.execution.succeeded", "session.execution.failed", "session.execution.interrupted", "session.idle" ->
                sid?.let { if (running.remove(it)) publishConversations() }
            "session.renamed" -> {
                val title = d.str("title")?.let { com.aishub.data.remote.PromptExpansion.cleanTitle(it) }?.takeIf { it.isNotBlank() }
                if (sid != null && title != null) applyTitle(sid, title)
            }
        }
        if (sid == null || sid != attachedId) {
            // completion events for another session, or events with no session: dropped as before, but made visible
            if (type.contains("execution") || type == "session.idle" || type.contains("error")) {
                diag("ev $type dropped (sid=$sid attached=$attachedId)")
            }
            return
        }
        lastActivityAt = System.currentTimeMillis()
        // first sign of life from the model itself: a dead request never produces any of these,
        // so a turn with zero output gets a short window instead of the full stall limit
        if (firstOutputAt == 0L && type in MODEL_OUTPUT_EVENTS) firstOutputAt = System.currentTimeMillis()
        if (type == "session.compaction.delta") lastCompactionDeltaAt = System.currentTimeMillis()
        if (type == "session.execution.started") {
            turnStartedAt = System.nanoTime()
            diagExecSeen = true
            firstOutputAt = 0L
            diag("exec started sid=$sid — watchdog armed")
            startWatchdog()
        }
        // a compaction can start before execution.started: keep the watchdog on the turn either way
        if (type == "session.compaction.started") startWatchdog()
        val changed = transcript.apply(type, d)
        if (type == "session.retry.scheduled") {
            // a rate-limited provider names its own delay ("Please try again in 106s"): hold the watchdog's
            // "no answer" error until that retry can run — a wait the provider asked for is not a dead model
            val why = transcript.lastRetryError
            val secs = Regex("""in (\d+)\s*s""").find(why)?.groupValues?.get(1)?.toLongOrNull()
                ?: Regex("""(\d+)\s*seconds?""").find(why)?.groupValues?.get(1)?.toLongOrNull()
                ?: 45L
            retryResumeAt = System.currentTimeMillis() + (secs + 15) * 1000
            diag("retry scheduled in ${secs}s (attempt ${transcript.retries}) — watchdog holds to $retryResumeAt")
        }
        if (type == "session.retry.scheduled" && transcript.retries > OpenCodeTranscript.MAX_RETRIES) {
            // OpenCode would keep retrying a provider that keeps failing: stop after a few tries and say why
            val why = transcript.lastRetryError
            transcript.addError(
                "Gave up after ${OpenCodeTranscript.MAX_RETRIES} retries",
                "The provider kept failing" + (if (why.isNotBlank()) ": $why" else ".") + " Try again later or pick another model."
            )
            transcript.setNotice(null)
            emitNow()
            backendScope.launch { interrupt(sid) }
            onTurnFailed(sid, buildJsonObject {
                put("type", "provider.rate-limit")
                put("message", why.ifBlank { "the provider kept failing" })
            })
            return
        }
        when (type) {
            "session.execution.succeeded", "session.execution.failed", "session.execution.interrupted" -> {
                diag("turn end: $type")
                emitNow()
                if (type == "session.execution.succeeded") {
                    _selectedModelId.value.takeIf { it.contains('/') }?.let {
                        lastOutcome[it] = Outcome(System.currentTimeMillis(), true)
                        failCounts.remove(it) // it works again: the strikes it collected are forgotten
                        _liveVersion.update { v -> v + 1 }
                    }
                    titleIfMissing(sid)
                }
                onTurnFinished()
                // the stored chat is the reference (ids, final texts, usage): reload it once the turn is over
                val id = sid
                backendScope.launch(worker) {
                    delay(400)
                    if (attachedId == id && !transcript.isTurnActive) reload(id, latestOnly = true)
                    scheduleRefresh()
                }
                return
            }
            "session.model.selected" -> OpenCodeTranscript.modelRef(d.o("model"))?.let {
                _selectedModelId.value = it
                _variant.value = d.o("model").str("variant")
            }
            "session.agent.selected" -> d.str("agent")?.takeIf { it !in APP_AGENTS }?.let { _agent.value = it }
        }
        if (changed) emitSoon()
    }

    private fun scheduleRefresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = backendScope.launch {
            delay(700)
            refreshSessions()
        }
    }

    // streaming deltas arrive many times a second: the UI is updated at most every 80 ms
    private fun emitSoon() {
        if (emitJob?.isActive == true) return
        emitJob = backendScope.launch(worker) {
            delay(80)
            emitNow()
        }
    }

    private fun emitNow() {
        val id = attachedId ?: return
        _messages.value = transcript.toChatMessages(id)
        _pendingPermissions.value = transcript.pendingPermissions.values.toList()
        _isStreaming.value = transcript.isTurnActive
        _notice.value = when {
            transcript.compacting -> L.agent.openCodeChatBackend.compactingTheConversation
            else -> transcript.retryNotice
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun sessionRules(mode: String, agent: String): JsonArray? {
        val base = rules(mode, agent)
        if (extraRules.isEmpty()) return base
        return JsonArray(base.orEmpty() + extraRules)
    }

    private fun defaultWorkspaceUri(): String {
        val path = com.aishub.data.daemon.IdeDaemonManager.activeProject.value?.path.orEmpty()
        return if (path.isBlank()) "" else if (path.startsWith("file://")) path else "file://$path"
    }

    private fun workspacePath(conv: Conversation): String? = conv.workspaceUri.removePrefix("file://").takeIf { it.startsWith("/") }

    /** OpenCode's model reference: {id, providerID, variant}; no variant = the model's default thinking. */
    private fun modelRefJson(modelId: String, variant: String? = null): JsonObject? {
        val provider = modelId.substringBefore('/', "")
        val model = modelId.substringAfter('/', "")
        if (provider.isBlank() || model.isBlank()) return null
        return buildJsonObject {
            put("id", model)
            put("providerID", provider)
            if (!variant.isNullOrBlank()) put("variant", variant)
        }
    }

    companion object {
        private const val TAG = "OpenCodeBackend"
        /** Silence while waiting for the model before the notice shows, and before the turn is stopped. */
        private const val STALL_NOTICE_MS = 20_000L
        private const val STALL_MS = 90_000L
        /** No first token at all after this long: the provider is holding a dead request (online only). */
        private const val NO_FIRST_TOKEN_MS = 30_000L
        /** Events that prove the model itself is producing something for this turn. */
        private val MODEL_OUTPUT_EVENTS = setOf(
            "session.reasoning.started", "session.reasoning.delta",
            "session.text.started", "session.text.delta",
            "session.step.started", "session.step.streamed", "session.step.ended",
        )
        /** A stuck compaction's first window: fails fast (~10s), doubling per attempt up to80s. */
        private const val COMPACTION_TIMEOUT_BASE_MS = 30_000L
        /** A provider-scheduled retry (rate limits name their own delay) may extend a turn, at most this long. */
        private const val MAX_RETRY_WAIT_MS = 360_000L
        /** The bridge's hidden agent for a small model on this phone (agy_ide_bridge/pkg/opencode OfflineAgent). */
        const val OFFLINE_AGENT = "offline"
        /** The bridge's hidden agent for a model that can not take tools (agy_ide_bridge/pkg/opencode ChatAgent). */
        const val CHAT_AGENT = "chat"
        /** Agents the app picks itself per message; never shown as the user's choice. */
        val APP_AGENTS = setOf(OFFLINE_AGENT, CHAT_AGENT)

        /**
         * Models that are not for chatting: safety classifiers (Llama Prompt Guard / Llama Guard, ShieldGemma,
         * NemoGuard…), embeddings, rerankers, speech and image models. Providers list them with their chat models, but
         * they can not hold a conversation, so the picker leaves them out.
         */
        private val NOT_CHAT = Regex(
            "(prompt[-_ ]?guard|llama[-_ ]?guard|shieldgemma|nemoguard|safety[-_ ]?guard|content[-_ ]?safety|guardrail|" +
                "embed|rerank|whisper|(^|[-_/ ])tts([-_ ]|$)|text-to-speech|transcri|moderation|orpheus|playai|lyria|" +
                "imagen|dall-e|gpt-image|stable-diffusion|(^|[-_/ ])flux([-_. ]|$)|(^|[-_/ ])veo-|(^|[-_/ ])sora)",
            RegexOption.IGNORE_CASE
        )

        /** Automatic model switches or offline restarts for one prompt before the error is left to the user. */
        private const val MAX_AUTO_SWITCHES = 4
        /** Failures of one model in a session before it is hidden as broken (Settings → OpenCode shows it again). */
        private const val FAILS_TO_HIDE = 3
        /** Smallest context OpenCode's prompt and tools fit in (with room to answer). */
        private const val MIN_CONTEXT = 12_000L

        fun isNotChatModel(id: String, name: String?): Boolean = NOT_CHAT.containsMatchIn(id) || (name != null && NOT_CHAT.containsMatchIn(name))
        /** The same for a model on this phone (Offline AI), which first reads the whole prompt on the CPU. */
        private const val OFFLINE_STALL_MS = 15 * 60_000L
        private val random = SecureRandom()
        private const val BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
        private var lastMs = 0L
        private var counter = 0L

        /**
         * An id in OpenCode's own format ("ses_" / "msg_" + 12 hex digits of time + 14 random characters), so ids made
         * by the app sort like OpenCode's: sessions newest first (descending), messages oldest first.
         */
        @Synchronized
        fun newId(prefix: String, descending: Boolean): String {
            val now = System.currentTimeMillis()
            if (now != lastMs) { lastMs = now; counter = 0 }
            counter++
            var value = now * 0x1000 + counter
            if (descending) value = value.inv()
            val hex = StringBuilder()
            for (i in 5 downTo 0) hex.append(String.format("%02x", (value shr (i * 8)) and 0xff))
            val rnd = StringBuilder()
            repeat(14) { rnd.append(BASE62[random.nextInt(BASE62.length)]) }
            return "${prefix}_$hex$rnd"
        }

        /**
         * Session permission rules for an approval mode. Session rules are checked after the agent's, so they win;
         * the plan agent keeps its "no edits" rule.
         */
        fun rules(mode: String, agent: String): JsonArray? {
            fun rule(action: String, effect: String, resource: String = "*") = buildJsonObject {
                put("action", action); put("resource", resource); put("effect", effect)
            }
            // short no-tools agents: session rules are checked after the agent's and win, so ask/auto
            // would re-open shell on chat/offline and the model runs tools again (junk replies)
            if (agent == CHAT_AGENT || agent == OFFLINE_AGENT) {
                return JsonArray(listOf(rule("*", "deny")))
            }
            val plan = agent == "plan"
            return when (mode) {
                OpenCodePreferences.MODE_AUTO -> JsonArray(listOfNotNull(rule("*", "allow"), if (plan) rule("edit", "deny") else null))
                OpenCodePreferences.MODE_ASK -> JsonArray(listOfNotNull(
                    rule("shell", "ask"),
                    if (plan) null else rule("edit", "ask"),
                    rule("webfetch", "ask"),
                    rule("websearch", "ask"),
                    rule("external_directory", "ask"),
                    // files the app copied for the chat (OpenCode's `*` also matches across folders; last match wins)
                    rule("external_directory", "allow", "*/.aishub/uploads/*"),
                    // Agent memory: memory files and past chats it reads when the app tells it about them
                    rule("external_directory", "allow", "*/.aishub/memory/*")
                ))
                else -> null
            }
        }
    }
}
