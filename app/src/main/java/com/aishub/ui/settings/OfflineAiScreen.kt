package com.aishub.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Warning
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
import com.aishub.data.offline.OfflineAi
import com.aishub.i18n.L
import com.aishub.theme.QuotaGreen
import com.aishub.ui.components.RobotCheckbox
import com.aishub.ui.components.RobotSwitch
import com.aishub.ui.components.bouncyVerticalScroll

/**
 * Settings → Offline AI: download models from Ai'sHub's GitHub, run one on this phone (llama.cpp), hand it to OpenCode,
 * and install the photo, video and audio tools with the `offline-ai` command agents use.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun OfflineAiScreen() {
    val context = LocalContext.current
    remember { OfflineAi.init(context) }
    LaunchedEffect(Unit) {
        OfflineAi.refreshCatalog()
        // media tools are invisible until installed — install them the first time this screen opens
        if (!OfflineAi.toolsInstalled.value && !OfflineAi.remote) OfflineAi.installTools()
    }
    val catalog by OfflineAi.catalog.collectAsState()
    val catalogState by OfflineAi.catalogState.collectAsState()
    val installed by OfflineAi.installed.collectAsState()
    val download by OfflineAi.download.collectAsState()
    val downloadError by OfflineAi.downloadError.collectAsState()
    val server by OfflineAi.server.collectAsState()
    val log by OfflineAi.log.collectAsState()
    val ctxSize by OfflineAi.contextSize.collectAsState()
    val quick by OfflineAi.quickReplies.collectAsState()
    val thinking by OfflineAi.thinking.collectAsState()
    val toolsInstalled by OfflineAi.toolsInstalled.collectAsState()
    val toolsBusy by OfflineAi.toolsBusy.collectAsState()
    val toolsLog by OfflineAi.toolsLog.collectAsState()
    val ram = remember { OfflineAi.deviceRamGb() }
    var confirmDelete by remember { mutableStateOf<OfflineAi.Model?>(null) }
    var showLog by remember { mutableStateOf(false) }
    var showToolsLog by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val cardColor = MaterialTheme.colorScheme.surfaceContainerLow
    val busyServer = server is OfflineAi.Server.Installing || server is OfflineAi.Server.Starting

    Column(Modifier.fillMaxSize().bouncyVerticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(L.offlineAi.intro, fontSize = 12.5.sp, lineHeight = 17.sp, color = muted)
        if (OfflineAi.remote) {
            Spacer(Modifier.height(10.dp))
            OaWarn(L.offlineAi.remoteWarning)
        }
        Spacer(Modifier.height(16.dp))

        // ----- what runs now -----
        OaCard(cardColor) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (dot, title) = when (val s = server) {
                    is OfflineAi.Server.Running -> QuotaGreen to L.offlineAi.runningName(s.name.ifBlank { s.id })
                    is OfflineAi.Server.Starting -> com.aishub.theme.AppColors.warning to L.offlineAi.startingName(s.name)
                    is OfflineAi.Server.Installing -> com.aishub.theme.AppColors.warning to L.offlineAi.installingRuntime
                    is OfflineAi.Server.Failed -> MaterialTheme.colorScheme.error to L.offlineAi.couldNotStart
                    OfflineAi.Server.Stopped -> muted to L.offlineAi.noModelRunning
                }
                Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(10.dp))
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (server is OfflineAi.Server.Running || busyServer) {
                    OutlinedButton(onClick = { OfflineAi.stop() }) {
                        Icon(Icons.Outlined.Stop, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.offlineAi.stop)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            when (val s = server) {
                is OfflineAi.Server.Running -> {
                    Text(OfflineAi.BASE_URL, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = muted)
                    s.openCode?.let { Spacer(Modifier.height(4.dp)); Text(it, fontSize = 12.5.sp, lineHeight = 17.sp) }
                }
                is OfflineAi.Server.Starting -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text(s.line, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = muted, maxLines = 2)
                }
                is OfflineAi.Server.Installing -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text(s.line, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = muted, maxLines = 2)
                }
                is OfflineAi.Server.Failed -> Text(s.message, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error)
                OfflineAi.Server.Stopped -> Text(
                    if (installed.isEmpty()) L.offlineAi.downloadFirst else L.offlineAi.tapStart,
                    fontSize = 12.5.sp, color = muted
                )
            }
            Spacer(Modifier.height(12.dp))
            OaSwitchRow(L.offlineAi.quickTitle, L.offlineAi.quickHint, quick) { OfflineAi.setQuickReplies(it) }
            Spacer(Modifier.height(8.dp))
            OaSwitchRow(L.offlineAi.thinkingTitle, L.offlineAi.thinkingHint, thinking) { OfflineAi.setThinking(it) }
            Spacer(Modifier.height(12.dp))
            Text(L.offlineAi.contextTitle, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(L.offlineAi.contextHint, fontSize = 11.5.sp, lineHeight = 15.sp, color = muted)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OfflineAi.CONTEXT_SIZES.forEach { n ->
                    FilterChip(selected = ctxSize == n, onClick = { OfflineAi.setContextSize(n) }, label = { Text("${n / 1024}K") })
                }
            }
            if (log.isNotEmpty()) {
                TextButton(onClick = { showLog = !showLog }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(if (showLog) L.offlineAi.hideLog else L.offlineAi.showLog)
                }
                if (showLog) OaLog(log)
            }
        }

        // ----- downloaded -----
        if (installed.isNotEmpty()) {
            OaSection(L.offlineAi.onThisPhone, L.offlineAi.onThisPhoneHint)
            OaCard(cardColor, padded = false) {
                installed.forEachIndexed { i, m ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    val running = (server as? OfflineAi.Server.Running)?.id == m.id
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            OaCaps(m.caps)
                            Text(oaSize(m.totalSize.takeIf { it > 0 } ?: OfflineAi.partialBytes(m.id)), fontSize = 11.5.sp, color = muted)
                        }
                        if (running) {
                            Text(L.offlineAi.running, fontSize = 12.sp, color = QuotaGreen, fontWeight = FontWeight.SemiBold)
                        } else {
                            FilledTonalButton(onClick = { OfflineAi.start(m) }, enabled = !busyServer && !OfflineAi.remote, contentPadding = PaddingValues(horizontal = 12.dp)) {
                                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(L.offlineAi.start)
                            }
                        }
                        IconButton(onClick = { confirmDelete = m }) { Icon(Icons.Outlined.Delete, L.common.remove, tint = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }

        // ----- from Ai'sHub's GitHub -----
        OaSection(L.offlineAi.getModels, L.offlineAi.getModelsHint)
        // a download counts as on this phone when the same file is there (whatever list entry it came from)
        val installedShas = remember(installed) { installed.mapNotNull { it.model.sha256.takeIf { s -> s.length == 64 } }.toSet() }
        fun isOnPhone(m: OfflineAi.Model) = installed.any { it.id == m.id } || m.model.sha256 in installedShas
        when (val cs = catalogState) {
            OfflineAi.CatalogState.Loading -> if (catalog.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
                Text(L.offlineAi.loadingList, fontSize = 12.5.sp, color = muted)
            }
            is OfflineAi.CatalogState.Failed -> OaCard(cardColor) {
                Text(L.offlineAi.listFailed(cs.message), fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { OfflineAi.refreshCatalog() }, contentPadding = PaddingValues(horizontal = 0.dp)) { Text(L.common.tryAgain) }
            }
            is OfflineAi.CatalogState.Ready -> if (cs.updated.isNotBlank()) {
                Text(L.offlineAi.listUpdated(cs.updated), fontSize = 11.sp, color = muted)
            }
        }
        if (catalog.isNotEmpty()) {
            var query by remember { mutableStateOf("") }
            var capFilter by remember { mutableStateOf("") }
            var family by remember { mutableStateOf("") }
            var fitsOnly by remember { mutableStateOf(true) }
            var shown by remember { mutableIntStateOf(20) }
            // one card per model; its downloads (sizes) in list order
            val groups = remember(catalog) { catalog.groupBy { it.base }.values.toList() }
            val families = remember(catalog) { catalog.map { it.family }.filter { it.isNotBlank() }.distinct() }
            val fits = { m: OfflineAi.Model -> m.ramGb <= 0 || m.ramGb <= ram + 0.3 }
            val visible = groups.filter { g ->
                val m = g.first()
                (query.isBlank() || listOf(m.name, m.family, m.summary, m.params).any { it.contains(query.trim(), ignoreCase = true) }) &&
                    (capFilter.isEmpty() || capFilter in m.caps) &&
                    (family.isEmpty() || m.family == family) &&
                    (!fitsOnly || g.any(fits))
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it; shown = 20 }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text(L.offlineAi.searchModels(groups.size)) },
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = fitsOnly, onClick = { fitsOnly = !fitsOnly; shown = 20 }, label = { Text(L.offlineAi.fitsPhone("%.0f".format(ram))) })
                listOf("" to L.offlineAi.filterAll, "tools" to L.offlineAi.capTools, "vision" to L.offlineAi.capVision, "audio" to L.offlineAi.capAudio,
                    "video" to L.offlineAi.capVideo, "reasoning" to L.offlineAi.capThinking).forEach { (id, label) ->
                    FilterChip(selected = capFilter == id, onClick = { capFilter = id; shown = 20 }, label = { Text(label) })
                }
            }
            if (families.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = family.isEmpty(), onClick = { family = ""; shown = 20 }, label = { Text(L.offlineAi.allFamilies) })
                families.forEach { f -> FilterChip(selected = family == f, onClick = { family = if (family == f) "" else f; shown = 20 }, label = { Text(f) }) }
            }
            if (visible.isEmpty()) Text(L.offlineAi.noMatch, fontSize = 12.5.sp, color = muted, modifier = Modifier.padding(vertical = 8.dp))
            visible.take(shown).forEach { g ->
                key(g.first().base) {
                    Spacer(Modifier.height(10.dp))
                    OaModelCard(g, cardColor, ram, fits, ::isOnPhone, download, downloadError)
                }
            }
            if (visible.size > shown) {
                TextButton(onClick = { shown += 20 }, modifier = Modifier.fillMaxWidth()) { Text(L.offlineAi.showMore(visible.size - shown)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            L.offlineAi.hostedOnGithub, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OfflineAi.RELEASE_PAGE))) } }.padding(vertical = 4.dp)
        )

        // ----- any link -----
        OaSection(L.offlineAi.fromLink, L.offlineAi.fromLinkHint)
        OaLinkCard(cardColor, download, downloadError)

        // ----- media tools -----
        OaSection(L.offlineAi.toolsTitle, L.offlineAi.toolsHint)
        OaCard(cardColor) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (toolsInstalled) L.offlineAi.toolsReady else L.offlineAi.toolsNotInstalled,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (toolsInstalled) QuotaGreen else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (toolsBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Button(onClick = { OfflineAi.installTools() }, enabled = !OfflineAi.remote) { Text(if (toolsInstalled) L.offlineAi.reinstall else L.offlineAi.install) }
            }
            Spacer(Modifier.height(8.dp))
            SelectionContainer {
                Text(
                    L.offlineAi.toolsCommands, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp)
                )
            }
            if (toolsLog.isNotEmpty()) {
                TextButton(onClick = { showToolsLog = !showToolsLog }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(if (showToolsLog) L.offlineAi.hideLog else L.offlineAi.showLog)
                }
                if (showToolsLog || toolsBusy) OaLog(toolsLog)
            }
        }

        // ----- how agents use it -----
        OaSection(L.offlineAi.howAgentsTitle, null)
        OaCard(cardColor) {
            Text(L.offlineAi.howAgents, fontSize = 12.5.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.height(24.dp))
    }

    confirmDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(L.offlineAi.deleteTitle(m.name)) },
            text = { Text(L.offlineAi.deleteText(oaSize(m.totalSize.takeIf { it > 0 } ?: OfflineAi.partialBytes(m.id)))) },
            confirmButton = { TextButton(onClick = { OfflineAi.delete(m.id); confirmDelete = null }) { Text(L.common.remove) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(L.common.cancel) } }
        )
    }
}

/** One model with its sizes (quantizations): pick a size, see what it needs, download it. */
@Composable
private fun OaModelCard(
    group: List<OfflineAi.Model>, cardColor: Color, ram: Double, fits: (OfflineAi.Model) -> Boolean,
    isOnPhone: (OfflineAi.Model) -> Boolean, download: OfflineAi.Download?, downloadError: Pair<String, String>?
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val first = group.first()
    var picked by remember(group) {
        mutableStateOf(group.firstOrNull { download?.id == it.id } ?: group.firstOrNull(fits) ?: group.minByOrNull { it.totalSize } ?: first)
    }
    val m = picked
    OaCard(cardColor) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(first.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
            if (group.any { it.recommended }) OaBadge(L.offlineAi.recommended, QuotaGreen)
            if (first.auto) OaBadge(L.offlineAi.newBadge, MaterialTheme.colorScheme.primary)
        }
        val sub = listOf(first.params, first.family).filter { it.isNotBlank() }.joinToString(" · ")
        if (sub.isNotBlank()) Text(sub, fontSize = 11.5.sp, color = muted)
        if (first.summary.isNotBlank()) Text(first.summary, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
        OaCaps(first.caps)
        if (group.size > 1) {
            Text(L.offlineAi.pickSize, fontSize = 11.5.sp, color = muted, modifier = Modifier.padding(top = 2.dp, bottom = 2.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                group.forEach { v ->
                    FilterChip(
                        selected = v.id == m.id,
                        onClick = { picked = v },
                        label = {
                            Text(
                                (if (isOnPhone(v)) "✓ " else "") + (v.quantLabel.ifBlank { v.quant.ifBlank { "GGUF" } }) + " · " + oaSize(v.totalSize),
                                fontSize = 12.sp
                            )
                        }
                    )
                }
            }
        }
        Text(
            listOfNotNull(
                m.quant.takeIf { it.isNotBlank() },
                oaSize(m.totalSize),
                if (m.ramGb > 0) L.offlineAi.needsRam("%.1f".format(m.ramGb)) else null,
                m.license.takeIf { it.isNotBlank() }
            ).joinToString(" · "),
            fontSize = 11.5.sp, color = muted, modifier = Modifier.padding(top = 4.dp)
        )
        if (!fits(m)) {
            Spacer(Modifier.height(6.dp))
            OaWarn(L.offlineAi.ramWarning("%.1f".format(ram)))
        }
        Spacer(Modifier.height(8.dp))
        if (isOnPhone(m)) Text(L.offlineAi.alreadyOnPhone, fontSize = 12.5.sp, color = QuotaGreen, fontWeight = FontWeight.Medium)
        else OaDownload(m, download, downloadError)
    }
}

@Composable
private fun OaBadge(text: String, color: Color) {
    Spacer(Modifier.width(8.dp))
    Text(
        text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = color,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun OaDownload(m: OfflineAi.Model, download: OfflineAi.Download?, error: Pair<String, String>?) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (download != null && download.id == m.id) {
        val fraction = if (download.total > 0) (download.done.toFloat() / download.total).coerceIn(0f, 1f) else 0f
        if (download.total > 0 && !download.verifying) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        else LinearProgressIndicator(Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (download.verifying) L.offlineAi.verifying
                else if (download.total > 0) L.offlineAi.downloadingOf(oaSize(download.done), oaSize(download.total))
                else L.offlineAi.downloadingBytes(oaSize(download.done)),
                fontSize = 12.sp, color = muted, modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { OfflineAi.cancelDownload() }) { Text(L.offlineAi.pause) }
        }
        Text(L.offlineAi.keepAppOpen, fontSize = 11.sp, color = muted)
        return
    }
    if (error != null && error.first == m.id) {
        Text(error.second, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(4.dp))
    }
    val partial = remember(download) { OfflineAi.partialBytes(m.id) }
    Button(onClick = { OfflineAi.download(m) }, enabled = download == null) {
        Icon(Icons.Outlined.CloudDownload, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (partial > 0) L.offlineAi.resume(oaSize(partial)) else L.offlineAi.downloadSize(oaSize(m.totalSize)))
    }
}

@Composable
private fun OaLinkCard(cardColor: Color, download: OfflineAi.Download?, error: Pair<String, String>?) {
    var url by remember { mutableStateOf("") }
    var mmproj by remember { mutableStateOf("") }
    var tools by remember { mutableStateOf(true) }
    var vision by remember { mutableStateOf(false) }
    var audio by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    OaCard(cardColor) {
        OutlinedTextField(
            value = url, onValueChange = { url = it; problem = null }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(L.offlineAi.ggufLink) }, placeholder = { Text("https://…/model-Q4_K_M.gguf") }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = mmproj, onValueChange = { mmproj = it; problem = null }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(L.offlineAi.mmprojLink) }, placeholder = { Text("https://…/mmproj-….gguf") }
        )
        Spacer(Modifier.height(6.dp))
        OaCheck(L.offlineAi.capTools, tools) { tools = it }
        OaCheck(L.offlineAi.capVision, vision) { vision = it }
        OaCheck(L.offlineAi.capAudio, audio) { audio = it }
        val active = download?.id?.startsWith("custom-") == true
        if (active && download != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(L.offlineAi.downloadingBytes(oaSize(download.done)), fontSize = 12.sp, color = muted)
        }
        val err = problem ?: error?.takeIf { it.first.startsWith("custom-") }?.second
        err?.let { Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = { problem = OfflineAi.addCustom(url, mmproj, vision, audio, tools) },
            enabled = download == null && url.isNotBlank()
        ) { Text(L.offlineAi.downloadLink) }
    }
}

@Composable
private fun OaCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RobotCheckbox(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OaCaps(caps: Set<String>) {
    val order = listOf("tools", "chat", "vision", "video", "audio", "reasoning")
    val shown = order.filter { it in caps }
    if (shown.isEmpty()) return
    FlowRow(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        shown.forEach { c ->
            val (emoji, label) = when (c) {
                "tools" -> "🛠️" to L.offlineAi.capTools
                "chat" -> "💬" to L.offlineAi.capChat
                "vision" -> "🖼️" to L.offlineAi.capVision
                "video" -> "🎬" to L.offlineAi.capVideo
                "audio" -> "🎧" to L.offlineAi.capAudio
                else -> "🧠" to L.offlineAi.capThinking
            }
            Text(
                "$emoji $label", fontSize = 11.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun OaCard(color: Color, padded: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = color, modifier = Modifier.fillMaxWidth()) {
        Column(if (padded) Modifier.padding(14.dp) else Modifier.padding(vertical = 4.dp), content = content)
    }
}

@Composable
private fun OaSection(title: String, sub: String?) {
    Spacer(Modifier.height(22.dp))
    Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    if (sub != null) Text(sub, fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun OaWarn(text: String) {
    val warn = com.aishub.theme.AppColors.warning
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(warn.copy(alpha = 0.12f)).padding(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(Icons.Outlined.Warning, null, tint = warn, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun OaLog(lines: List<String>) {
    SelectionContainer {
        Text(
            lines.takeLast(40).joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, lineHeight = 14.sp,
            modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp)
        )
    }
}

private fun oaSize(bytes: Long): String = when {
    bytes <= 0 -> "?"
    bytes >= 1_073_741_824L -> "%.2f GB".format(bytes / 1_073_741_824.0)
    else -> "%.0f MB".format(bytes / 1_048_576.0)
}

@Composable
private fun OaSwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(hint, fontSize = 11.5.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(10.dp))
        RobotSwitch(checked = checked, onCheckedChange = onChange)
    }
}
