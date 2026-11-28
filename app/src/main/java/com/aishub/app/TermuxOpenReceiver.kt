package com.aishub.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aishub.data.receiver.TermuxOpenReceiver as CoreOpenReceiver

/**
 * Direct com.aishub.app.TermuxOpenReceiver implementation for shell scripts
 * (e.g., xdg-open, termux-open) targeting explicit component com.aishub.app.TermuxOpenReceiver.
 */
class TermuxOpenReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        CoreOpenReceiver.handleOpen(context, intent)
    }
}
