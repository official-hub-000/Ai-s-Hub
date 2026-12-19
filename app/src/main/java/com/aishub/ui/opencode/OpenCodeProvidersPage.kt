package com.aishub.ui.opencode

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aishub.data.agent.opencode.OpenCodeAuth
import com.aishub.data.agent.opencode.OpenCodeChatBackend
import com.aishub.data.preferences.AuthPreferences
import com.aishub.ui.claude.ClaudeCard
import com.aishub.ui.components.AppToastHelper
import com.aishub.ui.components.ChatToastType
import com.aishub.ui.components.OpenCodeAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.aishub.i18n.L
import com.aishub.ui.components.mergedIntoRow
import com.aishub.ui.components.toggleRowSemantics
import com.aishub.ui.components.RobotSwitch

/** Subscriptions people sign in with most, shown as quick tiles (id → tile title and hint). */
private val QUICK get() = listOf(
    Triple("openai", "ChatGPT / OpenAI", L.opencode.providers.chatgptPlusProOrAnApi),
    Triple("github-copilot", L.opencode.providers.githubCopilot, L.opencode.providers.yourCopilotSubscription),
    Triple("xai", "SuperGrok / xAI", L.opencode.providers.grokSubscriptionOrApiKey),
    Triple("opencode", L.opencode.providers.opencodeZen, L.opencode.providers.opencodeConsoleAccount),
    Triple("opencode-go", L.opencode.providers.opencodeGo, L.opencode.providers.opencodesPlanKey),
    Triple("openrouter", "OpenRouter", L.opencode.providers.hundredsOfModelsKey),
    Triple("anthropic", L.opencode.providers.anthropicApi, L.opencode.providers.claudeModelsKey)
)

/** Providers with a free tier: id → (name, what is free, page that makes a free key). Shown only when OpenCode knows the id. */
private val FREE get() = listOf(
    Triple("openrouter", "OpenRouter", L.opencode.providers.freeOpenrouter) to "https://openrouter.ai/settings/keys",
    Triple("google", "Google Gemini", L.opencode.providers.freeGoogle) to "https://aistudio.google.com/apikey",
    Triple("groq", "Groq", L.opencode.providers.freeGroq) to "https://console.groq.com/keys",
    Triple("cerebras", "Cerebras", L.opencode.providers.freeCerebras) to "https://cloud.cerebras.ai/platform",
    Triple("nvidia", "NVIDIA", L.opencode.providers.freeNvidia) to "https://build.nvidia.com/settings/api-keys",
    Triple("ollama-cloud", "Ollama Cloud", L.opencode.providers.freeOllamaCloud) to "https://ollama.com/settings/keys",
    Triple("zai", "Z.AI", L.opencode.providers.freeZai) to "https://z.ai/manage-apikey/apikey-list",
    Triple("alibaba", "Alibaba Qwen", L.opencode.providers.freeAlibaba) to "https://modelstudio.console.alibabacloud.com",
    Triple("scaleway", "Scaleway", L.opencode.providers.freeScaleway) to "https://console.scaleway.com/iam/api-keys",
    Triple("requesty", "Requesty", L.opencode.providers.freeRequesty) to "https://app.requesty.ai/api-keys",
    Triple("sambanova", "SambaNova", L.opencode.providers.freeSambanova) to "https://cloud.sambanova.ai/apis",
    Triple("siliconflow", "SiliconFlow", L.opencode.providers.freeSiliconflow) to "https://cloud.siliconflow.com/account/ak",
    Triple("modelscope", "ModelScope", L.opencode.providers.freeModelscope) to "https://modelscope.cn/my/myaccesstoken",
    Triple("orcarouter", "OrcaRouter", L.opencode.providers.freeOrcarouter) to "https://www.orcarouter.ai",
    Triple("runcrate", "Runcrate", L.opencode.providers.freeRuncrate) to "https://www.runcrate.ai/inference/free",
    Triple("cheapllm", "cheapllm.shop", L.opencode.providers.freeCheapllm) to "https://cheapllm.shop/signup",
    Triple("github-models", "GitHub Models", L.opencode.providers.freeGithubModels) to "https://github.com/settings/personal-access-tokens/new",
    Triple("huggingface", "Hugging Face", L.opencode.providers.freeHuggingface) to "https://huggingface.co/settings/tokens",
    // its free Experiment plan left the free lists in November 2026: last
    Triple("mistral", "Mistral", L.opencode.providers.freeMistral) to "https://console.mistral.ai/api-keys"
)

private fun toast(msg: String, ok: Boolean = true) = AppToastHelper.showToast(msg, if (ok) ChatToastType.SUCCESS else ChatToastType.ERROR)

private fun methodIcon(m: OpenCodeAuth.Method): ImageVector = when {
    m.isKey -> Icons.Outlined.Key
    m.isExternal -> Icons.Outlined.Link
    m.looksLikeDeviceCode -> Icons.Outlined.Devices
    else -> Icons.Outlined.OpenInBrowser
}

private fun methodHint(m: OpenCodeAuth.Method, remote: Boolean): String = when {
    m.isKey -> L.opencode.providers.pasteTheProvidersApiKeyValue((m.envNames.firstOrNull()?.let { L.opencode.providers.orSetValueOnTheServer(it) } ?: ""))
    m.isExternal -> L.opencode.providers.usesCredentialsAlreadySetUpOn
    m.looksLikeDeviceCode -> L.opencode.providers.enterAShortCodeOnThe
    remote -> L.opencode.providers.signInInYourBrowserThen
    else -> L.opencode.providers.signInInYourBrowserOn
}

/** Settings → OpenCode → Providers: connected accounts, quick tiles, every provider, and signing in. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OpenCodeProvidersPage(backend: OpenCodeChatBackend, filter: Int, onFilter: (Int) -> Unit) {
    val freeIds = FREE.map { it.first.first }.toSet()
    // All / Free / Paid — separate the free gateways and free-tier keys from the paid ones
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(L.opencode.providers.filterAll, L.opencode.providers.filterFree, L.opencode.providers.filterPaid).forEachIndexed { i, label ->
            val on = filter == i
            Text(
                label,
                fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                color = if (on) OpenCodeAccent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (on) OpenCodeAccent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                    .clickable { onFilter(i) }
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }
    }
    val scope = rememberCoroutineScope()
    val models by backend.availableModels.collectAsState()
    var integrations by remember { mutableStateOf<List<OpenCodeAuth.Integration>>(emptyList()) }
    var credentials by remember { mutableStateOf<List<OpenCodeAuth.Credential>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var signingIn by remember { mutableStateOf<OpenCodeAuth.Integration?>(null) }
    var showAll by remember { mutableStateOf(false) }

    suspend fun reload() {
        loading = true
        backend.client.integrations().onSuccess { integrations = it; error = null }.onFailure { error = it.message }
        backend.client.credentials().onSuccess { credentials = it }
        loading = false
    }
    LaunchedEffect(Unit) { reload() }
    val byId = integrations.associateBy { it.id }

    ClaudeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(L.opencode.providers.yourProviders, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    L.opencode.providers.signInWithASubscriptionChatgpt(models.size),
                    fontSize = 11.5.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
            if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = OpenCodeAccent)
            else IconButton(onClick = { scope.launch { reload() } }) { Icon(Icons.Outlined.Refresh, L.common.refresh) }
        }
        error?.let { Text(it, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }

        val connected = integrations.filter { it.connected }
        if (connected.isEmpty() && error == null && !loading) {
            Text(L.opencode.providers.nothingConnectedYetOpencodesFreeModels, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 8.dp))
        }
        connected.filter { integ -> filter == 0 || (filter == 1) == (integ.id in freeIds) }.forEach { integ ->
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(integ.name, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { signingIn = integ }) { Text(L.opencode.providers.addAccount, fontSize = 12.sp) }
            }
            val creds = credentials.filter { it.integrationId == integ.id }
            integ.connections.forEach { conn ->
                val cred = creds.firstOrNull { it.id == conn.id }
                val active = cred?.active ?: (integ.connections.size == 1)
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (active) Icons.Outlined.CheckCircle else Icons.AutoMirrored.Outlined.Login, null,
                        tint = if (active) OpenCodeAccent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(conn.label, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                when (cred?.type ?: conn.method) { "key" -> L.common.apiKey; "oauth" -> L.common.signedIn; else -> cred?.type ?: conn.method },
                                if (active && integ.connections.size > 1) L.opencode.providers.inUse else null
                            ).joinToString(" · "),
                            fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                        )
                    }
                    if (!active && conn.id.startsWith("cred")) {
                        TextButton(onClick = {
                            scope.launch {
                                backend.client.activateCredential(conn.id)
                                    .onSuccess { toast(L.opencode.providers.nowUsingLabel(conn.label)); backend.refreshModels() }
                                    .onFailure { toast(L.opencode.providers.couldNotSwitchMessage(it.message), ok = false) }
                                reload()
                            }
                        }) { Text(L.opencode.providers.useThis, fontSize = 12.sp) }
                    }
                    if (conn.id.startsWith("cred")) {
                        TextButton(onClick = {
                            scope.launch {
                                backend.client.removeCredential(conn.id)
                                    .onSuccess { toast("${integ.name} disconnected"); backend.refreshModels() }
                                    .onFailure { toast(L.opencode.providers.couldNotDisconnectMessage(it.message), ok = false) }
                                reload()
                            }
                        }) { Text(L.common.disconnect, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }

    if (filter != 2) NoSignUpFreeCard(backend)

    if (filter != 2) FreeKeyGatewaysCard(backend)

    if (filter != 2) FreeProvidersCard(byId) { signingIn = it }

    ModelsCard(backend, filter)

    ClaudeCard {
        Text(L.common.connect, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        val tiles = QUICK.filter { byId.containsKey(it.first) && (filter == 0 || (filter == 1) == (it.first in freeIds)) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tiles.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (id, title, hint) ->
                        val integ = byId.getValue(id)
                        com.aishub.ui.settings.McpPresetTile(
                            name = title, subtitle = hint, icon = Icons.AutoMirrored.Outlined.Login, accent = OpenCodeAccent,
                            added = integ.connected, addedLabel = L.opencode.providers.connectedTapToAddAnother,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        ) { signingIn = integ }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { showAll = true },
            enabled = integrations.isNotEmpty(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = OpenCodeAccent, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.Search, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
            Text(L.opencode.providers.allValueProviders(integrations.size.takeIf { it > 0 } ?: ""))
        }
    }

    if (showAll) {
        AllProvidersSheet(integrations.filter { it.signInMethods.isNotEmpty() }, onDismiss = { showAll = false }) {
            showAll = false
            signingIn = it
        }
    }
    signingIn?.let { integ ->
        ProviderSignInSheet(backend, integ, onDismiss = { signingIn = null }) {
            signingIn = null
            // the key is in: the chat moves to this provider's free models instead of staying on a busy keyless one
            backend.selectModelOf(integ.id)
            scope.launch { reload() }
        }
    }
}

/**
 * Every provider that has models (connected accounts, OpenCode's free models, custom endpoints), each with a switch
 * for the whole provider and, opened, a switch per model. Turned-off ones are left out of the model picker; this is
 * kept by the app only, OpenCode itself still has them.
 */
@Composable
private fun ModelsCard(backend: OpenCodeChatBackend, filter: Int) {
    val all by backend.allModels.collectAsState()
    val hiddenModels by backend.hiddenModels.collectAsState()
    val hiddenProviders by backend.hiddenProviders.collectAsState()
    if (all.isEmpty()) return
    val groups = all.groupBy { backend.providerOf(it.id) }.toList().filter { (_, ms) -> filter == 0 || (filter == 1) == ms.any { m -> m.isFree } }
        .sortedBy { (_, ms) -> ms.first().baseName.lowercase() }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val switchColors = SwitchDefaults.colors(checkedTrackColor = OpenCodeAccent)
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)

    ClaudeCard {
        Text(L.common.models, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(
            L.opencode.providers.turnProvidersOrSingleModelsOff,
            fontSize = 11.5.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
        )
        groups.forEach { (providerId, models) ->
            val providerOn = providerId !in hiddenProviders
            val onCount = models.count { it.id !in hiddenModels }
            val open = expanded[providerId] == true
            HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { expanded[providerId] = !open }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (open) Icons.Outlined.KeyboardArrowDown else Icons.AutoMirrored.Outlined.KeyboardArrowRight, null,
                    tint = dim, modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(models.first().baseName, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (providerOn) L.opencode.providers.oncountOfModelscountModelsOn(onCount, models.size) else L.opencode.providers.offModelscountModels(models.size),
                        fontSize = 10.5.sp, color = dim
                    )
                }
                RobotSwitch(checked = providerOn, onCheckedChange = { backend.setProviderEnabled(providerId, it) }, colors = switchColors)
            }
            if (open) {
                var query by remember(providerId) { mutableStateOf("") }
                Column(Modifier.padding(start = 24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { backend.setProviderModelsEnabled(providerId, true) }, enabled = providerOn) { Text(L.opencode.providers.allOn, fontSize = 12.sp) }
                        TextButton(onClick = { backend.setProviderModelsEnabled(providerId, false) }, enabled = providerOn) { Text(L.opencode.providers.allOff, fontSize = 12.sp) }
                    }
                    if (models.size > 12) {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, singleLine = true, shape = RoundedCornerShape(12.dp),
                            leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                            placeholder = { Text(L.opencode.providers.searchModelscountModels(models.size), fontSize = 13.sp) },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                        )
                    }
                    // a lazy list of its own height: a provider can have hundreds of models (OpenRouter has over 400)
                    val visible = models.filter { query.isBlank() || it.displayName.contains(query, true) || it.id.contains(query, true) }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                        items(visible, key = { it.id }) { m ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).toggleRowSemantics(m.id !in hiddenModels, { backend.setModelEnabled(m.id, it) }, enabled = providerOn), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        m.displayName, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (providerOn) 1f else 0.45f)
                                    )
                                    Text(m.id.substringAfter('/'), fontSize = 10.sp, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                RobotSwitch(
                                    checked = m.id !in hiddenModels, onCheckedChange = { backend.setModelEnabled(m.id, it) },
                                    enabled = providerOn, colors = switchColors, modifier = Modifier.mergedIntoRow()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllProvidersSheet(list: List<OpenCodeAuth.Integration>, onDismiss: () -> Unit, onPick: (OpenCodeAuth.Integration) -> Unit) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(L.opencode.providers.connectAProvider, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, shape = RoundedCornerShape(14.dp),
                leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text(L.opencode.providers.searchListcountProviders(list.size)) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            val shown = list.filter { query.isBlank() || it.name.contains(query, true) || it.id.contains(query, true) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                items(shown, key = { it.id }) { integ ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(integ) }.padding(horizontal = 8.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(integ.name, fontSize = 14.sp)
                            Text(
                                integ.signInMethods.joinToString(" · ") { m ->
                                    when { m.isKey -> "key"; m.isExternal -> L.opencode.providers.serverLogin; else -> L.opencode.providers.signIn }
                                }.let { s -> s.split(" · ").distinct().joinToString(" · ") },
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                            )
                        }
                        if (integ.connected) Text(L.opencode.providers.connected, fontSize = 11.sp, color = OpenCodeAccent)
                    }
                }
            }
        }
    }
}

/**
 * Signing in to one provider: pick the method (when it has several), answer its questions, then the key, the
 * device code, the browser (with the server-mode address step) or the server's own login.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ProviderSignInSheet(backend: OpenCodeChatBackend, integ: OpenCodeAuth.Integration, onDismiss: () -> Unit, onConnected: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val remote = AuthPreferences.currentRemoteMode
    val methods = integ.signInMethods.sortedBy { m ->
        // in server mode the device code works best; on the phone the browser sign-in is as good
        when { m.isOAuth && m.looksLikeDeviceCode -> 0; m.isOAuth -> if (remote) 2 else 0; m.isExternal -> 1; else -> 3 }
    }
    var method by remember { mutableStateOf(methods.singleOrNull()) }
    val answers = remember { mutableStateMapOf<String, String>() }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf<OpenCodeAuth.Attempt?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var pasted by remember { mutableStateOf("") }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    fun finish(msg: String) {
        toast(msg)
        attempt = null
        onConnected()
    }
    // a sign-in left open is cancelled
    DisposableEffect(Unit) {
        onDispose {
            attempt?.let { a -> backend.cancelSignIn(integ.id, a.id) }
        }
    }
    // follow the attempt until OpenCode says it is done
    LaunchedEffect(attempt?.id) {
        val a = attempt ?: return@LaunchedEffect
        while (attempt?.id == a.id) {
            delay(2_000)
            now = System.currentTimeMillis()
            when (val st = backend.client.oauthStatus(integ.id, a.id).getOrNull()) {
                is OpenCodeAuth.AttemptStatus.Complete -> { finish("${integ.name} connected"); return@LaunchedEffect }
                is OpenCodeAuth.AttemptStatus.Failed -> { failed = st.message; attempt = null; return@LaunchedEffect }
                else -> Unit
            }
            if (a.expiresAt != null && System.currentTimeMillis() > a.expiresAt) {
                failed = L.opencode.providers.theSignInExpiredStartIt
                attempt = null
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 22.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.aishub.ui.agents.AgentMark(com.aishub.domain.model.AgentKind.OPENCODE, size = 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(integ.name, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(if (integ.connected) L.opencode.providers.addAnotherAccount else L.opencode.providers.connectYourAccount, fontSize = 12.sp, color = OpenCodeAccent)
                }
            }
            Spacer(Modifier.height(14.dp))

            val m = method
            when {
                // ---- pick a method
                m == null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (methods.isEmpty()) Text(L.opencode.providers.thisProviderHasNoWayTo, fontSize = 13.sp)
                    methods.forEach { opt ->
                        Surface(
                            onClick = { method = opt; failed = null },
                            shape = RoundedCornerShape(14.dp),
                            color = com.aishub.ui.claude.claudeCardColor(),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(OpenCodeAccent.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                                    Icon(methodIcon(opt), null, tint = OpenCodeAccent, modifier = Modifier.size(19.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(OpenCodeAuth.methodTitle(opt), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(methodHint(opt, remote), fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                }

                // ---- an attempt is running
                attempt != null -> {
                    val a = attempt!!
                    val code = a.userCode
                    Text(OpenCodeAuth.methodTitle(m), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    if (code != null) {
                        Text(L.opencode.providers.enterThisCodeOnTheSign, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp), color = OpenCodeAccent.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, OpenCodeAccent.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(code, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp,
                                    modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                                IconButton(onClick = {
                                    com.aishub.data.security.SecretClipboard.copy(context, "Code", code)
                                    toast(L.opencode.providers.codeCopied)
                                }) { Icon(Icons.Outlined.ContentCopy, L.opencode.providers.copyCode, tint = OpenCodeAccent) }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    } else if (a.instructions.isNotBlank()) {
                        Text(a.instructions, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                        Spacer(Modifier.height(10.dp))
                    }
                    Button(
                        onClick = {
                            if (code != null) com.aishub.data.security.SecretClipboard.copy(context, "Code", code)
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                .onFailure { toast(L.opencode.providers.noBrowserToOpenThePage, ok = false) }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = OpenCodeAccent, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(17.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (code != null) L.opencode.providers.copyCodeOpenSignInPage else L.opencode.providers.openSignInPage)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = OpenCodeAccent)
                        Spacer(Modifier.width(8.dp))
                        val left = a.expiresAt?.let { ((it - now) / 1000).coerceAtLeast(0) }
                        Text(
                            L.opencode.providers.waitingForYouToFinishSigning((left?.let { " · ${it / 60}:${String.format("%02d", it % 60)} left" } ?: "")),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                        )
                    }
                    // the provider shows a code to paste back
                    if (a.mode == "code" || a.paste) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(pasted, { pasted = it }, label = { Text(L.opencode.providers.codeFromTheProvider) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = {
                            busy = true
                            scope.launch {
                                backend.client.completeOAuth(integ.id, a.id, pasted.trim()).onFailure { failed = it.message }
                                busy = false
                            }
                        }, enabled = pasted.isNotBlank() && !busy, shape = RoundedCornerShape(12.dp)) { Text(L.opencode.providers.submitCode) }
                    } else if (a.returnsToLoopback && remote) {
                        // server mode: the browser lands on this phone's 127.0.0.1; its address goes to the server
                        Spacer(Modifier.height(12.dp))
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(L.opencode.providers.afterYouSignIn, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(
                                    "The browser ends on a page that can't load (an address starting with http://127.0.0.1 or http://localhost). " +
                                        "That's expected with a server: copy that whole address from the address bar and paste it here.",
                                    fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(pasted, { pasted = it }, placeholder = { Text("http://127.0.0.1:…/callback?code=…") }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(onClick = {
                                    busy = true
                                    scope.launch {
                                        backend.client.forwardOAuthCallback(pasted.trim())
                                            .onSuccess { toast(L.opencode.providers.sentToTheServerFinishing) }
                                            .onFailure { failed = it.message }
                                        busy = false
                                    }
                                }, enabled = pasted.isNotBlank() && !busy, shape = RoundedCornerShape(12.dp)) { Text(L.opencode.providers.finishSignIn) }
                            }
                        }
                    }
                    failed?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                    TextButton(onClick = {
                        scope.launch { backend.client.cancelOAuth(integ.id, a.id) }
                        attempt = null
                    }) { Text(L.common.cancel) }
                }

                // ---- the chosen method: its form, then the action
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(methodIcon(m), null, tint = OpenCodeAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(OpenCodeAuth.methodTitle(m), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        if (methods.size > 1) TextButton(onClick = { method = null; failed = null }) { Text(L.opencode.providers.otherWays) }
                    }
                    Text(methodHint(m, remote), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    Spacer(Modifier.height(10.dp))
                    AuthForm(m.form, answers)
                    if (m.isKey) {
                        OutlinedTextField(
                            key, { key = it }, label = { Text(L.common.apiKey) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (integ.connections.any { it.method == "key" }) L.opencode.providers.savedByOpencodeOnTheServer(integ.name)
                            else L.opencode.providers.savedByOpencodeOnTheServer2,
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                        )
                    }
                    failed?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                    Spacer(Modifier.height(12.dp))
                    val missing = OpenCodeAuth.missing(m.form, answers)
                    Button(
                        onClick = {
                            busy = true
                            failed = null
                            scope.launch {
                                val answer = OpenCodeAuth.answer(m.form, answers)
                                when {
                                    m.isKey -> backend.client.connectKey(integ.id, key.trim(), answer)
                                        .onSuccess { finish("${integ.name} connected") }.onFailure { failed = it.message }
                                    m.isExternal -> backend.client.connectExternal(integ.id, m.id.orEmpty(), answer)
                                        .onSuccess { finish("${integ.name} connected") }.onFailure { failed = it.message }
                                    else -> backend.client.startOAuth(integ.id, m.id.orEmpty(), answer)
                                        .onSuccess { a ->
                                            attempt = a
                                            now = System.currentTimeMillis()
                                            // a device code or a browser page: open it right away (the code is copied first)
                                            a.userCode?.let { c -> com.aishub.data.security.SecretClipboard.copy(context, "Code", c) }
                                            if (a.url.isNotBlank() && a.userCode == null) {
                                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                            }
                                        }
                                        .onFailure { failed = it.message }
                                }
                                busy = false
                            }
                        },
                        enabled = !busy && missing == null && (!m.isKey || key.isNotBlank()),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = OpenCodeAccent, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        else Text(when { m.isKey -> L.common.connect; m.isExternal -> L.opencode.providers.useTheServersLogin; else -> L.opencode.providers.startSignIn })
                    }
                    if (missing != null) Text(L.opencode.providers.fillInMissing(missing), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/** A sign-in method's questions (choices as chips, typed answers as text fields); hidden ones keep their default. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthForm(form: List<OpenCodeAuth.Field>, answers: MutableMap<String, String>) {
    val visible = OpenCodeAuth.visibleFields(form, answers)
    visible.forEach { f ->
        val value = answers[f.key] ?: f.default.orEmpty()
        Text(f.title + if (f.required) "" else " (optional)", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
        f.description?.let { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)) }
        Spacer(Modifier.height(4.dp))
        if (f.options.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                f.options.forEach { (v, label, _) ->
                    FilterChip(selected = value == v, onClick = { answers[f.key] = v }, label = { Text(label) })
                }
            }
            if (f.custom) {
                OutlinedTextField(value, { answers[f.key] = it }, placeholder = { Text(f.placeholder ?: L.opencode.providers.orTypeIt) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        } else if (f.type == "boolean") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = value == "true", onClick = { answers[f.key] = "true" }, label = { Text(L.opencode.providers.yes) })
                FilterChip(selected = value == "false", onClick = { answers[f.key] = "false" }, label = { Text(L.opencode.providers.no) })
            }
        } else {
            OutlinedTextField(
                value, { answers[f.key] = it }, placeholder = { f.placeholder?.let { Text(it) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = if (f.type == "number" || f.type == "integer") KeyboardType.Number else KeyboardType.Text)
            )
        }
        Spacer(Modifier.height(10.dp))
    }
}

/**
 * Free models: OpenCode's own free models need nothing; providers with a free tier are one free key away
 * ("Get free key" opens the page that makes one, "Connect" asks for it).
 */
@Composable
private fun FreeProvidersCard(byId: Map<String, OpenCodeAuth.Integration>, onConnect: (OpenCodeAuth.Integration) -> Unit) {
    val context = LocalContext.current
    val free = FREE.filter { byId.containsKey(it.first.first) }
    ClaudeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.aishub.ui.components.AnimatedIcon(Icons.Outlined.Key, null, tint = Color(0xFF22C55E), modifier = Modifier.size(20.dp), seed = "free-providers")
            Spacer(Modifier.width(8.dp))
            Text(L.opencode.providers.freeModelsTitle, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            FreeBadge()
        }
        Text(
            L.opencode.providers.freeModelsAbout, fontSize = 11.5.sp, lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 4.dp)
        )
        if (free.isEmpty()) return@ClaudeCard
        free.forEach { (info, keyUrl) ->
            val (id, name, hint) = info
            val integ = byId.getValue(id)
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        if (integ.connected) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Outlined.CheckCircle, L.opencode.providers.connected, tint = OpenCodeAccent, modifier = Modifier.size(14.dp))
                        }
                    }
                    Text(hint, fontSize = 11.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
                }
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(keyUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Text(L.opencode.providers.getFreeKey, fontSize = 12.sp) }
                TextButton(onClick = { onConnect(integ) }) {
                    Text(if (integ.connected) L.opencode.providers.addAccount else L.common.connect, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun freeKeyHint(id: String): String = when (id) {
    "nararoute" -> L.opencode.providers.freeKeyNararoute
    "xkiro" -> L.opencode.providers.freeKeyXkiro
    "zenmux" -> L.opencode.providers.freeKeyZenmux
    "tokenrouter" -> L.opencode.providers.freeKeyTokenrouter
    "cloudflare" -> L.opencode.providers.freeKeyCloudflare
    "cohere" -> L.opencode.providers.freeKeyCohere
    "unorouter" -> L.opencode.providers.freeKeyUnorouter
    "kenari" -> L.opencode.providers.freeKeyKenari
    "tokenharbor" -> L.opencode.providers.freeKeyTokenharbor
    "bothub" -> L.opencode.providers.freeKeyBothub
    else -> L.opencode.providers.freeKeyOther
}

/**
 * Free AI with a free key (the free gateways of free-claude-code and a few more): "Get free key" opens the page that
 * makes one, "Add" asks for it (and Cloudflare's account id), tries it on a real chat and adds only the free models.
 */
@Composable
private fun FreeKeyGatewaysCard(backend: OpenCodeChatBackend) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<List<com.aishub.data.agent.opencode.OpenCodeCustomProvider>>(emptyList()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<com.aishub.data.agent.opencode.FreeNoKeyProviders.Preset?>(null) }
    LaunchedEffect(Unit) { backend.client.customProviders().onSuccess { saved = it } }

    fun addGateway(preset: com.aishub.data.agent.opencode.FreeNoKeyProviders.Preset, key: String?, account: String?) {
        busy = preset.id
        val connecting = !key.isNullOrBlank() || !account.isNullOrBlank()
        scope.launch {
            val ok = com.aishub.data.agent.opencode.FreeNoKeyProviders.add(backend.client, preset, key, account)
                .onSuccess { n -> toast(L.opencode.providers.noSignUpAdded(n, preset.name)) }
                .onFailure { toast(L.opencode.providers.noSignUpFailed(it.message), ok = false) }
                .isSuccess
            backend.client.customProviders().onSuccess { saved = it }
            // a fresh key: the chat moves to this gateway's free models right away (a plain refresh otherwise)
            val added = if (ok && connecting) com.aishub.data.agent.opencode.FreeNoKeyProviders.saved(saved, preset) else null
            if (added != null && added.id.isNotBlank()) backend.selectModelOf(added.id) else backend.refreshModels()
            busy = null
        }
    }

    ClaudeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.aishub.ui.components.AnimatedIcon(Icons.Outlined.Key, null, tint = Color(0xFF22C55E), modifier = Modifier.size(20.dp), seed = "free-key-gateways")
            Spacer(Modifier.width(8.dp))
            Text(L.opencode.providers.freeKeyTitle, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            FreeBadge()
        }
        Text(
            L.opencode.providers.freeKeyAbout, fontSize = 11.5.sp, lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 4.dp)
        )
        com.aishub.data.agent.opencode.FreeNoKeyProviders.WITH_KEY.forEach { preset ->
            val added = com.aishub.data.agent.opencode.FreeNoKeyProviders.saved(saved, preset)
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(preset.name, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                if (added != null) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Outlined.CheckCircle, L.opencode.providers.connected, tint = OpenCodeAccent, modifier = Modifier.size(14.dp))
                }
            }
            Text(
                freeKeyHint(preset.id) + (added?.let { " · " + L.opencode.providers.noSignUpModels(it.models.size) } ?: ""),
                fontSize = 11.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(preset.keyUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { Text(L.opencode.providers.getFreeKey, fontSize = 12.sp) }
                if (busy == preset.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = OpenCodeAccent)
                else {
                    if (added != null) {
                        TextButton(enabled = busy == null, onClick = { addGateway(preset, null, null) }) {
                            Text(L.opencode.providers.noSignUpUpdate, fontSize = 12.sp)
                        }
                    }
                    TextButton(enabled = busy == null, onClick = { asking = preset }) {
                        Text(if (added != null) L.opencode.providers.freeKeyNewKey else L.opencode.providers.noSignUpAdd, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (added != null) {
                        TextButton(enabled = busy == null, onClick = {
                            scope.launch {
                                backend.client.deleteCustomProvider(added.id)
                                    .onSuccess { backend.refreshModels() }
                                    .onFailure { toast(L.opencode.providers.couldNotDisconnectMessage(it.message), ok = false) }
                                backend.client.customProviders().onSuccess { saved = it }
                            }
                        }) { Text(L.common.remove, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }

    asking?.let { preset ->
        var key by remember(preset.id) { mutableStateOf("") }
        var account by remember(preset.id) { mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(L.opencode.providers.freeKeyPasteTitle(preset.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(L.opencode.providers.freeKeyPasteHint, fontSize = 12.sp, lineHeight = 16.sp)
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(preset.keyUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) {
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                        Text(L.opencode.providers.getFreeKey, fontSize = 12.sp)
                    }
                    if (preset.needsAccount) {
                        OutlinedTextField(
                            value = account, onValueChange = { account = it.trim() }, singleLine = true,
                            label = { Text(L.opencode.providers.freeKeyAccount) }, modifier = Modifier.fillMaxWidth()
                        )
                        Text(L.opencode.providers.freeKeyAccountHint, fontSize = 11.sp, lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                    OutlinedTextField(
                        value = key, onValueChange = { key = it.trim() }, singleLine = true,
                        label = { Text(L.common.apiKey) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = key.isNotBlank() && (!preset.needsAccount || account.isNotBlank()),
                    onClick = { asking = null; addGateway(preset, key, account.takeIf { preset.needsAccount }) }
                ) { Text(L.opencode.providers.noSignUpAdd, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(L.common.cancel) } }
        )
    }
}

/**
 * Free AI with no account and no key: one tap adds the keyless gateway (Kilo) with its free models as a custom
 * provider, and they show in the model list right away.
 */
@Composable
private fun NoSignUpFreeCard(backend: OpenCodeChatBackend) {
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<List<com.aishub.data.agent.opencode.OpenCodeCustomProvider>>(emptyList()) }
    var busy by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { backend.client.customProviders().onSuccess { saved = it } }
    ClaudeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.aishub.ui.components.AnimatedIcon(Icons.Outlined.CheckCircle, null, tint = Color(0xFF22C55E), modifier = Modifier.size(20.dp), seed = "free-no-signup")
            Spacer(Modifier.width(8.dp))
            Text(L.opencode.providers.noSignUpTitle, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            FreeBadge()
        }
        Text(
            L.opencode.providers.noSignUpAbout, fontSize = 11.5.sp, lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 4.dp)
        )
        com.aishub.data.agent.opencode.FreeNoKeyProviders.ALL.forEach { preset ->
            val added = com.aishub.data.agent.opencode.FreeNoKeyProviders.saved(saved, preset)
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(preset.name.substringBefore(" ("), fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        if (added != null) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Outlined.CheckCircle, L.opencode.providers.connected, tint = OpenCodeAccent, modifier = Modifier.size(14.dp))
                        }
                    }
                    Text(
                        when (preset.id) {
                            "kilo" -> L.opencode.providers.noSignUpKilo
                            "apisfreellm" -> L.opencode.providers.noSignUpApisFree
                            "uncensoredllm" -> L.opencode.providers.noSignUpUncensored
                            "omniroute" -> L.opencode.providers.noSignUpOmniRoute
                            else -> L.opencode.providers.noSignUpLlm7
                        } +
                            (added?.let { " · " + L.opencode.providers.noSignUpModels(it.models.size) } ?: ""),
                        fontSize = 11.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    )
                }
                if (busy == preset.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = OpenCodeAccent)
                else TextButton(enabled = busy == null, onClick = {
                    busy = preset.id
                    scope.launch {
                        com.aishub.data.agent.opencode.FreeNoKeyProviders.add(backend.client, preset)
                            .onSuccess { n ->
                                toast(L.opencode.providers.noSignUpAdded(n, preset.name.substringBefore(" (")))
                                backend.refreshModels()
                            }
                            .onFailure { toast(L.opencode.providers.noSignUpFailed(it.message), ok = false) }
                        backend.client.customProviders().onSuccess { saved = it }
                        busy = null
                    }
                }) {
                    Text(if (added != null) L.opencode.providers.noSignUpUpdate else L.opencode.providers.noSignUpAdd, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                if (added != null && busy == null) {
                    TextButton(onClick = {
                        scope.launch {
                            backend.client.deleteCustomProvider(added.id)
                                .onSuccess { backend.refreshModels() }
                                .onFailure { toast(L.opencode.providers.couldNotDisconnectMessage(it.message), ok = false) }
                            backend.client.customProviders().onSuccess { saved = it }
                        }
                    }) { Text(L.common.remove, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        // Arena (Free): the same row shape as the gateways above — its own provider in the picker;
        // the session cookie lives in the local OmniRoute gateway, which serves the models
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
        val arenaAdded = saved.firstOrNull { it.name == com.aishub.data.omniroute.OmniRoute.ARENA_NAME }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Arena (Free)", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                    if (arenaAdded != null) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Outlined.CheckCircle, L.opencode.providers.connected, tint = OpenCodeAccent, modifier = Modifier.size(14.dp))
                    }
                }
                Text(
                    L.opencode.providers.arenaAbout + (arenaAdded?.let { " \u00b7 " + L.opencode.providers.noSignUpModels(it.models.size) } ?: ""),
                    fontSize = 11.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                )
            }
            if (busy == "arena") CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = OpenCodeAccent)
            else TextButton(enabled = busy == null, onClick = {
                busy = "arena"
                scope.launch {
                    com.aishub.data.omniroute.OmniRoute.connectArena()
                        .onSuccess { toast(it); backend.refreshModels() }
                        .onFailure { toast(it.message ?: "\u2026", ok = false) }
                    backend.client.customProviders().onSuccess { saved = it }
                    busy = null
                }
            }) {
                Text(
                    if (arenaAdded != null) L.opencode.providers.noSignUpUpdate else L.opencode.providers.noSignUpAdd,
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                )
            }
            if (arenaAdded != null && busy == null) {
                TextButton(onClick = {
                    scope.launch {
                        backend.client.deleteCustomProvider(arenaAdded.id)
                            .onSuccess { backend.refreshModels() }
                            .onFailure { toast(L.opencode.providers.couldNotDisconnectMessage(it.message), ok = false) }
                        backend.client.customProviders().onSuccess { saved = it }
                    }
                }) { Text(L.common.remove, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
            }
        }
        // models taken out of the picker after they failed (see OpenCodeChatBackend.onTurnFailed): can be tried again
        val broken by backend.prefs.brokenModels.collectAsState()
        if (broken.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    L.opencode.providers.failedModelsHidden(broken.size), fontSize = 11.sp, lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f), modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { backend.forgetFailedModels() }) {
                    Text(L.opencode.providers.failedModelsShow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
