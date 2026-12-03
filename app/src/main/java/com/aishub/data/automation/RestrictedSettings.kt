package com.aishub.data.automation

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import com.aishub.data.adb.DeviceAccess
import kotlinx.coroutines.delay

/**
 * Android 13+ "restricted settings": an app installed from a file (browser, file manager, Telegram…) is not allowed to
 * get the Accessibility service, device admin and a few other special permissions until the user unblocks it.
 * Android only shows the unblock option (App info → ⋮ → Allow restricted settings) after the user has tried to turn one
 * of those on and seen the "Restricted setting" dialog — on Xiaomi/HyperOS phones the menu is often missing even then.
 * This tells whether the app is blocked, walks through the steps, and can unblock it in one tap through the picked
 * ADB / Shizuku / root access (Settings → ADB Connect; ADB works on the phone itself, no PC needed).
 */
object RestrictedSettings {
    private const val OP = "android:access_restricted_settings"

    enum class State {
        /** Android 12 or older, or the phone does not have the restriction. */
        NOT_APPLICABLE,
        /** Blocked; the ⋮ menu option is not shown yet (try turning a setting on first). */
        BLOCKED,
        /** Blocked; the "Restricted setting" dialog was seen, so App info → ⋮ → Allow restricted settings is there now. */
        MENU_SHOWN,
        ALLOWED
    }

    fun state(context: Context): State {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return State.NOT_APPLICABLE
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return State.NOT_APPLICABLE
        val mode = runCatching { ops.unsafeCheckOpNoThrow(OP, Process.myUid(), context.packageName) }.getOrNull()
            ?: return State.NOT_APPLICABLE
        return when (mode) {
            AppOpsManager.MODE_ERRORED -> State.BLOCKED
            AppOpsManager.MODE_IGNORED -> State.MENU_SHOWN
            else -> State.ALLOWED
        }
    }

    /** Xiaomi, Redmi, POCO (MIUI / HyperOS): their App info page is the Security app's, often without the ⋮ option. */
    val isXiaomi: Boolean
        get() = Build.MANUFACTURER.equals("Xiaomi", true) || Build.BRAND.lowercase() in setOf("xiaomi", "redmi", "poco")

    /**
     * Xiaomi's Security app: the autostart allow-list (without it HyperOS stops the service again right after the
     * user turns it on) and, on the same pages, the per-app battery saver. Falls back to the phone's App info page.
     */
    fun openAutostartSettings(context: Context) {
        val uri = packageUri(context)
        val tries = listOf(
            Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            Intent("miui.intent.action.APP_PERM_EDITOR").setPackage("com.miui.securitycenter").setData(uri),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
        )
        tries.firstOrNull { start(context, it) }
    }

    fun isBlocked(context: Context): Boolean = state(context).let { it == State.BLOCKED || it == State.MENU_SHOWN }

    private fun start(context: Context, intent: Intent): Boolean =
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)

    private fun packageUri(context: Context) = Uri.fromParts("package", context.packageName, null)

    /** The phone's own App info page for Ai'sHub (Xiaomi opens its Security app's page). */
    fun openAppInfo(context: Context) {
        start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context)))
    }

    /**
     * Android's own App info page (the one from the Settings app, which always has ⋮ → Allow restricted settings),
     * for phones whose maker swaps in a page without that menu (Xiaomi, HyperOS). Falls back to the usual page.
     */
    fun openAndroidAppInfo(context: Context) {
        val uri = packageUri(context)
        val tries = listOf(
            // without the action first: Xiaomi swaps the App info action for its Security app's page
            Intent().setClassName("com.android.settings", "com.android.settings.applications.InstalledAppDetailsTop").setData(uri),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri).setClassName("com.android.settings", "com.android.settings.applications.InstalledAppDetailsTop"),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri).setClassName("com.android.settings", "com.android.settings.applications.InstalledAppDetails"),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri).setPackage("com.android.settings"),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
        )
        tries.firstOrNull { start(context, it) }
    }

    /**
     * Opens Ai'sHub's own switch in Accessibility. Tapping it while blocked shows Android's "Restricted setting" dialog,
     * which is what makes Android add "Allow restricted settings" to the App info ⋮ menu.
     */
    fun openAccessibilitySwitch(context: Context) {
        val name = AndroidAutomation.component(context).flattenToString()
        val ok = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            start(context, Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, name))
        if (!ok) AndroidAutomation.openAccessibilitySettings(context)
    }

    /** Unblocks through ADB / Shizuku / root (the shell user may change app ops). */
    suspend fun allowViaShell(context: Context): Result<Unit> {
        DeviceAccess.notReadyMessage()?.let { return Result.failure(IllegalStateException(it)) }
        val pkg = context.packageName
        val r = DeviceAccess.shell("appops set $pkg ACCESS_RESTRICTED_SETTINGS allow")
        if (r.exitCode != 0) {
            // some Android builds only take the op by its "android:" name
            DeviceAccess.shell("appops set $pkg android:access_restricted_settings allow")
        }
        repeat(12) {
            if (!isBlocked(context)) return Result.success(Unit)
            delay(250)
        }
        return Result.failure(IllegalStateException(r.output.trim().ifBlank { "Android didn't accept the change" }))
    }
}
