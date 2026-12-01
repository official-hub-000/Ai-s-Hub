package com.aishub.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aishub.data.adb.DeviceAccess
import com.aishub.data.automation.RestrictedSettings
import com.aishub.i18n.L
import com.aishub.ui.components.AnimatedIcon
import com.aishub.ui.components.AppToastHelper
import com.aishub.ui.components.ChatToastType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Whether Android is blocking Ai'sHub's restricted settings right now (re-checked every 1.5 s while shown). */
@Composable
fun rememberRestrictedSettingsBlocked(): Boolean {
    val context = LocalContext.current
    var blocked by remember { mutableStateOf(RestrictedSettings.isBlocked(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            blocked = RestrictedSettings.isBlocked(context)
            delay(1500)
        }
    }
    return blocked
}

/**
 * Shown while Android blocks Ai'sHub's restricted settings (Android 13+, app installed from a file): what is blocked,
 * a one-tap fix through ADB / Shizuku / root, and the steps by hand (try the switch → App info → ⋮ → Allow restricted
 * settings), with Android's own App info page for phones whose App info has no such menu (Xiaomi / HyperOS).
 * Nothing is shown once it is unblocked.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RestrictedSettingsCard(onOpenAdbConnect: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(RestrictedSettings.state(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            state = RestrictedSettings.state(context)
            delay(1500)
        }
    }
    if (state != RestrictedSettings.State.BLOCKED && state != RestrictedSettings.State.MENU_SHOWN) return
    val mode by DeviceAccess.mode.collectAsState()
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val red = MaterialTheme.colorScheme.error
    val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = red.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, red.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedIcon(Icons.Outlined.GppMaybe, null, tint = red, modifier = Modifier.size(24.dp), seed = "restricted")
                Spacer(Modifier.width(10.dp))
                Text(L.settings.restricted.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            }
            Text(L.settings.restricted.about, fontSize = 12.5.sp, lineHeight = 17.sp, color = muted)

            // the quick fix
            Text(L.settings.restricted.quickFix, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(L.settings.restricted.quickFixAbout, fontSize = 12.sp, lineHeight = 16.sp, color = muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    enabled = !working,
                    colors = ButtonDefaults.buttonColors(containerColor = red, contentColor = Color.White),
                    onClick = {
                        working = true; error = null
                        scope.launch {
                            RestrictedSettings.allowViaShell(context)
                                .onSuccess {
                                    AppToastHelper.showToast(L.settings.restricted.unblocked, ChatToastType.SUCCESS)
                                    state = RestrictedSettings.state(context)
                                }
                                .onFailure { error = it.message }
                            working = false
                        }
                    }
                ) { Text(if (working) L.settings.restricted.unblocking else L.settings.restricted.unblockWith(mode.label)) }
                if (onOpenAdbConnect != null) OutlinedButton(onClick = onOpenAdbConnect) { Text(L.settings.restricted.setUpAdb) }
            }
            error?.let { Text(it, fontSize = 12.sp, color = red) }

            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))

            // by hand
            Text(L.settings.restricted.byHand, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Step(1, if (state == RestrictedSettings.State.MENU_SHOWN) L.settings.restricted.step1Done else L.settings.restricted.step1, done = state == RestrictedSettings.State.MENU_SHOWN) {
                OutlinedButton(onClick = { RestrictedSettings.openAccessibilitySwitch(context) }) { Text(L.settings.restricted.tryTheSwitch) }
            }
            Step(2, L.settings.restricted.step2) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { RestrictedSettings.openAppInfo(context) }) { Text(L.settings.restricted.openAppInfo) }
                    OutlinedButton(onClick = { RestrictedSettings.openAndroidAppInfo(context) }) { Text(L.settings.restricted.openAndroidAppInfo) }
                }
            }
            Step(3, L.settings.restricted.step3) {}
            Text(L.settings.restricted.xiaomiNote, fontSize = 11.5.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
        }
    }
}

@Composable
private fun Step(n: Int, text: String, done: Boolean = false, actions: @Composable () -> Unit) {
    Row {
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .background(if (done) Color(0xFF22C55E).copy(alpha = 0.2f) else MaterialTheme.colorScheme.error.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Text(if (done) "✓" else "$n", fontSize = 11.sp, fontWeight = FontWeight.Bold,
                color = if (done) Color(0xFF22C55E) else MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text, fontSize = 12.5.sp, lineHeight = 17.sp)
            actions()
        }
    }
}
