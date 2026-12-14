package com.aishub.data.x11

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.util.Log
import com.aishub.BuildConfig
import com.aishub.data.local.LocalCommandResult
import com.aishub.data.local.LocalEnvironmentManager
import com.aishub.data.local.StorageSpace
import com.aishub.data.local.chroot.ChrootInstall
import com.aishub.data.local.chroot.ChrootManager
import com.aishub.data.local.chroot.ChrootSetup
import com.aishub.data.updater.AppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import com.aishub.i18n.L
import com.aishub.data.remote.GitHubPageException
import com.aishub.data.remote.GitHubWeb

/**
 * Settings → X11 Desktop: sets up Termux:X11 (the app that shows the desktop, its companion
 * termux package with the `termux-x11` command, and a desktop such as XFCE) and starts/stops it.
 *
 * It uses AiShub's own Termux:X11 build (companions/termux-x11 of github.com/official-hub-000/Ai-s-Hub, published
 * to its termux-x11 release), package com.aishub.x11, signed
 * with AiShub's key. That app joins AiShub's UID (sharedUserId com.aishub) and process, so Android keeps the
 * desktop at full speed while it is on screen. Its companion package is aishub-termux-x11 from the same
 * release; the official termux-x11-nightly's loader only starts the official Termux:X11, so it is replaced when
 * found. The fork keeps its Java names (com.termux.x11.*): its intent actions below are those.
 *
 * In AiShub's Ubuntu chroot (when it is the phone's runtime) the desktop and its programs come from Ubuntu (apt) and
 * run in the chroot as its user, while the X server stays outside: the app starts it itself (app_process with the
 * Termux:X11 APK, as the app's own user, so no companion package and no Termux environment are needed), with its socket
 * in the app's storage, bind-mounted onto the chroot's /tmp/.X11-unix (chrootctl x11-bind), and the keyboard files
 * (xkb) copied once from the chroot's xkb-data.
 */
object X11DesktopManager {
    private const val TAG = "X11Desktop"
    private const val PREFS = "x11_desktop"

    /** AiShub's Termux:X11: this app's package name + ".x11". */
    const val X11_PACKAGE = "${BuildConfig.APPLICATION_ID}.x11"
    const val COMPANION_AISHUB = "aishub-termux-x11"
    const val COMPANION_OFFICIAL = "termux-x11-nightly"

    private const val FORK_REPO = "official-hub-000/Ai-s-Hub"
    /** The release (a fixed tag, replaced by every build) with the X11 app and its companion package. */
    private const val FORK_TAG = "termux-x11"
    const val FORK_RELEASES_PAGE = "https://github.com/$FORK_REPO/releases/tag/$FORK_TAG"
    private const val FORK_APK_URL = "https://github.com/$FORK_REPO/releases/download/$FORK_TAG/aishub-termux-x11-sharedUid.apk"

    private const val DISPLAY = ":0"

    /**
     * The xtradeb/apps PPA: Chromium and Firefox as real .deb packages for Ubuntu (arm64 too). Ubuntu's own packages of
     * both only install the snap, which does not run in a chroot. Its signing key is pinned by fingerprint.
     */
    private const val XTRADEB_KEY_FINGERPRINT = "5301FA4FD93244FBC6F6149982BB6851C64F6880"
    private const val LOG_FILE = "aishub-x11.log"
    private const val KEEP_CONFIGS = "-o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold"

    /**
     * Brings every installed package up to date before new ones are installed. Termux packages don't state the versions
     * they need, so a new package next to older libraries can fail to run (dbus 1.16 couldn't start with the base
     * system's older libexpat, and the desktop with it).
     */
    /** apt waits for another package operation's lock (up to 15 minutes) instead of failing with exit 100: a phone's
     *  terminal or another installer in the app may be busy with apt at the same moment. */
    private const val APT = "apt-get -o DPkg::Lock::Timeout=900"
    private const val UPGRADE = "${APT} full-upgrade -y $KEEP_CONFIGS"

    /** How long Start waits for the X server to listen on display :0. */
    private const val START_TIMEOUT_MS = 20_000L

    /** After that, how long the desktop must keep running: when its session fails, termux-x11 stops within about a second. */
    private const val SETTLE_MS = 3_000L

    /** How long Start waits for KDE's plasmashell: the X server can be up while the shell never comes up (black screen).
     * Longer than the session script's own 60-second rescue, so a rescued shell is seen before this gives up. */
    private const val SHELL_TIMEOUT_MS = 90_000L

    /** Lines of the X server's log that mean it stopped because something failed. */
    private val FAILURE_LINE = Regex(
        "exited, status=[1-9]|killed by signal|CANNOT LINK EXECUTABLE|Fatal server error|XKB_CONFIG_ROOT is not set|TMPDIR is not set"
    )

    /**
     * Desktops offered in the picker: the x11-repo packages to install (with the apps that make it complete: terminal,
     * files, text editor), and the command that starts a session.
     */
    enum class Desktop(val label: String, val packages: String, val sessionBinary: String) {
        XFCE("XFCE", "xfce4 xfce4-terminal xfce4-whiskermenu-plugin xfce4-notifyd thunar mousepad", "xfce4-session"),
        LXQT("LXQt", "lxqt qterminal pcmanfm-qt featherpad", "startlxqt"),
        MATE("MATE", "mate mate-terminal", "mate-session"),
        // openbox: the fallback window manager when kwin cannot start (its binary fails to load on some installs)
        KDE("KDE Plasma", "plasma-desktop konsole dolphin openbox", "startplasma-x11"),
        // Cinnamon: a full desktop that does not use KDE's stack (kwin/kded/ksycoca) — the alternative when Plasma does not run
        CINNAMON("Cinnamon", "cinnamon cinnamon-session", "cinnamon-session");

        val startCommand: String get() = "dbus-launch --exit-with-session $sessionBinary"
    }

    enum class Browser(val label: String, val packageName: String, val binaryName: String) {
        CHROMIUM("Chromium", "chromium", "chromium"),
        FIREFOX("Firefox", "firefox", "firefox")
    }

    /** What is running right now, so the screen shows progress and the log in that step. */
    enum class Task { APP, COMPANION, DESKTOP, BROWSER, START, CHILD_LIMIT }

    data class AppInfo(
        val versionName: String?,
        /** Shares AiShub's UID (and so its process): AiShub's own build on the Shared UID build. */
        val sameProcess: Boolean,
        /** Signed with AiShub's key (AiShub's build); otherwise the official one. */
        val aishubBuild: Boolean
    )

    data class State(
        val ready: Boolean = false,
        val bootstrapInstalled: Boolean = false,
        /** Null when Termux:X11 is not installed. */
        val app: AppInfo? = null,
        /** The installed companion package (aishub-termux-x11 or termux-x11-nightly), or null. */
        val companion: String? = null,
        val dbusInstalled: Boolean = false,
        val installedDesktops: Set<Desktop> = emptySet(),
        val desktop: Desktop = Desktop.XFCE,
        val installedBrowsers: Set<Browser> = emptySet(),
        val browser: Browser = Browser.CHROMIUM,
        val running: Boolean = false,
        /** The desktop runs in the Ubuntu chroot (the phone's runtime): no companion package, packages from Ubuntu. */
        val chroot: Boolean = false,
        val task: Task? = null,
        val progress: String? = null,
        val log: List<String> = emptyList(),
        val logTask: Task? = null,
        val message: String? = null,
        val isError: Boolean = false
    ) {
        /** The companion package whose loader starts AiShub's Termux:X11. */
        val neededCompanion: String get() = COMPANION_AISHUB

        /** Only AiShub's Termux:X11, sharing AiShub's UID, runs inside AiShub. */
        val appOk: Boolean get() = app?.sameProcess == true
        /** The chroot needs no companion: the app starts the X server itself. */
        val companionOk: Boolean get() = chroot || companion == neededCompanion
        val desktopOk: Boolean get() = desktop in installedDesktops && dbusInstalled
        val canStart: Boolean get() = appOk && companionOk && desktopOk
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private lateinit var appContext: Context
    private var job: Job? = null

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val prefs get() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        DesktopExtras.init(appContext)
        val saved = prefs.getString("desktop", null)
        val savedBrowser = prefs.getString("browser", null)
        _state.update {
            it.copy(
                desktop = Desktop.entries.firstOrNull { d -> d.name == saved } ?: Desktop.XFCE,
                browser = Browser.entries.firstOrNull { b -> b.name == savedBrowser } ?: Browser.CHROMIUM
            )
        }
    }

    fun setDesktop(desktop: Desktop) {
        prefs.edit().putString("desktop", desktop.name).apply()
        _state.update { it.copy(desktop = desktop) }
    }

    fun setBrowser(browser: Browser) {
        prefs.edit().putString("browser", browser.name).apply()
        _state.update { it.copy(browser = browser) }
    }

    fun clearMessage() = _state.update { it.copy(message = null, isError = false) }

    private fun report(message: String, isError: Boolean = false) =
        _state.update { it.copy(message = message, isError = isError) }

    // ---------------- state ----------------

    /** Re-reads everything from the phone: cheap (package manager, a few files and /proc), safe to poll. */
    fun refresh(force: Boolean = false) = scope.launch { refreshNow(force) }

    /** Set while [stop] stops the desktop, so that isn't reported as the desktop stopping by itself. */
    @Volatile
    private var stopRequested = false

    // ---------------- the Ubuntu chroot ----------------

    /** The chroot the desktop runs in, or null (AiShub's environment, or server mode). */
    private val chroot: ChrootInstall? get() = ChrootSetup.install()

    private val x11Dir get() = File(appContext.filesDir, "x11")
    /** The X server's TMPDIR in the chroot setup: its socket folder .X11-unix is bound into the chroot. */
    private val x11Tmp get() = File(x11Dir, "tmp")
    private val x11Sockets get() = File(x11Tmp, ".X11-unix")
    private val xkbDir get() = File(x11Dir, "xkb")

    private const val CHROOT_STATUS_MS = 15_000L
    @Volatile private var chrootStatus: Map<String, String>? = null
    @Volatile private var chrootStatusFor: String? = null
    @Volatile private var chrootStatusAt = 0L

    /** Which of the desktop's commands the chroot has (a root call, cached unless [force]). */
    private suspend fun chrootStatus(install: ChrootInstall, force: Boolean): Map<String, String> {
        val fresh = chrootStatusFor == install.path && System.currentTimeMillis() - chrootStatusAt < CHROOT_STATUS_MS
        if (!force && fresh) chrootStatus?.let { return it }
        val names = (listOf("dbus-launch") + Desktop.entries.map { it.sessionBinary } + Browser.entries.map { it.binaryName }).distinct()
        val r = ChrootSetup.asRoot(appContext, install,
            "for b in ${names.joinToString(" ")}; do if command -v \$b >/dev/null 2>&1; then echo \$b=yes; else echo \$b=no; fi; done", timeoutMs = 30_000L)
        val status = r.out.mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        if (r.ok) {
            chrootStatus = status
            chrootStatusFor = install.path
            chrootStatusAt = System.currentTimeMillis()
        }
        return status
    }

    private suspend fun refreshNow(force: Boolean = false) {
        val ctx = appContext
        val install = chroot
        if (install != null) {
            val status = chrootStatus(install, force)
            val running = xServerPids().isNotEmpty()
            val previous = _state.getAndUpdate {
                it.copy(
                    ready = true,
                    bootstrapInstalled = true,
                    chroot = true,
                    app = readAppInfo(ctx),
                    companion = null,
                    dbusInstalled = status["dbus-launch"] == "yes",
                    installedDesktops = Desktop.entries.filter { d -> status[d.sessionBinary] == "yes" }.toSet(),
                    installedBrowsers = Browser.entries.filter { b -> status[b.binaryName] == "yes" }.toSet(),
                    running = running
                )
            }
            if (previous.running && !running && !stopRequested && job?.isActive != true) reportStopped()
            if (running) AndroidAppsBridge.ensureWatching(ctx)
            return
        }
        val prefix = LocalEnvironmentManager.getPrefixDir(ctx)
        val bin = LocalEnvironmentManager.getBinDir(ctx)
        val dpkgInfo = File(prefix, "var/lib/dpkg/info")
        val companion = listOf(COMPANION_AISHUB, COMPANION_OFFICIAL).firstOrNull { File(dpkgInfo, "$it.list").exists() }
            ?.takeIf { File(bin, "termux-x11").exists() }
        val running = xServerPids().isNotEmpty()
        val previous = _state.getAndUpdate {
            it.copy(
                ready = true,
                bootstrapInstalled = LocalEnvironmentManager.isInstalled(ctx),
                chroot = false,
                app = readAppInfo(ctx),
                companion = companion,
                dbusInstalled = File(bin, "dbus-launch").exists(),
                installedDesktops = Desktop.entries.filter { d -> File(bin, d.sessionBinary).exists() }.toSet(),
                installedBrowsers = Browser.entries.filter { b -> File(bin, b.binaryName).exists() }.toSet(),
                running = running
            )
        }
        // It stopped without the Stop button (crashed, logged out, closed in Termux:X11). A running Start reports its own.
        if (previous.running && !running && !stopRequested && job?.isActive != true) reportStopped()
        if (running) AndroidAppsBridge.ensureWatching(ctx)
    }

    /** The desktop stopped by itself: say so, and why when the end of the X server's log shows an error. */
    private fun reportStopped() {
        val tail = xLogTail()
        val failed = tail.any { FAILURE_LINE.containsMatchIn(it) }
        _state.update {
            it.copy(
                logTask = Task.START,
                log = if (tail.isEmpty()) emptyList() else listOf(L.x11.desktopManager.endOfLogFile(LOG_FILE)) + tail,
                message = if (failed) L.x11.desktopManager.theDesktopStoppedBecauseOfAn(reasonHint(tail)) else L.x11.desktopManager.theDesktopHasStopped,
                isError = failed
            )
        }
    }

    /** The last lines of the X server's log (it grows while a desktop runs, so only its end is read). */
    private fun xLogTail(maxLines: Int = 60): List<String> {
        val file = if (chroot != null) File(x11Dir, LOG_FILE) else File(LocalEnvironmentManager.getTmpDir(appContext), LOG_FILE)
        val text = runCatching {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val from = (raf.length() - 64 * 1024).coerceAtLeast(0)
                val bytes = ByteArray((raf.length() - from).toInt())
                raf.seek(from)
                raf.readFully(bytes)
                // starting mid-file: the first line is cut, drop it
                String(bytes, Charsets.UTF_8).lines().let { if (from > 0) it.drop(1) else it }
            }
        }.getOrDefault(emptyList())
        return text.map { it.trimEnd() }.filter { it.isNotEmpty() }.takeLast(maxLines)
    }

    /** What to do about the errors we know, from the end of the X server's log. */
    private fun reasonHint(tail: List<String>): String = when {
        tail.any { "CANNOT LINK EXECUTABLE" in it } ->
            L.x11.desktopManager.aProgramCouldNotLoadA
        tail.any { "XKB_CONFIG_ROOT is not set" in it } ->
            L.x11.desktopManager.thisTermuxX11BuildCantFind
        tail.isEmpty() -> L.x11.desktopManager.itsLogFileIsEmpty(LOG_FILE)
        else -> L.x11.desktopManager.theReasonIsAtTheEnd
    }

    private fun readAppInfo(ctx: Context): AppInfo? {
        val pm = ctx.packageManager
        val info = try {
            pm.getPackageInfo(X11_PACKAGE, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        return AppInfo(
            versionName = info.versionName,
            sameProcess = info.applicationInfo?.uid == Process.myUid(),
            aishubBuild = pm.checkSignatures(ctx.packageName, X11_PACKAGE) == PackageManager.SIGNATURE_MATCH
        )
    }

    /**
     * The X server's processes. `termux-x11` starts it with app_process --nice-name="termux-x11 com.aishub.x11 …",
     * and it runs under AiShub's UID (it is a child of the terminal), so /proc shows it to us.
     */
    private fun xServerPids(): List<Int> = File("/proc").listFiles().orEmpty().mapNotNull { dir ->
        val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
        val cmdline = runCatching { File(dir, "cmdline").readBytes() }.getOrNull() ?: return@mapNotNull null
        val argv0 = String(cmdline, Charsets.UTF_8).substringBefore('\u0000')
        pid.takeIf { argv0.startsWith("termux-x11 ") }
    }

    /** Waits up to [timeoutMs] for a process whose argv0's base name is exactly [name] (the desktop's processes are ours). */
    private suspend fun awaitProcess(name: String, timeoutMs: Long): Boolean {
        val until = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (processByName(name)) return true
            if (System.currentTimeMillis() >= until) return false
            delay(250)
        }
    }

    /** Exact base-name match so the session script's own "pkill -9 plasmashell" line never counts as the shell itself. */
    private fun processByName(name: String): Boolean = File("/proc").listFiles().orEmpty().any { dir ->
        val cmdline = runCatching { File(dir, "cmdline").readBytes() }.getOrNull() ?: return@any false
        String(cmdline, Charsets.UTF_8).split(Char(0)).any { it.substringAfterLast('/') == name }
    }

    // ---------------- step 1: the Termux:X11 app ----------------

    /** Downloads AiShub's Termux:X11 build and opens the system installer. */
    fun installApp() = runTask(Task.APP) {
        val url = FORK_APK_URL
        appendLog(L.x11.desktopManager.downloadingAishubsTermuxX11Build)
        appendLog(url)
        // private cache: on Android 10 and older other apps could swap a file in externalCacheDir before it installs
        val dir = File(appContext.cacheDir, "x11").apply { mkdirs() }
        val apk = File(dir, "termux-x11.apk")
        download(url, apk) { pct -> _state.update { it.copy(progress = L.x11.desktopManager.downloadingTermuxX11Pct(pct)) } }
        appendLog(L.x11.desktopManager.downloadedValueKb(apk.length() / 1024))
        val opened = withContext(Dispatchers.Main) { AppUpdateManager(appContext).installApk(apk) }
        if (opened) {
            appendLog(L.x11.desktopManager.openedTheInstallerConfirmTheInstall)
        } else {
            report(L.x11.desktopManager.allowAishubToInstallAppsThe, isError = true)
        }
    }

    /** Opens the system uninstall dialog for Termux:X11 (needed to switch between the official and AiShub builds). */
    fun uninstallApp(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:$X11_PACKAGE")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { report(L.x11.desktopManager.couldNotOpenTheUninstallDialog(it.message), isError = true) }
    }

    // ---------------- step 2: the companion package (termux-x11 command) ----------------

    fun installCompanion() = runTask(Task.COMPANION) {
        if (chroot != null) {
            appendLog(L.x11.desktopManager.notNeededInTheUbuntuChroot)
            return@runTask
        }
        val enableRepo = "${APT} update && ${APT} install -y $KEEP_CONFIGS x11-repo && ${APT} update"
        val deb = File(LocalEnvironmentManager.getTmpDir(appContext), "$COMPANION_AISHUB.deb")
        appendLog(L.x11.desktopManager.findingTheLatestCompanionAishubPackage(COMPANION_AISHUB))
        val url = latestForkDebUrl()
        appendLog(url)
        download(url, deb) { pct -> _state.update { it.copy(progress = L.x11.desktopManager.downloadingNamePct(COMPANION_AISHUB, pct)) } }
        appendLog(L.x11.desktopManager.downloadedValueKb(deb.length() / 1024))
        // A path (not a name) makes apt install the file and pull its dependency (xkeyboard-config) from x11-repo;
        // it also removes termux-x11-nightly, which it conflicts with
        val command = "$enableRepo && ${APT} install -y $KEEP_CONFIGS '${deb.absolutePath}'; s=\$?; rm -f '${deb.absolutePath}'; exit \$s"
        shellTask("Installing $COMPANION_AISHUB…", command, 1800)
    }

    // ---------------- step 3: a desktop ----------------

    /**
     * The desktop's own Ubuntu packages: what Delete removes (without recommends, so each desktop stays light).
     * The shared base (dbus, xkb, icons, fonts) is added by [ubuntuPackages] and stays.
     */
    private fun ubuntuDesktopPackages(desktop: Desktop): String = when (desktop) {
        Desktop.XFCE -> "xfce4 xfce4-terminal xfce4-notifyd"
        Desktop.LXQT -> "lxqt-core openbox qterminal pcmanfm-qt featherpad"
        Desktop.MATE -> "mate-desktop-environment-core mate-terminal"
        Desktop.KDE -> "kde-plasma-desktop konsole dolphin openbox"
        Desktop.CINNAMON -> "cinnamon cinnamon-session"
    }

    private fun ubuntuPackages(desktop: Desktop): String =
        ubuntuDesktopPackages(desktop) + " dbus-x11 xkb-data x11-utils adwaita-icon-theme fonts-dejavu-core"

    fun installDesktop() = runTask(Task.DESKTOP) {
        val desktop = _state.value.desktop
        chroot?.let { install ->
            // KDE and Cinnamon take their recommended parts too: without them the session starts and paints
            // nothing (a black screen)
            val recommends = if (desktop == Desktop.KDE || desktop == Desktop.CINNAMON) "" else "--no-install-recommends "
            chrootTask(install, L.x11.desktopManager.installingLabelInTheUbuntuChroot(desktop.label),
                "export DEBIAN_FRONTEND=noninteractive; ${APT} update && ${APT} install -y $recommends$KEEP_CONFIGS ${ubuntuPackages(desktop)}",
                asRoot = true, timeoutSeconds = 3600)
            // the keyboard files may be new or updated: copied again at the next start
            xkbDir.deleteRecursively()
            return@runTask
        }
        shellTask(
            L.x11.desktopManager.updatingInstalledPackagesThenInstalling(desktop.label),
            "${APT} update && ${APT} install -y $KEEP_CONFIGS x11-repo && ${APT} update && " +
                "$UPGRADE && ${APT} install -y $KEEP_CONFIGS dbus ${desktop.packages}",
            3600
        )
    }

    /**
     * Deletes the selected desktop: purges its packages and then autoremoves what only they needed, so its storage
     * comes back (the user keeps one desktop and drops the rest). The shared base packages and the user's files stay.
     */
    fun deleteDesktop() = runTask(Task.DESKTOP) {
        val desktop = _state.value.desktop
        if (_state.value.running) {
            report(L.x11.desktopManager.turnOffTheDesktopBeforeDeletingIt, isError = true)
            return@runTask
        }
        chroot?.let { install ->
            chrootTask(install, L.x11.desktopManager.removingLabelInTheUbuntuChroot(desktop.label),
                "export DEBIAN_FRONTEND=noninteractive; ${APT} remove --purge -y ${ubuntuDesktopPackages(desktop)} && " +
                    "${APT} autoremove -y",
                asRoot = true, timeoutSeconds = 3600)
            return@runTask
        }
        shellTask(
            L.x11.desktopManager.removingLabelAndItsPackages(desktop.label),
            "${APT} remove --purge -y ${desktop.packages} && ${APT} autoremove -y",
            3600
        )
    }

    // ---------------- browser ----------------

    fun installBrowser() = runTask(Task.BROWSER) {
        val browser = _state.value.browser
        chroot?.let { install ->
            // the PPA's key (pinned fingerprint), its source, and a pin so its Chromium / Firefox win over Ubuntu's snap ones
            val ppa = "https://ppa.launchpadcontent.net/xtradeb/apps/ubuntu"
            val command = "export DEBIAN_FRONTEND=noninteractive; set -e; " +
                ". /etc/os-release; command -v curl >/dev/null || { ${APT} update && ${APT} install -y --no-install-recommends ca-certificates curl; }; " +
                "mkdir -p /etc/apt/keyrings; " +
                "curl -fsSL --retry 3 'https://keyserver.ubuntu.com/pks/lookup?op=get&options=mr&search=0x$XTRADEB_KEY_FINGERPRINT' -o /etc/apt/keyrings/xtradeb.asc.part; " +
                "mv -f /etc/apt/keyrings/xtradeb.asc.part /etc/apt/keyrings/xtradeb.asc; chmod 644 /etc/apt/keyrings/xtradeb.asc; " +
                "echo \"deb [signed-by=/etc/apt/keyrings/xtradeb.asc] $ppa \$VERSION_CODENAME main\" > /etc/apt/sources.list.d/xtradeb-apps.list; " +
                "printf 'Package: chromium* firefox*\\nPin: release o=LP-PPA-xtradeb-apps\\nPin-Priority: 1001\\n' > /etc/apt/preferences.d/aishub-xtradeb; " +
                "${APT} update && ${APT} install -y $KEEP_CONFIGS ${browser.packageName}"
            chrootTask(install, L.x11.desktopManager.installingLabelInTheUbuntuChroot2(browser.label), command, asRoot = true, timeoutSeconds = 3600)
            return@runTask
        }
        shellTask(
            L.x11.desktopManager.updatingInstalledPackagesThenInstalling2(browser.label),
            "${APT} update && ${APT} install -y $KEEP_CONFIGS tur-repo && ${APT} update && " +
                "$UPGRADE && ${APT} install -y $KEEP_CONFIGS ${browser.packageName}",
            3600
        )
    }

    // ---------------- step 4: start / open / stop ----------------

    /**
     * Starts the X server with the chosen desktop (unless it is already running) and opens Termux:X11 once the desktop is
     * really up: the server listens on display :0 and keeps running for [SETTLE_MS]. (Its process exists long before
     * that, and when the desktop session fails, termux-x11 stops the server too.) Otherwise the end of its log says why.
     */
    fun start(context: Context) = runTask(Task.START) {
        chroot?.let { install ->
            if (startInChroot(install)) withContext(Dispatchers.Main) { open(context) }
            return@runTask
        }
        // the distributions bundled in the APK set themselves up in the background — once per install, so they are
        // ready like a phone's camera apps; the desktop itself starts regardless
        DesktopExtras.init(context)
        DesktopExtras.seedDistros()
        if (xServerPids().isEmpty()) {
            stopRequested = false
            prepareTermuxHome()
            val tmp = LocalEnvironmentManager.getTmpDir(appContext)
            // Left behind when the X server was killed: it would refuse to start ("Server is already active for display 0")
            File(tmp, ".X0-lock").delete()
            val socket = File(tmp, ".X11-unix/X0")
            socket.delete()
            val desktop = _state.value.desktop
            val log = File(tmp, LOG_FILE)
            _state.update { it.copy(progress = L.x11.desktopManager.startingTheXServer) }
            // the session script: graphics drivers (GPU or software), the touch profile, then the desktop
            val session = runCatching { DesktopExtras.writeTermuxSession(desktop) }
                .onFailure { Log.w(TAG, "session script: ${it.message}") }.getOrNull() ?: desktop.startCommand
            appendLog("Graphics: ${DesktopExtras.gpuModeLabel()}")
            DesktopExtras.applyX11Preferences()
            // nohup + redirects: the command returns at once and the X server outlives it
            val command = "nohup termux-x11 $DISPLAY -xstartup \"$session\" " +
                "> '${log.absolutePath}' 2>&1 < /dev/null &"
            appendLog("$ $command")
            shell(command, 30)

            // 1. the X server comes up and listens on display :0 (its socket appears)
            val startedAt = System.currentTimeMillis()
            var seen = false
            var listening = false
            while (System.currentTimeMillis() - startedAt < START_TIMEOUT_MS) {
                delay(250)
                val alive = xServerPids().isNotEmpty()
                if (alive) seen = true
                if (alive && socket.exists()) { listening = true; break }
                if (!alive && (seen || System.currentTimeMillis() - startedAt > 5_000)) break
            }
            if (!listening) {
                failStart(desktop, seen)
                return@runTask
            }
            appendLog(L.x11.desktopManager.xServerListeningOnDisplayDisplay(DISPLAY))

            // 2. the desktop session starts; if it exits, the X server stops with it
            _state.update { it.copy(progress = L.x11.desktopManager.startingLabel(desktop.label)) }
            val settleUntil = System.currentTimeMillis() + SETTLE_MS
            while (System.currentTimeMillis() < settleUntil) {
                delay(250)
                if (xServerPids().isEmpty()) {
                    failStart(desktop, seen = true)
                    return@runTask
                }
            }
            // KDE: the X server can stay up while nothing paints (plasmashell never came up): say so with the log
            // instead of showing a black screen forever
            if (desktop == Desktop.KDE && !awaitProcess("plasmashell", SHELL_TIMEOUT_MS)) {
                val tail = xLogTail()
                if (tail.isNotEmpty()) {
                    appendLog(L.x11.desktopManager.endOfLogFile(LOG_FILE))
                    tail.forEach(::appendLog)
                }
                report(L.x11.desktopManager.theDesktopShellNeverStarted(desktop.label) + " " + reasonHint(tail), isError = true)
                refreshNow()
                return@runTask
            }
            // Cinnamon: the session process stays alive while its shell never comes up (its GL context fails),
            // which would show a black screen forever — fail with the log instead, like KDE
            if (desktop == Desktop.CINNAMON && !awaitProcess("cinnamon", SHELL_TIMEOUT_MS)) {
                val tail = xLogTail()
                if (tail.isNotEmpty()) {
                    appendLog(L.x11.desktopManager.endOfLogFile(LOG_FILE))
                    tail.forEach(::appendLog)
                }
                report(L.x11.desktopManager.theDesktopShellNeverStarted(desktop.label) + " " + reasonHint(tail), isError = true)
                refreshNow()
                return@runTask
            }
            appendLog(L.x11.desktopManager.labelRunningOnDisplayDisplay(desktop.label, DISPLAY))
        }
        AndroidAppsBridge.ensureWatching(appContext)
        refreshNow()
        withContext(Dispatchers.Main) { open(context) }
    }

    /**
     * Start in the Ubuntu chroot: keyboard files, the X server (as the app), its socket shared into the chroot, then the
     * desktop session in the chroot as its user. True when the desktop is up.
     */
    private suspend fun startInChroot(install: ChrootInstall): Boolean {
        val desktop = _state.value.desktop
        if (xServerPids().isEmpty()) {
            stopRequested = false
            if (!ensureXkb(install)) return false
            _state.update { it.copy(progress = L.x11.desktopManager.startingTheXServer) }
            val apk = runCatching { appContext.packageManager.getApplicationInfo(X11_PACKAGE, 0).sourceDir }.getOrNull()
                ?: run { report(L.x11.desktopManager.termuxX11IsNotInstalled, isError = true); return false }
            x11Sockets.mkdirs()
            runCatching { Os.chmod(x11Tmp.absolutePath, "700".toInt(8)) }
            runCatching { Os.chmod(x11Sockets.absolutePath, "1777".toInt(8)) }
            // left behind when the X server was killed: it would refuse to start
            File(x11Tmp, ".X0-lock").delete()
            val socket = File(x11Sockets, "X0")
            socket.delete()
            val log = File(x11Dir, LOG_FILE)
            // what the termux-x11 command does, without the Termux environment: the X server from the Termux:X11 APK
            val pb = ProcessBuilder("/system/bin/setsid", "/system/bin/app_process", "-Xnoimage-dex2oat", "/",
                "--nice-name=termux-x11 $X11_PACKAGE $DISPLAY", "com.termux.x11.CmdEntryPoint", DISPLAY)
                .directory(x11Dir)
                .redirectErrorStream(true)
                .redirectOutput(log)
                .redirectInput(File("/dev/null"))
            pb.environment().apply {
                remove("LD_PRELOAD"); remove("LD_LIBRARY_PATH")
                put("CLASSPATH", apk)
                put("TMPDIR", x11Tmp.absolutePath)
                put("XKB_CONFIG_ROOT", xkbDir.absolutePath)
            }
            appendLog("$ app_process … com.termux.x11.CmdEntryPoint $DISPLAY   (TMPDIR=${x11Tmp.absolutePath})")
            pb.start()
            val startedAt = System.currentTimeMillis()
            var listening = false
            while (System.currentTimeMillis() - startedAt < START_TIMEOUT_MS) {
                delay(250)
                if (xServerPids().isNotEmpty() && socket.exists()) { listening = true; break }
                if (xServerPids().isEmpty() && System.currentTimeMillis() - startedAt > 5_000) break
            }
            if (!listening) {
                failStart(desktop, seen = xServerPids().isNotEmpty())
                return false
            }
            appendLog(L.x11.desktopManager.xServerListeningOnDisplayDisplay(DISPLAY))
        }

        // the socket folder into the chroot's /tmp/.X11-unix (again after a restart of the chroot)
        _state.update { it.copy(progress = L.x11.desktopManager.sharingTheDisplayWithTheUbuntu) }
        val bind = ChrootManager.runCtl(appContext, listOf("x11-bind", "--root", install.path, "--path", x11Sockets.absolutePath))
        if (!bind.ok) {
            report(L.x11.desktopManager.couldNotShareTheDisplayWith(bind.message()), isError = true)
            return false
        }

        // the desktop session, in the chroot as its user (it ends when the X server stops)
        val session = desktop.sessionBinary
        if (!chrootSessionRunning(install, session)) {
            runCatching { ChrootSetup.asUser(appContext, install, desktopHomeScript("/sdcard", null), timeoutMs = 30_000L) }
            _state.update { it.copy(progress = L.x11.desktopManager.startingLabel(desktop.label)) }
            // the session script in the user's ~/.local/bin: the touch profile and graphics settings, then the desktop
            val session = runCatching { DesktopExtras.writeChrootSession(install, desktop) }.getOrNull() ?: desktop.startCommand
            DesktopExtras.applyX11Preferences()
            val command = "export DISPLAY=$DISPLAY; d=/tmp/runtime-\$(id -u); mkdir -p \$d && chmod 700 \$d; export XDG_RUNTIME_DIR=\$d; " +
                "mkdir -p ~/.cache; cd ~; setsid nohup $session > ~/.cache/aishub-x11-session.log 2>&1 < /dev/null & echo started"
            val r = ChrootSetup.asUser(appContext, install, command, timeoutMs = 30_000L)
            if (!r.ok) {
                report(L.x11.desktopManager.couldNotStartLabelInThe(desktop.label, r.message()), isError = true)
                return false
            }
            delay(SETTLE_MS)
            if (!chrootSessionRunning(install, session)) {
                val tail = ChrootSetup.asUser(appContext, install, "tail -n 20 ~/.cache/aishub-x11-session.log 2>/dev/null").out
                if (tail.isNotEmpty()) {
                    appendLog(L.x11.desktopManager.endOfCacheAishubX11Session)
                    tail.forEach(::appendLog)
                }
                report(L.x11.desktopManager.labelStoppedRightAfterStartingThe(desktop.label), isError = true)
                return false
            }
            // Cinnamon: same as on Termux — the session process lives while its shell may never come up (its
            // GL context fails): say so with the session log instead of leaving a black screen
            if (desktop == Desktop.CINNAMON && !awaitProcess("cinnamon", SHELL_TIMEOUT_MS)) {
                val shellTail = ChrootSetup.asUser(appContext, install,
                    "tail -n 40 ~/.cache/aishub-x11-session.log 2>/dev/null").out
                if (shellTail.isNotEmpty()) {
                    appendLog(L.x11.desktopManager.endOfCacheAishubX11Session)
                    shellTail.forEach(::appendLog)
                }
                report(L.x11.desktopManager.theDesktopShellNeverStarted(desktop.label), isError = true)
                refreshNow()
                return false
            }
        }

        // KDE: the X server can be up while nothing paints (plasmashell never came up): say so with the session's
        // log instead of showing a black screen forever
        if (desktop == Desktop.KDE) {
            val until = System.currentTimeMillis() + SHELL_TIMEOUT_MS
            while (System.currentTimeMillis() < until && !chrootSessionRunning(install, "plasmashell")) delay(250)
            if (!chrootSessionRunning(install, "plasmashell")) {
                val tail = ChrootSetup.asUser(appContext, install, "tail -n 20 ~/.cache/aishub-x11-session.log 2>/dev/null").out
                if (tail.isNotEmpty()) {
                    appendLog(L.x11.desktopManager.endOfCacheAishubX11Session)
                    tail.forEach(::appendLog)
                }
                report(L.x11.desktopManager.theDesktopShellNeverStarted(desktop.label), isError = true)
                return false
            }
        }
        appendLog(L.x11.desktopManager.labelRunningOnDisplayDisplay(desktop.label, DISPLAY))
        AndroidAppsBridge.ensureWatching(appContext)
        refreshNow(force = true)
        return true
    }

    // ---------------- the desktop's own setup (phone storage, Turn off) ----------------

    /** The terminal's command that turns the desktop off from inside it (its menu's "Turn off desktop"). */
    private const val OFF_COMMAND = "aishub-desktop-off"

    /**
     * Before the desktop starts (AiShub's environment): the phone's storage files (the All files access permission
     * gives them; the storage folders under ~/storage too) and the "Turn off desktop" command for its menu.
     */
    private suspend fun prepareTermuxHome() {
        val ctx = appContext
        runCatching {
            if (com.aishub.data.local.TermuxStorageSetupManager.hasStoragePermission(ctx))
                com.aishub.data.local.TermuxStorageSetupManager.setupStorageSymlinks(ctx)
        }
        val bin = LocalEnvironmentManager.getBinDir(ctx)
        val off = File(bin, OFF_COMMAND)
        runCatching {
            val action = ctx.packageName + X11StopReceiver.ACTION_SUFFIX
            off.writeText(buildString {
                append("#!${File(bin, "sh").absolutePath}\n")
                append("# Ai'sHub: turns the Linux desktop off (Ai'sHub stops the X server, its apps and the Termux:X11 window)\n")
                append("am broadcast -a '$action' -p '${ctx.packageName}' >/dev/null 2>&1 && exit 0\n")
                // without the am command: close the window and stop the X server here
                append("am broadcast -a com.termux.x11.ACTION_STOP -p '$X11_PACKAGE' >/dev/null 2>&1\n")
                append("pkill -TERM -f '^termux-x11 ' 2>/dev/null\n")
                append("exit 0\n")
            })
            off.setExecutable(true, false)
        }
        val storage = android.os.Environment.getExternalStorageDirectory().absolutePath
        val r = runCatching { shell(desktopHomeScript(storage, off.absolutePath), 30) }.getOrNull()
        if (r != null && r.exitCode != 0) Log.w(TAG, "desktop home setup: ${r.output.takeLast(300)}")
    }

    /**
     * Shell run as the desktop's user before its session starts (AiShub's environment or the Ubuntu chroot):
     * - the phone's storage [storage] on the desktop ("Phone storage") and in the file manager's places (GTK bookmarks,
     *   which Thunar, PCManFM-Qt and file dialogs read), since Android's own / can't be opened ("Permission denied");
     * - XFCE's "File System" desktop icon (that / again) hidden at login;
     * - [offCommand] (null: none) as "Turn off desktop" in the desktop's menu.
     * Nothing the user changed is replaced: bookmarks are only added, and the desktop link only made when missing.
     */
    private fun desktopHomeScript(storage: String, offCommand: String?): String = buildString {
        fun q(v: String) = "'" + v.replace("'", "'\\''") + "'"
        append("S=${q(storage)}; ")
        append("mkdir -p \"\$HOME/Desktop\" \"\$HOME/.config/gtk-3.0\" \"\$HOME/.config/autostart\" \"\$HOME/.local/share/applications\"; ")
        append("L=\"\$HOME/Desktop/Phone storage\"; [ -e \"\$L\" ] || [ -L \"\$L\" ] || ln -s \"\$S\" \"\$L\"; ")
        append("B=\"\$HOME/.config/gtk-3.0/bookmarks\"; touch \"\$B\"; ")
        append("add() { grep -q \"^file://\$1 \" \"\$B\" 2>/dev/null || echo \"file://\$1 \$2\" >> \"\$B\"; }; ")
        append("add \"\$S\" 'Phone storage'; add \"\$S/Download\" Downloads; add \"\$S/DCIM\" Camera; ")
        append("add \"\$S/Pictures\" Pictures; add \"\$S/Documents\" Documents; ")
        append("printf '%s\\n' '[Desktop Entry]' 'Type=Application' \"Name=Ai'sHub desktop setup\" ")
        append("'Exec=xfconf-query -c xfce4-desktop -p /desktop-icons/file-icons/show-filesystem -n -t bool -s false' ")
        append("'OnlyShowIn=XFCE;' 'NoDisplay=true' > \"\$HOME/.config/autostart/aishub-desktop-setup.desktop\"; ")
        if (offCommand != null) {
            append("printf '%s\\n' '[Desktop Entry]' 'Type=Application' 'Name=Turn off desktop' ")
            append("\"Comment=Stop the Linux desktop and go back to Ai'sHub\" ${q("Exec=$offCommand")} ")
            append("'Icon=system-shutdown' 'Categories=System;' 'Terminal=false' ")
            append("> \"\$HOME/.local/share/applications/aishub-turn-off-desktop.desktop\"; ")
        }
        append("true")
    }

    /** Whether the chroot's user runs [session] (procps' pgrep; without it, assumed running). */
    private suspend fun chrootSessionRunning(install: ChrootInstall, session: String): Boolean {
        // pgrep -x refuses patterns longer than 15 characters (cinnamon-session is 16 and never matches), so the
        // truncated name that /proc/<pid>/comm actually holds is tried too
        val r = ChrootSetup.asUser(appContext, install,
            "if command -v pgrep >/dev/null 2>&1; then " +
                "{ pgrep -u \$(id -u) -x $session >/dev/null || pgrep -u \$(id -u) -x \$(printf %.15s $session) >/dev/null; } " +
                "&& echo yes || echo no; else echo yes; fi")
        return r.out.lastOrNull()?.trim() == "yes"
    }

    /** The chroot's keyboard files (xkb-data) in the app's storage, where the X server reads them: copied once. */
    private suspend fun ensureXkb(install: ChrootInstall): Boolean {
        if (File(xkbDir, "rules").isDirectory && File(xkbDir, "keycodes").isDirectory) return true
        _state.update { it.copy(progress = L.x11.desktopManager.copyingTheKeyboardFilesFromThe) }
        val staging = File(x11Dir, "xkb.new")
        staging.deleteRecursively()
        staging.mkdirs()
        val base = staging.canonicalPath + File.separator
        val r = ChrootManager.streamAsRoot(appContext, install, "[ -d /usr/share/X11/xkb ] || exit 3; exec tar -C /usr/share/X11 -cf - xkb") { input ->
            org.apache.commons.compress.archivers.tar.TarArchiveInputStream(input).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    val target = File(staging, entry.name)
                    // only inside the staging folder
                    if (!target.canonicalPath.startsWith(base) && target.canonicalPath != staging.canonicalPath) continue
                    when {
                        entry.isDirectory -> target.mkdirs()
                        entry.isSymbolicLink -> { target.parentFile?.mkdirs(); runCatching { Os.symlink(entry.linkName, target.absolutePath) } }
                        else -> { target.parentFile?.mkdirs(); target.outputStream().use { tar.copyTo(it) } }
                    }
                }
            }
        }
        val copied = File(staging, "xkb")
        if (!r.ok || !File(copied, "rules").isDirectory) {
            staging.deleteRecursively()
            report(L.x11.desktopManager.theUbuntuChrootHasNoKeyboard, isError = true)
            return false
        }
        xkbDir.deleteRecursively()
        if (!copied.renameTo(xkbDir)) { report(L.x11.desktopManager.couldNotKeepTheKeyboardFiles, isError = true); return false }
        staging.deleteRecursively()
        appendLog(L.x11.desktopManager.keyboardFilesCopiedFromTheUbuntu)
        return true
    }

    /** Start failed: the end of the X server's log goes into step 4's log, and the message says what happened. */
    private suspend fun failStart(desktop: Desktop, seen: Boolean) {
        val tail = xLogTail()
        if (tail.isNotEmpty()) {
            appendLog(L.x11.desktopManager.endOfLogFile(LOG_FILE))
            tail.forEach(::appendLog)
        }
        // termux-x11 prints "<pid> exited, status=<n>" when the desktop session ends
        val sessionEnded = tail.any { Regex("^\\d+ (exited, status=|killed by signal)").containsMatchIn(it) }
        val what = when {
            !seen -> L.x11.desktopManager.theXServerDidNotStart
            sessionEnded -> L.x11.desktopManager.labelStoppedRightAfterStartingAnd(desktop.label)
            else -> L.x11.desktopManager.theXServerStoppedRightAfter
        }
        refreshNow()
        report("$what ${reasonHint(tail)}", isError = true)
    }

    fun open(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(X11_PACKAGE)
        if (intent == null) {
            report(L.x11.desktopManager.termuxX11IsNotInstalled, isError = true)
            return
        }
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { report(L.x11.desktopManager.couldNotOpenTermuxX11Message(it.message), isError = true) }
    }

    /** Closes the Termux:X11 window and stops the X server; the desktop's programs exit with it. */
    fun stop(context: Context) = scope.launch {
        stopRequested = true
        try {
            runCatching {
                // the fork's own action name (its Java code keeps com.termux.x11), sent to its package com.aishub.x11
                context.sendBroadcast(Intent("com.termux.x11.ACTION_STOP").setPackage(X11_PACKAGE))
            }
            // SIGTERM (not SIGKILL) so the X server removes its lock file and socket
            xServerPids().forEach { pid -> runCatching { Os.kill(pid, OsConstants.SIGTERM) } }
            for (attempt in 0 until 12) {
                if (xServerPids().isEmpty()) break
                delay(250)
            }
            xServerPids().forEach { pid -> runCatching { Os.kill(pid, OsConstants.SIGKILL) } }
            // in the chroot the session loses its display and ends; its D-Bus helper is ended too
            chroot?.let { install ->
                runCatching {
                    ChrootSetup.asUser(appContext, install,
                        "command -v pkill >/dev/null 2>&1 && pkill -u \$(id -u) -f 'dbus-launch --exit-with-session'; true", timeoutMs = 20_000L)
                }
            }
            refreshNow(force = true)
            report(L.x11.desktopManager.desktopStopped)
        } finally {
            stopRequested = false
        }
    }

    // ---------------- optional: Android's child process limit ----------------

    /**
     * Turns off Android 12+'s limit on processes started by apps (it kills them past ~32 in total,
     * and a desktop starts many), through the terminal's adb connected to this phone.
     */
    fun disableChildProcessLimit(serial: String) = runTask(Task.CHILD_LIMIT) {
        val inner = "/system/bin/device_config set_sync_disabled_for_tests persistent; " +
            "/system/bin/device_config put activity_manager max_phantom_processes 2147483647; " +
            "/system/bin/settings put global settings_enable_monitor_phantom_procs false; " +
            "echo max_phantom_processes=\$(/system/bin/device_config get activity_manager max_phantom_processes); " +
            "echo settings_enable_monitor_phantom_procs=\$(/system/bin/settings get global settings_enable_monitor_phantom_procs)"
        val install = chroot
        if (install != null) chrootTask(install, L.x11.desktopManager.changingTheLimitOverAdb, "adb -s '$serial' shell '$inner'", asRoot = false, timeoutSeconds = 60)
        else shellTask(L.x11.desktopManager.changingTheLimitOverAdb, "adb -s '$serial' shell '$inner'", 60)
    }

    // ---------------- helpers ----------------

    private fun runTask(task: Task, block: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.update { it.copy(task = task, logTask = task, log = emptyList(), progress = null, message = null, isError = false) }
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "$task failed", e)
                appendLog("✗ ${e.message ?: e.javaClass.simpleName}")
                report(e.message ?: L.x11.desktopManager.failed, isError = true)
            } finally {
                withContext(kotlinx.coroutines.NonCancellable) { runCatching { refreshNow(force = true) } }
                _state.update { it.copy(task = null, progress = null) }
            }
        }
    }

    /** Runs [command] in the terminal, streaming its output into the log; fails the task on a non-zero exit. */
    private suspend fun shellTask(progress: String, command: String, timeoutSeconds: Long) {
        _state.update { it.copy(progress = progress) }
        appendLog("$ $command")
        val result = shell(command, timeoutSeconds) { line -> if (line.isNotBlank()) appendLog(line) }
        if (result.exitCode != 0) {
            report(
                when {
                    ranOutOfSpace() -> StorageSpace.outOfSpaceMessage()
                    aptLockHeld() -> L.x11.desktopManager.anotherPackageOperationIsRunningAnd
                    else -> L.x11.desktopManager.failedExitExitcodeCheckTheLog(result.exitCode)
                }, isError = true
            )
        } else {
            appendLog("✓ Done")
        }
    }

    /** [shellTask] in the Ubuntu chroot: [command] as root (apt) or as the chroot's user. */
    private suspend fun chrootTask(install: ChrootInstall, progress: String, command: String, asRoot: Boolean, timeoutSeconds: Long) {
        _state.update { it.copy(progress = progress) }
        appendLog("$ $command   (in the Ubuntu chroot${if (asRoot) ", as root" else ""})")
        val onLine: (String) -> Unit = { line -> if (line.isNotBlank()) appendLog(line) }
        val wrapped = "( $command ) < /dev/null 2>&1"
        val r = if (asRoot) ChrootSetup.asRoot(appContext, install, wrapped, timeoutMs = timeoutSeconds * 1000, onLine = onLine)
        else ChrootSetup.asUser(appContext, install, wrapped, timeoutMs = timeoutSeconds * 1000, onLine = onLine)
        if (!r.ok) report(
            when {
                ranOutOfSpace() -> StorageSpace.outOfSpaceMessage()
                aptLockHeld() -> L.x11.desktopManager.anotherPackageOperationIsRunningAnd
                else -> L.x11.desktopManager.failedExitExitcodeCheckTheLog2(r.exitCode)
            }, isError = true
        )
        else appendLog("✓ Done")
    }

    /** The step's output says the storage is full (apt checks free space itself before it downloads). */
    private fun ranOutOfSpace() = _state.value.log.takeLast(40).any(StorageSpace::isOutOfSpaceLine)

    /** The step's output says another apt/dpkg operation holds the frontend lock — the common exit 100 while a
     *  terminal's `pkg upgrade` or another installer in the app is still running. */
    private fun aptLockHeld() = _state.value.log.takeLast(60).any {
        "Could not get lock" in it || "Unable to acquire the dpkg frontend lock" in it
    }

    private suspend fun shell(command: String, timeoutSeconds: Long, onLine: ((String) -> Unit)? = null): LocalCommandResult =
        LocalEnvironmentManager.executeCommand(
            "( $command ) < /dev/null", appContext, timeoutSeconds = timeoutSeconds,
            customEnv = mapOf("DEBIAN_FRONTEND" to "noninteractive"), onOutputLine = onLine
        )

    private fun appendLog(line: String) =
        _state.update { it.copy(log = (it.log + line).takeLast(400)) }

    private fun userAgent() = "AiShub/${BuildConfig.VERSION_NAME}"

    /**
     * The companion .deb of the fork's release (its file name carries the version). Read from github.com's asset
     * list: api.github.com allows an unauthenticated client only 60 requests an hour per IP, and a phone's mobile
     * network shares one with everyone else on it — the API answers 403 exactly when the person needs the package.
     */
    private suspend fun latestForkDebUrl(): String {
        val assets = try {
            GitHubWeb.releaseAssets(FORK_REPO, FORK_TAG)
        } catch (e: GitHubPageException) {
            throw IllegalStateException(L.x11.desktopManager.couldNotReadTheLatestRelease(e.code))
        }
        if (assets.isEmpty()) throw IllegalStateException(L.x11.desktopManager.theLatestReleaseHasNoFiles)
        return assets.firstOrNull { u -> u.substringAfterLast('/').let { n -> n.startsWith(COMPANION_AISHUB) && n.endsWith("-all.deb") } }
            ?: throw IllegalStateException(L.x11.desktopManager.theLatestReleaseHasNoName(COMPANION_AISHUB))
    }

    private suspend fun download(url: String, target: File, onProgress: (String) -> Unit) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", userAgent()).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException(L.x11.desktopManager.downloadFailedHttpCode(response.code))
            val body = response.body ?: throw IllegalStateException(L.x11.desktopManager.downloadFailedEmptyResponse)
            val total = body.contentLength()
            target.parentFile?.mkdirs()
            val partial = File(target.parentFile, target.name + ".part")
            body.byteStream().use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else -1
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(if (pct >= 0) "$pct%" else "${done / 1024} KB")
                        }
                    }
                }
            }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
        }
    }
}
