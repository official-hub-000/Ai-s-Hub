package com.aishub.data.x11

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import com.aishub.data.local.LocalEnvironmentManager
import com.aishub.data.local.chroot.ChrootSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Android apps on the Linux desktop: every launcher app of the phone gets a menu entry (the "Android apps" submenu,
 * with its real icon), and the apps the user pins also go on the Desktop and in the touch profile's dock.
 *
 * Opening one runs ~/.local/bin/aishub-android-open, which drops a small request file (the package name) into a folder
 * AiShub watches while the desktop runs: in AiShub's environment $PREFIX/tmp/aishub-launch, in the Ubuntu chroot the X
 * server's socket folder that is shared into it (/tmp/.X11-unix there). AiShub then starts the app through Android's
 * normal API. Linux programs get no Android permissions this way; they can only ask for a launcher app to open.
 */
object AndroidAppsBridge {
    private const val TAG = "AndroidAppsBridge"
    private const val PREFS = "x11_desktop"
    private const val KEY_PINNED = "android_dock"
    private const val KEY_MENU = "android_menu"
    const val MAX_PINNED = 8
    private const val REQUEST_PREFIX = ".aishub-launch-"
    private const val ICON_PX = 96

    data class App(val pkg: String, val label: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watcher: Job? = null
    private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
    private val webAddress = Regex("https://[A-Za-z0-9.-]+(/[A-Za-z0-9./?=_:#&%~+,;@-]*)?")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The phone's launcher apps (not AiShub itself or its Termux:X11), by name. */
    fun launcherApps(context: Context): List<App> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
            .asSequence()
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { (pkg, _) -> pkg != context.packageName && pkg != X11DesktopManager.X11_PACKAGE }
            .distinctBy { it.first }
            .map { App(it.first, it.second.replace('\n', ' ').trim().ifEmpty { it.first }) }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    fun pinned(context: Context): List<String> =
        prefs(context).getString(KEY_PINNED, "").orEmpty().split(',').filter { it.isNotBlank() }

    fun setPinned(context: Context, packages: List<String>) {
        prefs(context).edit().putString(KEY_PINNED, packages.distinct().take(MAX_PINNED).joinToString(",")).apply()
    }

    fun menuEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_MENU, true)
    fun setMenuEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_MENU, on).apply()

    private fun safeName(pkg: String) = pkg.replace(Regex("[^A-Za-z0-9_.-]"), "_")

    /** Where the launcher of [chroot] (or AiShub's environment) drops its requests, as the app sees it. */
    private fun termuxLaunchDir(context: Context) = File(LocalEnvironmentManager.getTmpDir(context), "aishub-launch")
    private fun chrootLaunchDir(context: Context) = File(context.filesDir, "x11/tmp/.X11-unix")

    /**
     * Writes the menu entries, icons, Desktop shortcuts and the launcher into the desktop user's home; the number of
     * apps in the menu.
     */
    suspend fun sync(context: Context): Int = withContext(Dispatchers.IO) {
        val install = ChrootSetup.install()
        val pm = context.packageManager
        val apps = launcherApps(context)
        val pinned = pinned(context).filter { p -> apps.any { it.pkg == p } }
        val menu = menuEnabled(context)
        val listed = if (menu) apps else apps.filter { it.pkg in pinned }

        // relative path in the home folder -> contents (executable or not)
        val files = LinkedHashMap<String, Pair<ByteArray, Boolean>>()
        val sh = if (install == null) File(LocalEnvironmentManager.getBinDir(context), "sh").absolutePath else "/bin/sh"
        val dir = if (install == null) termuxLaunchDir(context).absolutePath.also { termuxLaunchDir(context).mkdirs() } else "/tmp/.X11-unix"
        files[".local/bin/aishub-android-open"] = (
            "#!$sh\n" +
                "# Ai'sHub: opens an Android app from the Linux desktop (Ai'sHub picks the request up and starts the app)\n" +
                "[ -n \"\${1:-}\" ] || exit 2\n" +
                "f='$dir'/$REQUEST_PREFIX\$\$-\$(date +%s)\n" +
                "printf '%s\\n' \"\$1\" > \"\$f.part\" && mv -f \"\$f.part\" \"\$f\"\n"
            ).toByteArray() to true

        for (app in listed) {
            val safe = safeName(app.pkg)
            val icon = runCatching {
                val drawable = pm.getApplicationIcon(app.pkg)
                ByteArrayOutputStream().use { out ->
                    drawable.toBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.toByteArray()
                }
            }.getOrNull()
            if (icon != null) files[".local/share/icons/aishub-android/$safe.png"] = icon to false
            val entry = buildString {
                append("[Desktop Entry]\nVersion=1.0\nType=Application\n")
                append("Name=${app.label}\n")
                append("Comment=Android app (${app.pkg})\n")
                append("Exec=@HOME@/.local/bin/aishub-android-open ${app.pkg}\n")
                append("Icon=").append(if (icon != null) "@HOME@/.local/share/icons/aishub-android/$safe.png" else "android").append('\n')
                append("Terminal=false\nStartupNotify=false\n")
                append(if (menu) "Categories=X-AiShub-Android;\n" else "NoDisplay=true\n")
            }.toByteArray()
            files[".local/share/applications/aishub-android/$safe.desktop"] = entry to false
            if (app.pkg in pinned) files["Desktop/aishub-android-$safe.desktop"] = entry to true
        }
        files[".local/share/applications/aishub-android/pinned.list"] =
            pinned.joinToString("") { safeName(it) + "\n" }.toByteArray() to false
        files[".config/menus/applications-merged/aishub-android.menu"] = """
            <!DOCTYPE Menu PUBLIC "-//freedesktop//DTD Menu 1.0//EN" "http://www.freedesktop.org/standards/menu-spec/1.0/menu.dtd">
            <Menu>
              <Name>Applications</Name>
              <Menu>
                <Name>Android apps</Name>
                <Directory>aishub-android.directory</Directory>
                <Include><Category>X-AiShub-Android</Category></Include>
              </Menu>
            </Menu>
        """.trimIndent().plus("\n").toByteArray() to false
        files[".local/share/desktop-directories/aishub-android.directory"] =
            "[Desktop Entry]\nType=Directory\nName=Android apps\nIcon=android-sdk\n".toByteArray() to false

        if (install == null) {
            val home = LocalEnvironmentManager.getHomeDir(context)
            File(home, ".local/share/applications/aishub-android").deleteRecursively()
            File(home, ".local/share/icons/aishub-android").deleteRecursively()
            File(home, "Desktop").listFiles { f -> f.name.startsWith("aishub-android-") }?.forEach { it.delete() }
            for ((path, value) in files) {
                val target = File(home, path)
                target.parentFile?.mkdirs()
                val bytes = if (path.endsWith(".desktop")) value.first.toString(Charsets.UTF_8)
                    .replace("@HOME@", home.absolutePath).toByteArray() else value.first
                target.writeBytes(bytes)
                if (value.second) target.setExecutable(true, false)
            }
        } else {
            val tar = ByteArrayOutputStream()
            TarArchiveOutputStream(tar).use { out ->
                out.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                for ((path, value) in files) {
                    val entry = TarArchiveEntry(path)
                    entry.size = value.first.size.toLong()
                    entry.mode = if (value.second) "100755".toInt(8) else "100644".toInt(8)
                    out.putArchiveEntry(entry)
                    out.write(value.first)
                    out.closeArchiveEntry()
                }
                out.finish()
            }
            val r = ChrootSetup.asUser(context, install,
                "rm -rf ~/.local/share/applications/aishub-android ~/.local/share/icons/aishub-android; " +
                    "rm -f ~/Desktop/aishub-android-*.desktop; " +
                    "tar -xf - -C ~ --no-same-owner || exit 1; " +
                    "sed -i \"s#@HOME@#\$HOME#g\" ~/.local/share/applications/aishub-android/*.desktop ~/Desktop/aishub-android-*.desktop 2>/dev/null; true",
                stdin = tar.toByteArray(), timeoutMs = 120_000L)
            if (!r.ok) throw IllegalStateException("Could not add the Android apps in the Ubuntu chroot: ${r.message()}")
        }
        if (X11DesktopManager.state.value.running) ensureWatching(context)
        listed.size
    }

    /** Watches for launch requests while the desktop runs (and a little after it stopped). */
    fun ensureWatching(context: Context) {
        if (watcher?.isActive == true) return
        val ctx = context.applicationContext
        watcher = scope.launch {
            var idle = 0
            while (isActive) {
                for (dir in listOf(termuxLaunchDir(ctx), chrootLaunchDir(ctx))) {
                    dir.listFiles { f -> f.name.startsWith(REQUEST_PREFIX) && !f.name.endsWith(".part") }?.forEach { f ->
                        val pkg = runCatching { f.readText().trim() }.getOrNull()
                        runCatching { f.delete() }
                        if (pkg != null) open(ctx, pkg)
                    }
                }
                idle = if (X11DesktopManager.state.value.running) 0 else idle + 1
                if (idle > 45) break
                delay(700)
            }
        }
    }

    /** Opens the launcher app [pkg], or the https address [pkg] in the phone's browser (a request from the desktop). */
    private suspend fun open(context: Context, pkg: String) {
        val intent = when {
            // a web app that opens on the phone (cloud gaming): https addresses only
            webAddress.matches(pkg) -> Intent(Intent.ACTION_VIEW, android.net.Uri.parse(pkg)).addCategory(Intent.CATEGORY_BROWSABLE)
            packageName.matches(pkg) -> context.packageManager.getLaunchIntentForPackage(pkg) ?: return
            else -> return
        }
        withContext(Dispatchers.Main) {
            runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Log.w(TAG, "Could not open $pkg: ${it.message}") }
        }
    }
}
