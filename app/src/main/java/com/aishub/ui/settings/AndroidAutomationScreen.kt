package com.aishub.ui.settings

import com.aishub.ui.components.bouncyVerticalScroll
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aishub.data.adb.AdbConnectManager
import com.aishub.data.adb.DeviceAccess
import com.aishub.data.adb.RootShell
import com.aishub.data.adb.ShizukuShell
import com.aishub.data.automation.AndroidAutomation
import com.aishub.data.automation.RestrictedSettings
import com.aishub.data.service.AiShubService
import com.aishub.theme.QuotaGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.aishub.i18n.L

/**
 * Android Automation has no on/off switch: it is "on" once the user grants the Accessibility service here,
 * and the android_automation_mcp server refuses to connect until then.
 */
@Composable
fun AndroidAutomationScreen(cardBg: Color, cardBorder: BorderStroke, onOpenAdbConnect: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { AdbConnectManager.init(context); DeviceAccess.init(context); AdbConnectManager.refresh() }
    val adb by AdbConnectManager.state.collectAsState()
    val accessMode by DeviceAccess.mode.collectAsState()
    val shizuku by ShizukuShell.status.collectAsState()
    val root by RootShell.state.collectAsState()

    var running by remember { mutableStateOf(AndroidAutomation.isServiceRunning()) }
    var enabledInSettings by remember { mutableStateOf(AndroidAutomation.isServiceEnabledInSettings(context)) }
    var keepAlive by remember { mutableStateOf(AndroidAutomation.keepAlive(context)) }
    val pm = remember { context.getSystemService(android.os.PowerManager::class.java) }
    var batteryAllowed by remember { mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) == true) }
    LaunchedEffect(Unit) {
        while (true) {
            running = AndroidAutomation.isServiceRunning()
            enabledInSettings = AndroidAutomation.isServiceEnabledInSettings(context)
            batteryAllowed = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
            delay(1000)
        }
    }
    var enablingViaAdb by remember { mutableStateOf(false) }
    var adbError by remember { mutableStateOf<String?>(null) }
    val adbDevice = adb.connectedDevice
    LaunchedEffect(Unit) {
        while (true) {
            ShizukuShell.refresh()
            delay(2000)
        }
    }
    // the picked way in (Settings → ADB Connect) is usable now; ADB may also connect by itself when it's needed
    val accessReady = when (accessMode) {
        DeviceAccess.Mode.ADB -> adbDevice != null
        DeviceAccess.Mode.SHIZUKU -> shizuku.ready
        DeviceAccess.Mode.ROOT -> root.check == RootShell.Check.GRANTED
    }
    val accessDetail = when (accessMode) {
        DeviceAccess.Mode.ADB -> adbDevice?.serial
        DeviceAccess.Mode.SHIZUKU -> if (shizuku.ready) "as ${shizuku.userLabel}" else null
        DeviceAccess.Mode.ROOT -> if (accessReady) "su" else null
    }

    Column(
        Modifier.fillMaxSize().bouncyVerticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Android 13+ blocks the Accessibility switch for apps installed from a file until it is unblocked
        RestrictedSettingsCard(onOpenAdbConnect = onOpenAdbConnect)

        // Status
        val (tint, title, subtitle) = when {
            running -> Triple(QuotaGreen, L.common.allowed, L.settings.androidAutomation.agentsWithTheAndroidAutomationMcp)
            enabledInSettings -> Triple(Amber, L.settings.androidAutomation.notRunning, L.settings.androidAutomation.theServiceIsOnButAndroid)
            else -> Triple(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), L.settings.androidAutomation.notAllowed, L.settings.androidAutomation.grantThePermissionsBelowToUse)
        }
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.TouchApp, null, tint = tint, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                }
            }
        }

        // Keeps the service on: Android turns it off by itself (battery saver, Security app) right after the user
        // turns it on — the watchdog in AiShubService puts it back while this is on and shell access is ready
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(L.settings.androidAutomation.keepAliveTitle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(L.settings.androidAutomation.keepAliveAbout, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = keepAlive,
                    onCheckedChange = {
                        keepAlive = it
                        AndroidAutomation.setKeepAlive(context, it)
                    }
                )
            }
        }

        // Battery optimization is what stops the service minutes after it was turned on
        if (!batteryAllowed) {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Amber.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.BatteryFull, null, tint = Amber, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L.settings.androidAutomation.batteryTitle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(L.settings.androidAutomation.batteryAbout, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                    Spacer(Modifier.width(10.dp))
                    OutlinedButton(onClick = { AiShubService.requestDisableBatteryOptimizations(context) }) {
                        Text(L.settings.androidAutomation.batteryAllow, fontSize = 12.sp)
                    }
                }
            }
        } else {
            Text(
                L.settings.androidAutomation.batteryAllowed,
                fontSize = 11.5.sp, color = QuotaGreen,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        // Xiaomi's Security app kills the service again unless the app is allow-listed there
        if (RestrictedSettings.isXiaomi) {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Amber.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Security, null, tint = Amber, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L.settings.androidAutomation.xiaomiAutostartTitle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(L.settings.androidAutomation.xiaomiAutostartAbout, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                    Spacer(Modifier.width(10.dp))
                    OutlinedButton(onClick = { RestrictedSettings.openAutostartSettings(context) }) {
                        Text(L.settings.androidAutomation.xiaomiOpenSecurity, fontSize = 12.sp)
                    }
                }
            }
        }

        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.error.copy(alpha = 0.08f)) {
            Row(Modifier.padding(14.dp)) {
                Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    L.settings.androidAutomation.thisGivesAiAgentsFullControl,
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                )
            }
        }

        // 1. Accessibility service (required)
        StepCard(1, L.settings.androidAutomation.accessibilityService, if (running) L.common.allowed else L.common.required, cardBg, cardBorder, badgeColor = if (running) QuotaGreen else Amber) {
            Hint(L.settings.androidAutomation.readsTheScreenTapsSwipesTypes)
            CheckRow(L.settings.androidAutomation.aishubAndroidAutomation, running)
            if (!running) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { AndroidAutomation.openAccessibilitySettings(context) }) { Text(L.settings.androidAutomation.openAccessibility) }
                    if (accessReady) OutlinedButton(
                        enabled = !enablingViaAdb,
                        onClick = {
                            enablingViaAdb = true; adbError = null
                            scope.launch {
                                AndroidAutomation.enableViaShell(context).onFailure { adbError = it.message }
                                enablingViaAdb = false
                            }
                        }
                    ) { Text(if (enablingViaAdb) L.settings.androidAutomation.turningOn else L.settings.androidAutomation.turnOnWithLabel(accessMode.label)) }
                }
                adbError?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                Surface(shape = RoundedCornerShape(10.dp), color = Amber.copy(alpha = 0.1f)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(L.settings.androidAutomation.switchGreyedOutOrRestrictedSetting, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            L.settings.androidAutomation.android13BlocksThisForApps,
                            fontSize = 12.sp
                        )
                        // the ⋮ option only appears after Android has shown its "Restricted setting" dialog once: try the switch
                        // first; Xiaomi's own App info page often lacks the option, so Android's page is offered too
                        TextButton(contentPadding = PaddingValues(0.dp), onClick = {
                            com.aishub.data.automation.RestrictedSettings.openAccessibilitySwitch(context)
                        }) { Text(L.settings.androidAutomation.restrictedStep1) }
                        TextButton(contentPadding = PaddingValues(0.dp), onClick = {
                            if (com.aishub.data.automation.RestrictedSettings.isXiaomi) com.aishub.data.automation.RestrictedSettings.openAndroidAppInfo(context)
                            else com.aishub.data.automation.RestrictedSettings.openAppInfo(context)
                        }) { Text(L.settings.androidAutomation.restrictedStep2) }
                        TextButton(contentPadding = PaddingValues(0.dp), onClick = {
                            if (com.aishub.data.automation.RestrictedSettings.isXiaomi) com.aishub.data.automation.RestrictedSettings.openAppInfo(context)
                            else com.aishub.data.automation.RestrictedSettings.openAndroidAppInfo(context)
                        }) { Text(L.settings.androidAutomation.restrictedOtherAppInfo) }
                        Text(L.settings.androidAutomation.restrictedNoOption, fontSize = 12.sp)
                        if (!accessReady) TextButton(contentPadding = PaddingValues(0.dp), onClick = onOpenAdbConnect) {
                            Text(L.settings.androidAutomation.restrictedAdb)
                        }
                    }
                }
            } else {
                OutlinedButton(onClick = {
                    // the watchdog would turn the service right back on: give the user a minute to do the off/on dance
                    AndroidAutomation.pauseKeepAlive(60_000)
                    AndroidAutomation.openAccessibilitySettings(context)
                }) { Text(L.settings.androidAutomation.turnOffInAccessibility) }
            }
        }

        // 2. Screenshots come with the service on Android 11+
        val screenshots = AndroidAutomation.canTakeScreenshots()
        StepCard(2, L.settings.androidAutomation.screenshots, if (screenshots && running) L.common.allowed else null, cardBg, cardBorder) {
            Hint(
                if (screenshots) L.settings.androidAutomation.includedWithTheAccessibilityServiceApps
                else L.settings.androidAutomation.android10AndOlderCantTake
            )
        }

        // 3. Shell access (optional): ADB, Shizuku or root, picked in ADB Connect
        StepCard(3, L.settings.androidAutomation.shellAccessOptional, if (accessReady) L.common.ready else L.common.optional, cardBg, cardBorder,
            badgeColor = if (accessReady) QuotaGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)) {
            Hint(L.settings.androidAutomation.addsWhatAccessibilityCantDoPressing)
            CheckRow("${accessMode.label} ready", accessReady)
            accessDetail?.let { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
            if (!accessReady) OutlinedButton(onClick = onOpenAdbConnect) { Text(L.settings.androidAutomation.openAdbConnect) }
        }

        // Next step
        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(L.settings.androidAutomation.thenAddTheMcp, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                Hint(L.settings.androidAutomation.inSettingsMcpServersAntigravityOr)
                Text(AndroidAutomation.tools().let { t -> (0 until t.length()).joinToString(" · ") { t.getJSONObject(it).getString("name").removePrefix("android_") } },
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
            }
        }
    }
}
