package com.aishub.data.x11

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * "Turn off" from inside the desktop: Termux:X11's Exit key (Ai'sHub's build) and the desktop's own "Turn off desktop"
 * launcher send `<app id>.action.X11_STOP_DESKTOP`. Not exported: only Ai'sHub's own UID (Termux:X11 shares it, and the
 * terminal runs as it) can send it.
 */
class X11StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != context.packageName + ACTION_SUFFIX) return
        X11DesktopManager.init(context)
        X11DesktopManager.stop(context.applicationContext)
    }

    companion object {
        const val ACTION_SUFFIX = ".action.X11_STOP_DESKTOP"
    }
}
