package com.aishub.data.x11

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.aishub.data.local.LocalEnvironmentManager
import com.aishub.data.local.StorageSpace
import com.aishub.data.local.chroot.ChrootInstall
import com.aishub.data.local.chroot.ChrootSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Everything the Linux desktop has besides starting it (Settings → X11 Desktop and its pages): graphics acceleration
 * (Mesa's Zink on the Turnip Vulkan driver on Adreno GPUs, else the llvmpipe software renderer), the Linux App Store,
 * Debian / Kali / Ubuntu without root (proot-distro), desktop snapshots, storage use, the touch-friendly desktop profile
 * and the clipboard. The work is done by the toolkit script assets/x11/aishub-linux.sh, run in AiShub's own Linux
 * environment, or in the Ubuntu chroot (as root for apt, as the chroot's user for their files).
 */
object DesktopExtras {
    private const val TAG = "DesktopExtras"
    private const val PREFS = "x11_desktop"
    private const val ASSET = "x11/aishub-linux.sh"
    const val SCRIPT = "aishub-linux.sh"
    private val CHROOT_DIR = ChrootSetup.shareDir("aishub-desktop")

    enum class GpuMode { AUTO, SOFTWARE }

    /** What runs right now, so each page shows its own progress and log. */
    enum class Work { GPU, STORE, DISTRO, SNAPSHOT, STORAGE, PROFILE, ANDROID }

    data class Gpu(
        val known: Boolean = false,
        val adreno: Boolean = false,
        val model: String = "",
        val mesa: Boolean = false,
        val turnip: Boolean = false,
        val vulkan: Boolean = false,
        val tools: Boolean = false
    ) {
        /** The drivers this phone needs are installed. */
        val ready: Boolean get() = mesa && (!adreno || turnip)
    }

    data class StoreApp(val pkg: String, val name: String, val icon: String, val summary: String, val installed: Boolean)
    data class Snapshot(val file: String, val bytes: Long, val time: Long) {
        /** The name the user gave it (the file is <date>-<time>--<label>.tar.gz). */
        val label: String get() = file.removeSuffix(".tar.gz").substringAfter("--").replace('_', ' ')
    }

    data class Distro(val id: String, val label: String, val image: String, val icon: String)

    val DISTROS = listOf(
        Distro("debian", "Debian", "debian:stable", "distributor-logo-debian"),
        Distro("kali", "Kali Linux", "kalilinux/kali-rolling", "distributor-logo-kali-linux"),
        Distro("ubuntu", "Ubuntu", "ubuntu:24.04", "distributor-logo-ubuntu")
    )

    data class State(
        val gpu: Gpu = Gpu(),
        val gpuMode: GpuMode = GpuMode.AUTO,
        val gpuTest: List<String> = emptyList(),
        val clipboard: Boolean = true,
        val touchProfile: Boolean = false,
        val touchHelper: Boolean = false,
        val distrosKnown: Boolean = false,
        val distrosSupported: Boolean = true,
        val distros: Set<String> = emptySet(),
        /** Where the App Store installs: "host" (the desktop's own Linux) or a distribution id. */
        val storeTarget: String = "host",
        val query: String = "",
        val searching: Boolean = false,
        val results: List<StoreApp> = emptyList(),
        val installedApps: List<StoreApp> = emptyList(),
        val installedLoading: Boolean = false,
        val featuredInstalled: Set<String> = emptySet(),
        /** Installed size of store packages (bytes) from pkg-size: the "≈" on a store row. */
        val packageSizes: Map<String, Long> = emptyMap(),
        /** Ids of the web apps on the desktop. */
        val webApps: Set<String> = emptySet(),
        val snapshots: List<Snapshot> = emptyList(),
        val storage: Map<String, Long> = emptyMap(),
        val storageLoading: Boolean = false,
        val work: Work? = null,
        val progress: String? = null,
        val log: List<String> = emptyList(),
        val logWork: Work? = null,
        val message: String? = null,
        val isError: Boolean = false
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private lateinit var appContext: Context
    private var job: Job? = null
    private val prefs get() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        _state.update {
            it.copy(
                gpuMode = runCatching { GpuMode.valueOf(prefs.getString("gpu_mode", null) ?: "AUTO") }.getOrDefault(GpuMode.AUTO),
                clipboard = prefs.getBoolean("clipboard", true),
                touchProfile = prefs.getBoolean("touch_profile", false)
            )
        }
    }

    private val chroot: ChrootInstall? get() = ChrootSetup.install()
    val inChroot: Boolean get() = chroot != null

    fun clearMessage() = _state.update { it.copy(message = null, isError = false) }
    private fun report(message: String, isError: Boolean = false) = _state.update { it.copy(message = message, isError = isError) }
    private fun appendLog(line: String) = _state.update { it.copy(log = (it.log + line).takeLast(400)) }

    // ---------------- the toolkit script ----------------

    @Volatile private var chrootCopied: String? = null

    private fun assetText(): String = appContext.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }

    /** The toolkit in the runtime (written again when the APK's copy changed); its path there. */
    private suspend fun scriptPath(install: ChrootInstall?): String = withContext(Dispatchers.IO) {
        val text = assetText()
        if (install == null) {
            val file = File(LocalEnvironmentManager.getPrefixDir(appContext), "share/aishub-desktop/$SCRIPT")
            if (!file.isFile || file.readText() != text) {
                file.parentFile?.mkdirs()
                file.writeText(text)
                file.setExecutable(true, false)
            }
            return@withContext file.absolutePath
        }
        val key = install.path + ":" + text.hashCode()
        if (chrootCopied != key) {
            val local = File(appContext.filesDir, "x11/share").apply { mkdirs() }
            File(local, SCRIPT).writeText(text)
            val r = ChrootSetup.copyIn(appContext, install, local, listOf(SCRIPT), CHROOT_DIR) { true }
            if (!r.ok) throw IllegalStateException("Could not copy the desktop toolkit into the Ubuntu chroot: ${r.message()}")
            chrootCopied = key
        }
        "$CHROOT_DIR/$SCRIPT"
    }

    /** The toolkit's path for the session scripts (null when it could not be written). */
    suspend fun sessionScriptPath(install: ChrootInstall?): String? = runCatching { scriptPath(install) }.getOrNull()

    class Run(val ok: Boolean, val lines: List<String>, val exitCode: Int) {
        fun values(): Map<String, String> = lines.mapNotNull { l ->
            val i = l.indexOf('=')
            if (i > 0 && !l.contains('\t')) l.substring(0, i).trim() to l.substring(i + 1).trim() else null
        }.toMap()
        fun error(): String = lines.lastOrNull { it.startsWith("✗") }?.removePrefix("✗")?.trim()
            ?: lines.lastOrNull { it.isNotBlank() } ?: "exit code $exitCode"
    }

    /** The extra variables AiShub's environment needs for proot-distro (it finds its containers through them). */
    private fun termuxEnv(): Map<String, String> = mapOf(
        "DEBIAN_FRONTEND" to "noninteractive",
        "TERMUX__PREFIX" to LocalEnvironmentManager.getPrefixDir(appContext).absolutePath,
        "TERMUX__HOME" to LocalEnvironmentManager.getHomeDir(appContext).absolutePath,
        "TERMUX_APP__PACKAGE_NAME" to appContext.packageName
    )

    /**
     * Runs `aishub-linux.sh <args>`: in AiShub's environment, or in the Ubuntu chroot as root ([root]) or as its user.
     * [env] is added to the script's environment.
     */
    suspend fun run(
        args: List<String>,
        root: Boolean = false,
        timeoutSeconds: Long = 120,
        env: Map<String, String> = emptyMap(),
        onLine: ((String) -> Unit)? = null
    ): Run {
        val install = chroot
        val path = try { scriptPath(install) } catch (e: Exception) { return Run(false, listOf("✗ ${e.message}"), -1) }
        val argText = args.joinToString(" ") { ChrootSetup.quote(it) }
        val envText = env.entries.joinToString("") { "${it.key}=${ChrootSetup.quote(it.value)} " }
        if (install == null) {
            val lines = ArrayList<String>()
            val r = LocalEnvironmentManager.executeCommand(
                "( ${envText}AISHUB_RUNTIME=termux bash ${ChrootSetup.quote(path)} $argText ) < /dev/null 2>&1",
                appContext, timeoutSeconds = timeoutSeconds, customEnv = termuxEnv(),
                onOutputLine = { l -> synchronized(lines) { lines += l }; onLine?.invoke(l) }
            )
            return Run(r.exitCode == 0, synchronized(lines) { lines.toList() }.ifEmpty { r.output.lines() }, r.exitCode)
        }
        val command = "${envText}AISHUB_RUNTIME=chroot AISHUB_USER=${ChrootSetup.quote(install.user)} " +
            "bash ${ChrootSetup.quote(path)} $argText < /dev/null 2>&1"
        val r = if (root) ChrootSetup.asRoot(appContext, install, command, timeoutMs = timeoutSeconds * 1000, onLine = onLine)
        else ChrootSetup.asUser(appContext, install, command, timeoutMs = timeoutSeconds * 1000, onLine = onLine)
        return Run(r.ok, r.out, r.exitCode)
    }

    /** One long job at a time (installs, downloads): progress and log go to the page of [work]. */
    private fun runWork(work: Work, progress: String, block: suspend () -> Unit) {
        if (job?.isActive == true) {
            report("Wait for the running task to finish first.", isError = true)
            return
        }
        job = scope.launch {
            _state.update { it.copy(work = work, logWork = work, log = emptyList(), progress = progress, message = null, isError = false) }
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "$work failed", e)
                appendLog("✗ ${e.message ?: e.javaClass.simpleName}")
                report(e.message ?: "Failed", isError = true)
            } finally {
                _state.update { it.copy(work = null, progress = null) }
            }
        }
    }

    /** A toolkit step with its output in the log; true when it worked (otherwise the message says why). */
    private suspend fun step(args: List<String>, root: Boolean, timeoutSeconds: Long = 3600): Boolean {
        val r = run(args, root = root, timeoutSeconds = timeoutSeconds) { line -> if (line.isNotBlank()) appendLog(line) }
        if (!r.ok) {
            val outOfSpace = _state.value.log.takeLast(40).any(StorageSpace::isOutOfSpaceLine)
            report(if (outOfSpace) StorageSpace.outOfSpaceMessage() else r.error(), isError = true)
        }
        return r.ok
    }

    private fun lastDone(): String? = _state.value.log.lastOrNull { it.startsWith("✓") }?.removePrefix("✓")?.trim()

    // ---------------- graphics ----------------

    fun setGpuMode(mode: GpuMode) {
        prefs.edit().putString("gpu_mode", mode.name).apply()
        _state.update { it.copy(gpuMode = mode) }
    }

    fun refreshGpu() = scope.launch {
        val v = run(listOf("gpu-status"), root = false, timeoutSeconds = 60).values()
        if (v.isEmpty()) return@launch
        _state.update {
            it.copy(gpu = Gpu(
                known = true,
                adreno = v["adreno"] == "yes",
                model = v["model"].orEmpty(),
                mesa = v["mesa"] == "yes",
                turnip = v["turnip"] == "yes",
                vulkan = v["vulkan"] == "yes",
                tools = v["tools"] == "yes"
            ))
        }
    }

    fun installGpu() = runWork(Work.GPU, "Installing the graphics drivers…") {
        if (step(listOf("gpu-install"), root = true)) report(lastDone() ?: "Graphics drivers installed")
        refreshGpu().join()
    }

    /** Asks OpenGL which renderer the desktop gets (the desktop must be running). */
    fun testGpu() = runWork(Work.GPU, "Asking OpenGL for its renderer…") {
        val r = run(listOf("gpu-test"), root = false, timeoutSeconds = 60, env = gpuEnv() + ("DISPLAY" to ":0"))
        _state.update { it.copy(gpuTest = r.lines.filter { l -> l.isNotBlank() }.take(8)) }
        if (!r.ok) report(r.error(), isError = true)
    }

    /**
     * The graphics variables for the desktop session. In AiShub's environment, on an Adreno GPU with Turnip installed:
     * OpenGL through Zink on Vulkan (Turnip); otherwise (and always in the Ubuntu chroot, whose Mesa can't drive the
     * Adreno GPU from inside Android) Mesa's llvmpipe software renderer, which is fast on modern phone CPUs.
     */
    fun gpuEnv(): Map<String, String> {
        val prefix = LocalEnvironmentManager.getPrefixDir(appContext)
        val icd = File(prefix, "share/vulkan/icd.d/freedreno_icd.aarch64.json")
        val turnip = chroot == null && _state.value.gpuMode == GpuMode.AUTO && File("/dev/kgsl-3d0").exists() && icd.isFile
        return if (turnip) linkedMapOf(
            "VK_ICD_FILENAMES" to icd.absolutePath,
            "MESA_LOADER_DRIVER_OVERRIDE" to "zink",
            "GALLIUM_DRIVER" to "zink",
            "MESA_NO_ERROR" to "1",
            "MESA_GL_VERSION_OVERRIDE" to "4.6",
            "MESA_GLES_VERSION_OVERRIDE" to "3.2",
            "TU_DEBUG" to "noconform",
            "MESA_VK_WSI_PRESENT_MODE" to "immediate",
            "ZINK_DESCRIPTORS" to "lazy"
        ) else linkedMapOf(
            "LIBGL_ALWAYS_SOFTWARE" to "1",
            "GALLIUM_DRIVER" to "llvmpipe",
            "MESA_GL_VERSION_OVERRIDE" to "4.5"
        ).also { m -> if (chroot == null) m.put("MESA_LOADER_DRIVER_OVERRIDE", "swrast") }
    }

    /** Short name of what [gpuEnv] picks, for the page. */
    fun gpuModeLabel(): String = if (gpuEnv()["GALLIUM_DRIVER"] == "zink") "Turnip + Zink (GPU)" else "llvmpipe (software)"

    // ---------------- the session scripts ----------------

    private fun q(v: String) = ChrootSetup.quote(v)

    /**
     * The line that starts [desktop]'s session. KDE: plasmashell is restarted once (it often paints nothing at first);
     * when kwin's own binary cannot even load (a broken Qt/lib — the screen would stay black) the shell runs under
     * openbox instead of startplasma-x11; and a watchdog fires when nothing came up after a minute — the usual cause
     * is a hung or corrupt ksycoca cache from an earlier failed attempt — it clears the caches and starts plasmashell
     * under openbox directly, so a stuck session recovers on its own instead of showing a black screen forever.
     */
    private fun sessionExec(desktop: X11DesktopManager.Desktop): String = when (desktop) {
        X11DesktopManager.Desktop.KDE ->
            "exec dbus-launch --exit-with-session sh -c " + q(
                "(sleep 5 && pkill -9 plasmashell && plasmashell >/dev/null 2>&1) & " +
                    "(sleep 60; grep -q -e '/'plasmashell -e '^plasmashell' /proc/[0-9]*/cmdline 2>/dev/null || { " +
                    "pkill kbuildsycoca; rm -f ~/.cache/ksycoca*; " +
                    "(command -v openbox >/dev/null 2>&1 && openbox >/dev/null 2>&1) & plasmashell; }) & " +
                    "if command -v kwin_x11 >/dev/null 2>&1 && ! kwin_x11 --version >/dev/null 2>&1; then " +
                    "(command -v openbox >/dev/null 2>&1 && exec openbox >/dev/null 2>&1) & exec plasmashell; fi; " +
                    "exec startplasma-x11"
            )
        // Cinnamon: its shell paints nothing on GPU drivers — Clutter/muffin's GL context fails on Turnip+Zink
        // (termux-packages#26772) — and without the session identity nemo-desktop drops into its "default
        // behavior": a black background with only volume icons (termux-packages#25773). Give it the identity
        // and force Mesa's software path even when the GPU environment is active.
        X11DesktopManager.Desktop.CINNAMON ->
            "exec dbus-launch --exit-with-session sh -c " + q(
                "export XDG_CURRENT_DESKTOP=X-Cinnamon XDG_SESSION_DESKTOP=cinnamon DESKTOP_SESSION=cinnamon " +
                    "XDG_SESSION_TYPE=x11; " +
                    "export LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe MESA_LOADER_DRIVER_OVERRIDE=swrast " +
                    "MESA_GL_VERSION_OVERRIDE=4.5; " +
                    "unset VK_ICD_FILENAMES TU_DEBUG ZINK_DESCRIPTORS MESA_VK_WSI_PRESENT_MODE MESA_NO_ERROR " +
                    "MESA_GLES_VERSION_OVERRIDE; " +
                    "rm -rf \"\$HOME/.cache/sessions\" \"\$HOME/.cinnamon/sessions\" 2>/dev/null; " +
                    "exec ${desktop.sessionBinary}"
            )
        else -> "exec dbus-launch --exit-with-session ${desktop.sessionBinary}"
    }

    /**
     * AiShub's environment: writes $PREFIX/bin/aishub-desktop-session (graphics variables, the touch profile, then the
     * desktop) and returns its path, the command termux-x11 starts.
     */
    suspend fun writeTermuxSession(desktop: X11DesktopManager.Desktop): String = withContext(Dispatchers.IO) {
        val prefix = LocalEnvironmentManager.getPrefixDir(appContext)
        val bin = LocalEnvironmentManager.getBinDir(appContext)
        val toolkit = sessionScriptPath(null)
        val file = File(bin, "aishub-desktop-session")
        file.writeText(buildString {
            append("#!${File(bin, "sh").absolutePath}\n")
            append("# Ai'sHub: starts the Linux desktop session (graphics drivers, touch profile, then the desktop)\n")
            termuxEnv().filterKeys { it != "DEBIAN_FRONTEND" }.forEach { (k, v) -> append("export $k=${q(v)}\n") }
            // modern desktops (Plasma above all) need XDG_RUNTIME_DIR: a private directory the session can write to
            append("if [ -z \"\$XDG_RUNTIME_DIR\" ]; then XDG_RUNTIME_DIR=\"\${TMPDIR:-\$PREFIX/tmp}/runtime\"; " +
                "mkdir -p \"\$XDG_RUNTIME_DIR\" && chmod 700 \"\$XDG_RUNTIME_DIR\"; fi; export XDG_RUNTIME_DIR\n")
            if (toolkit != null) append("[ -f ${q(toolkit)} ] && AISHUB_RUNTIME=termux bash ${q(toolkit)} session-prep ${desktop.name} >/dev/null 2>&1\n")
            gpuEnv().forEach { (k, v) -> append("export $k=${q(v)}\n") }
            if (desktop == X11DesktopManager.Desktop.KDE) {
                append("export XDG_DATA_DIRS=${q(File(prefix, "share").absolutePath)}\${XDG_DATA_DIRS:+:\$XDG_DATA_DIRS}\n")
                append("export XDG_CONFIG_DIRS=${q(File(prefix, "etc/xdg").absolutePath)}\${XDG_CONFIG_DIRS:+:\$XDG_CONFIG_DIRS}\n")
            }
            append(sessionExec(desktop)).append('\n')
        })
        file.setExecutable(true, false)
        file.absolutePath
    }

    /** The Ubuntu chroot: the same session script in the user's ~/.local/bin; the command that starts it there. */
    suspend fun writeChrootSession(install: ChrootInstall, desktop: X11DesktopManager.Desktop): String {
        val toolkit = sessionScriptPath(install)
        val text = buildString {
            append("#!/bin/sh\n")
            append("# Ai'sHub: starts the Linux desktop session (touch profile, graphics, then the desktop)\n")
            if (toolkit != null) append("[ -f ${q(toolkit)} ] && AISHUB_RUNTIME=chroot bash ${q(toolkit)} session-prep ${desktop.name} >/dev/null 2>&1\n")
            gpuEnv().forEach { (k, v) -> append("export $k=${q(v)}\n") }
            append(sessionExec(desktop)).append('\n')
        }
        val r = ChrootSetup.asUser(appContext, install,
            "mkdir -p ~/.local/bin && cat > ~/.local/bin/aishub-desktop-session.part && chmod 755 ~/.local/bin/aishub-desktop-session.part && " +
                "mv -f ~/.local/bin/aishub-desktop-session.part ~/.local/bin/aishub-desktop-session",
            stdin = text.toByteArray(Charsets.UTF_8))
        return if (r.ok) "\$HOME/.local/bin/aishub-desktop-session" else desktop.startCommand
    }

    // ---------------- Termux:X11's own settings (clipboard, touch) ----------------

    fun setClipboard(on: Boolean) {
        prefs.edit().putBoolean("clipboard", on).apply()
        _state.update { it.copy(clipboard = on) }
        applyX11Preferences()
    }

    /**
     * Termux:X11's settings that go with the desktop: clipboard sharing both ways (text copied on Android pastes in
     * Linux and back), and with the touch profile direct touch instead of the trackpad mode.
     */
    fun applyX11Preferences(touchTurnedOff: Boolean = false) {
        runCatching {
            val s = _state.value
            val intent = Intent("com.termux.x11.CHANGE_PREFERENCE").setPackage(X11DesktopManager.X11_PACKAGE)
                .putExtra("clipboardEnable", s.clipboard.toString())
            // the user's own touch mode stays unless the profile is on (or was just turned off: back to the trackpad)
            if (s.touchProfile) intent.putExtra("touchMode", "3") else if (touchTurnedOff) intent.putExtra("touchMode", "1")
            appContext.sendBroadcast(intent)
        }.onFailure { Log.w(TAG, "Termux:X11 preferences: ${it.message}") }
    }

    // ---------------- touch-friendly profile ----------------

    fun refreshProfile() = scope.launch {
        val v = run(listOf("profile-status"), root = false, timeoutSeconds = 30).values()
        if (v.isNotEmpty()) _state.update { it.copy(touchHelper = v["helper"] == "yes") }
    }

    fun setTouchProfile(on: Boolean) = runWork(Work.PROFILE, if (on) "Turning on the touch-friendly desktop…" else "Turning off the touch-friendly desktop…") {
        if (on && !_state.value.touchHelper) {
            // the window fitting helper and the icons; the profile works without them when there is no network
            if (!step(listOf("profile-deps"), root = true)) appendLog("The helper could not be installed; the rest of the profile still applies.")
        }
        if (!step(listOf("profile-set", if (on) "on" else "off"), root = false, timeoutSeconds = 60)) return@runWork
        prefs.edit().putBoolean("touch_profile", on).apply()
        _state.update { it.copy(touchProfile = on, message = null, isError = false) }
        applyX11Preferences(touchTurnedOff = !on)
        report(if (on) "The touch-friendly desktop is used from the next start of the desktop (XFCE)."
            else "Your own desktop layout comes back at the next start of the desktop.")
        refreshProfile().join()
    }

    // ---------------- Linux distributions without root ----------------

    fun refreshDistros() = scope.launch {
        val v = run(listOf("distro-status"), root = false, timeoutSeconds = 60).values()
        if (v.isEmpty()) return@launch
        _state.update {
            it.copy(
                distrosKnown = true,
                distrosSupported = v["supported"] != "no",
                distros = DISTROS.map { d -> d.id }.filter { id -> v[id] == "yes" }.toSet(),
                storeTarget = if (it.storeTarget != "host" && v[it.storeTarget] != "yes") "host" else it.storeTarget
            )
        }
    }

    fun installDistro(id: String) = runWork(Work.DISTRO, "Installing ${label(id)}…") {
        val bundle = stagedRootfs(id)
        val args = listOf("distro-install", id) + (bundle?.let { listOf(it) } ?: emptyList())
        if (step(args, root = false, timeoutSeconds = 5400)) {
            bundle?.let { File(it).delete() } // the rootfs is extracted; the copy in the APK is always there again
            report(lastDone() ?: "${label(id)} is ready")
        }
        refreshDistros().join()
    }

    /**
     * The distribution's rootfs that ships inside the APK, copied into the runtime where proot-distro can read it,
     * or null when this build has none (built without scripts/fetch_distros.sh) or the phone's CPU can't run it
     * (the bundles are arm64). The copy is reused while its size still matches the APK's, and deleted after a
     * successful install.
     */
    private suspend fun stagedRootfs(id: String): String? = withContext(Dispatchers.IO) {
        if (Build.SUPPORTED_ABIS.firstOrNull() != "arm64-v8a") return@withContext null
        runCatching {
            val asset = "distros/$id.tar.xz"
            val expected = appContext.assets.openFd(asset).length // getLength() is a Kotlin property; File.length() below stays a method
            val dest = File(LocalEnvironmentManager.getPrefixDir(appContext), "share/aishub-desktop/distros/$id.tar.xz")
            if (expected > 0 && dest.isFile && dest.length() == expected) return@runCatching dest.absolutePath
            dest.parentFile?.mkdirs()
            appContext.assets.open(asset).use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            dest.absolutePath
        }.getOrNull()
    }

    @Volatile private var seedStarted = false

    /**
     * Sets up the distributions that come built into the APK, once per install — the first time the desktop starts
     * or this page opens — so they are there like a phone's camera apps, without a step to press. Only the bundled
     * copies are used (no silent downloads); a build without them keeps the manual Install button as it is.
     */
    fun seedDistros() {
        if (seedStarted || !::appContext.isInitialized || prefs.getBoolean("distros_auto", false) || job?.isActive == true) return
        seedStarted = true
        runWork(Work.DISTRO, "Setting up the Linux distributions built into Ai'sHub…") {
            refreshDistros().join()
            val s = _state.value
            if (!s.distrosKnown) {
                seedStarted = false // the status couldn't be read: try again at the next start
                return@runWork
            }
            prefs.edit().putBoolean("distros_auto", true).apply() // one automatic attempt only; Remove stays removed
            if (!s.distrosSupported) return@runWork
            val missing = DISTROS.filter { it.id !in s.distros }
            var failed = false
            var bundled = false
            for (d in missing) {
                val rootfs = stagedRootfs(d.id) ?: continue
                bundled = true
                if (step(listOf("distro-install", d.id, rootfs), root = false, timeoutSeconds = 5400)) File(rootfs).delete()
                else {
                    failed = true
                    break // step() already said why (no network for the setup packages, no space, …)
                }
            }
            refreshDistros().join()
            if (!failed) report(when {
                bundled -> lastDone() ?: "The Linux distributions are ready."
                missing.isEmpty() -> "The Linux distributions are ready."
                else -> "This build doesn't include the distributions; install them from this page."
            })
        }
    }

    fun removeDistro(id: String) = runWork(Work.DISTRO, "Removing ${label(id)}…") {
        if (step(listOf("distro-remove", id), root = false, timeoutSeconds = 900)) report(lastDone() ?: "Removed")
        refreshDistros().join()
    }

    fun syncDistro(id: String) = runWork(Work.DISTRO, "Adding ${label(id)}'s apps to the menu…") {
        val r = run(listOf("distro-sync", id), root = false, timeoutSeconds = 300) { l -> appendLog(l) }
        if (r.ok) report("${r.values()["synced"] ?: "0"} apps of ${label(id)} are in the desktop's menu.")
        else report(r.error(), isError = true)
    }

    fun label(id: String): String = DISTROS.firstOrNull { it.id == id }?.label ?: id

    // ---------------- Linux App Store ----------------

    fun setStoreTarget(target: String) {
        _state.update { it.copy(storeTarget = target, results = emptyList(), installedApps = emptyList(), featuredInstalled = emptySet()) }
        refreshStore()
    }

    /** The store command for the current target (a distribution's run inside it). */
    private fun storeArgs(vararg args: String): List<String> {
        val target = _state.value.storeTarget
        return if (target == "host") args.toList() else listOf("distro", target) + args
    }

    /** The package name of [app] for the current target, or null when it has none there. */
    fun packageFor(app: LinuxAppCatalog.App): String? = when (val t = _state.value.storeTarget) {
        "host" -> if (chroot != null) app.ubuntu else app.termux
        "ubuntu" -> app.ubuntu
        else -> if (t == "kali" || t == "debian") app.debian else null
    }

    /** Packages whose size was already asked for this session (the local apt lists rarely change). */
    private val sizedPkgs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Installed sizes for [pkgs] in the current store target, as "≈" on the rows: one local apt-cache call through
     * pkg-size — no network, nothing installed, unknown names simply get no line (and no estimate).
     */
    fun refreshPackageSizes(pkgs: Collection<String>) {
        val want = pkgs.filter { it.isNotBlank() && it !in sizedPkgs }.distinct()
        if (want.isEmpty()) return
        want.forEach { sizedPkgs += it }
        scope.launch {
            val r = run(storeArgs("pkg-size", *want.toTypedArray()), root = false, timeoutSeconds = 60)
            if (!r.ok) {
                want.forEach { sizedPkgs -= it } // apt lists not ready yet: try again next time
                return@launch
            }
            val sizes = r.values().mapNotNull { (k, value) ->
                if (!k.startsWith("pkgsize_")) null
                else k.removePrefix("pkgsize_") to ((value.toLongOrNull() ?: 0L) * 1024)
            }.toMap().filterValues { it > 0 }
            if (sizes.isNotEmpty()) _state.update { it.copy(packageSizes = it.packageSizes + sizes) }
        }
    }

    /** What the store's tabs show: the featured apps' install state and the installed apps. */
    fun refreshStore() = scope.launch {
        _state.update { it.copy(installedLoading = true) }
        val pkgs = LinuxAppCatalog.APPS.mapNotNull { packageFor(it) }.distinct()
        refreshPackageSizes(pkgs)
        val status = run(storeArgs("store-status", *pkgs.toTypedArray()), root = false, timeoutSeconds = 120).values()
        val installed = run(storeArgs("store-installed"), root = false, timeoutSeconds = 180).lines.mapNotNull { l ->
            val p = l.split('\t')
            if (p.size >= 5 && p[0] == "APP") StoreApp(p[1], p[2], p[3], p[4], installed = true) else null
        }
        refreshPackageSizes(installed.map { it.pkg })
        val web = run(listOf("webapp-list"), root = false, timeoutSeconds = 30).lines.mapNotNull { l ->
            val p = l.split('\t')
            if (p.size >= 2 && p[0] == "WEB") p[1] else null
        }.toSet()
        _state.update {
            it.copy(
                webApps = web,
                featuredInstalled = status.filterValues { v -> v == "yes" }.keys,
                installedApps = installed,
                installedLoading = false
            )
        }
    }

    private var searchJob: Job? = null

    fun search(query: String) {
        val q = query.trim()
        _state.update { it.copy(query = query) }
        searchJob?.cancel()
        if (q.length < 2) {
            _state.update { it.copy(results = emptyList(), searching = false) }
            return
        }
        searchJob = scope.launch {
            _state.update { it.copy(searching = true) }
            val r = run(storeArgs("store-search", q), root = false, timeoutSeconds = 180)
            val lower = q.lowercase()
            val results = r.lines.mapNotNull { l ->
                val p = l.split('\t')
                if (p.size >= 4 && p[0] == "PKG") StoreApp(p[1], p[1], p[1], p[3], installed = p[2] == "1") else null
            }.sortedWith(compareBy<StoreApp>({ it.pkg != lower }, { !it.pkg.startsWith(lower) }, { !it.pkg.contains(lower) }, { it.pkg }))
            _state.update { it.copy(results = results, searching = false) }
            refreshPackageSizes(results.map { it.pkg })
            if (!r.ok && results.isEmpty()) report(r.error(), isError = true)
        }
    }

    /**
     * Where [app] can be installed besides the current target: "host" (AiShub's own Linux, or the Ubuntu chroot) or
     * a distribution id, the ones that are installed first.
     */
    fun otherTargets(app: LinuxAppCatalog.App): List<String> {
        if (app.isWeb) return emptyList()
        val s = _state.value
        val all = buildList {
            if (if (chroot != null) app.ubuntu != null else app.termux != null) add("host")
            if (app.debian != null) { add("debian"); add("kali") }
            if (app.ubuntu != null) add("ubuntu")
        }.filter { it != s.storeTarget && (it == "host" || s.distrosSupported) }
        return all.sortedBy { if (it == "host" || it in s.distros) 0 else 1 }
    }

    /** Puts the web app [app] in the desktop's menu (in AiShub's own Linux or the Ubuntu chroot, whatever the target). */
    fun addWebApp(app: LinuxAppCatalog.App) = runWork(Work.STORE, "Adding ${app.name}…") {
        val url = app.web ?: return@runWork
        if (step(listOf("webapp-add", app.id, app.name, url, app.icon, if (app.android) "android" else "linux", app.menu), root = false, timeoutSeconds = 60)) {
            report(if (app.android) "${app.name} is in the desktop's menu (Games). It opens in the phone's browser; it works best with the desktop open."
                else "${app.name} is in the desktop's menu. It opens in the Linux browser (install Firefox or Chromium first).")
        }
        refreshStore().join()
    }

    fun removeWebApp(app: LinuxAppCatalog.App) = runWork(Work.STORE, "Removing ${app.name}…") {
        if (step(listOf("webapp-remove", app.id), root = false, timeoutSeconds = 60)) report("${app.name} was removed from the menu.")
        refreshStore().join()
    }

    fun install(pkg: String, name: String = pkg) = runWork(Work.STORE, "Installing $name…") {
        if (step(storeArgs("store-install", pkg), root = true)) report("$name is installed. It's in the desktop's menu.")
        afterStoreChange(pkg, installed = true)
    }

    fun remove(pkg: String, name: String = pkg) = runWork(Work.STORE, "Removing $name…") {
        if (step(storeArgs("store-remove", pkg), root = true, timeoutSeconds = 900)) report("$name was removed.")
        afterStoreChange(pkg, installed = false)
    }

    private suspend fun afterStoreChange(pkg: String, installed: Boolean) {
        val ok = run(storeArgs("store-status", pkg), root = false, timeoutSeconds = 60).values()[pkg] == "yes"
        _state.update { s -> s.copy(results = s.results.map { if (it.pkg == pkg) it.copy(installed = ok) else it }) }
        refreshStore().join()
        if (ok != installed) Log.w(TAG, "$pkg: expected installed=$installed, is $ok")
    }

    // ---------------- snapshots ----------------

    fun refreshSnapshots() = scope.launch {
        val list = run(listOf("snapshot-list"), root = false, timeoutSeconds = 60).lines.mapNotNull { l ->
            val p = l.split('\t')
            if (p.size >= 4 && p[0] == "SNAP") Snapshot(p[1], p[2].toLongOrNull() ?: 0, (p[3].toLongOrNull() ?: 0) * 1000) else null
        }.sortedByDescending { it.time }
        _state.update { it.copy(snapshots = list) }
    }

    fun createSnapshot(label: String) = runWork(Work.SNAPSHOT, "Saving a snapshot of the desktop…") {
        if (step(listOf("snapshot-create", label.ifBlank { "snapshot" }), root = false, timeoutSeconds = 900)) report(lastDone() ?: "Saved")
        refreshSnapshots().join()
    }

    fun restoreSnapshot(file: String) = runWork(Work.SNAPSHOT, "Restoring the snapshot…") {
        if (step(listOf("snapshot-restore", file), root = false, timeoutSeconds = 900)) report(lastDone() ?: "Restored")
    }

    fun deleteSnapshot(file: String) = runWork(Work.SNAPSHOT, "Deleting the snapshot…") {
        step(listOf("snapshot-delete", file), root = false, timeoutSeconds = 120)
        refreshSnapshots().join()
    }

    // ---------------- storage ----------------

    /** Free space below this (df, in KB) makes the app clear rebuildable caches by itself. */
    private const val AUTO_CLEAN_FREE_KB = 3L * 1024 * 1024 // 3 GiB
    /// …and never more often than that, so a genuinely full phone is not scanned-and-cleaned all day.
    private const val AUTO_CLEAN_COOLDOWN_MS = 24L * 60 * 60 * 1000
    @Volatile private var lastStorageAt = 0L
    @Volatile private var lastAutoCleanAt = 0L

    /**
     * Re-reads the storage numbers. The scan walks the whole install, so an automatic refresh is skipped when one
     * just ran (30 s) or another job is busy; the screen's refresh button and the post-clean refresh pass force.
     */
    fun refreshStorage(force: Boolean = false) = scope.launch {
        if (!force && (state.value.storageLoading || state.value.work != null ||
                System.currentTimeMillis() - lastStorageAt < 30_000L)) return@launch
        _state.update { it.copy(storageLoading = true) }
        val v = run(listOf("storage"), root = true, timeoutSeconds = 600).values()
        _state.update { it.copy(storage = v.mapNotNull { (k, value) -> value.toLongOrNull()?.let { k to it * 1024 } }.toMap(), storageLoading = false) }
        lastStorageAt = System.currentTimeMillis()
        autoCleanIfLow(v)
    }

    /**
     * Full features, small footprint (the Facebook-Lite rule): when free space runs low, clear only what the system
     * rebuilds by itself — downloaded packages and distribution images — never anything the user saved. Once a day
     * at most, never while another job runs; the manual Clean button still does everything (trash and logs too).
     */
    private fun autoCleanIfLow(v: Map<String, String>) {
        val freeKb = v["free"]?.toLongOrNull() ?: return
        if (freeKb >= AUTO_CLEAN_FREE_KB) return
        val now = System.currentTimeMillis()
        if (now - lastAutoCleanAt < AUTO_CLEAN_COOLDOWN_MS || _state.value.work != null) return
        lastAutoCleanAt = now
        runWork(Work.STORAGE, "Freeing space (caches only)…") {
            if (step(listOf("storage-autoclean"), root = true, timeoutSeconds = 300)) report(lastDone() ?: "Freed space")
            refreshStorage(force = true).join()
        }
    }

    fun cleanStorage() = runWork(Work.STORAGE, "Cleaning up downloaded files…") {
        if (step(listOf("storage-clean"), root = true, timeoutSeconds = 900)) report(lastDone() ?: "Cleaned up")
        refreshStorage(force = true).join()
    }

    // ---------------- Android apps on the desktop ----------------

    fun syncAndroidApps() = runWork(Work.ANDROID, "Adding Android apps to the desktop…") {
        val count = AndroidAppsBridge.sync(appContext)
        report("$count Android apps are in the desktop's menu (Android apps). Pinned apps are on the Desktop and in the dock.")
    }

    /** Runs [block] in the background with the extras' scope (for small page actions). */
    internal fun background(block: suspend () -> Unit) = scope.launch { runCatching { block() } }
}
