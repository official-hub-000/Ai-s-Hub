package com.aishub.ui.opencode

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aishub.data.agent.opencode.OpenCodeChatBackend
import com.aishub.domain.model.AgentKind
import com.aishub.ui.agents.AgentSheetHeader
import com.aishub.ui.components.OpenCodeAccent
import com.aishub.ui.models.ProviderChip
import com.aishub.ui.models.ProviderFilterRow
import kotlinx.coroutines.delay
import com.aishub.i18n.L

/** OpenCode's model picker: every model of the connected providers, grouped by provider, with provider chips and search. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenCodeModelSheet(backend: OpenCodeChatBackend, onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    val models by backend.availableModels.collectAsState()
    val selected by backend.selectedModelId.collectAsState()
    val refreshing by backend.isRefreshingModels.collectAsState()
    val error by backend.modelsError.collectAsState()
    var query by remember { mutableStateOf("") }
    // the provider chip last picked (blank = All); a provider that is gone or hidden shows All
    var filter by remember { mutableStateOf(backend.prefs.pickerProvider()) }
    val liveMap by backend.providerLive.collectAsState()
    val liveVer by backend.liveVersion.collectAsState()
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { backend.refreshModels() }
    // cooldowns expire and "5m ago" ages with no new event: redraw the status lines now and then
    LaunchedEffect(Unit) { while (true) { delay(15_000); tick++ } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            AgentSheetHeader(
                AgentKind.OPENCODE,
                title = L.common.selectModel,
                detail = buildList {
                    if (models.isNotEmpty()) add("${models.size} models")
                    val up = liveMap.values.count {
                        it.state == OpenCodeChatBackend.LiveState.UP || it.state == OpenCodeChatBackend.LiveState.KEY
                    }
                    val down = liveMap.values.count { it.state == OpenCodeChatBackend.LiveState.DOWN }
                    if (up > 0) add(L.opencode.model.liveCount(up))
                    if (down > 0) add(L.opencode.model.downCount(down))
                }.joinToString(" · ").ifBlank { null },
                refreshing = refreshing,
                onRefresh = { backend.refreshModels() }
            )
            Spacer(Modifier.height(10.dp))
            if (models.size > 8) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text(L.opencode.model.searchModelsOrProviders) },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }
            LimitsLine(backend)
            Spacer(Modifier.height(10.dp))

            // one chip per provider (in the list's order), shown once there are two; the search looks inside the picked one
            val byProvider = models.groupBy { it.id.substringBefore('/') }
            val freeModels = models.filter { it.isFree }
            // a "Free" chip (models that cost nothing) next to All, whenever there are free models
            val freeChip = if (freeModels.isEmpty() || freeModels.size == models.size) emptyList()
                else listOf(ProviderChip(FREE_KEY, L.opencode.model.freeChip, freeModels.size, freeModels.any { it.id == selected }))
            // "Free & working": free and its endpoint answered the latest probe — the one tap to what answers now
            val workingIds = models.filter { m ->
                m.isFree && liveMap[backend.providerOf(m.id)]?.state.let {
                    it == OpenCodeChatBackend.LiveState.UP || it == OpenCodeChatBackend.LiveState.KEY
                }
            }.map { it.id }.toSet()
            val workingChip = if (workingIds.isEmpty() || workingIds.size == models.size) emptyList()
                else listOf(ProviderChip(WORKING_KEY, L.opencode.model.freeWorking, workingIds.size, selected in workingIds))
            val chips = if (byProvider.size < 2 && freeChip.isEmpty() && workingChip.isEmpty()) emptyList() else {
                listOf(ProviderChip("", L.models.providerFilter.all, models.size)) + freeChip + workingChip +
                    (if (byProvider.size < 2) emptyList() else
                        byProvider.map { (id, list) -> ProviderChip(id, list.first().baseName.ifBlank { id }, list.size, list.any { it.id == selected }) })
            }
            val shownProvider = filter.takeIf { f -> chips.any { it.key == f } }.orEmpty()
            if (chips.isNotEmpty()) {
                ProviderFilterRow(chips, shownProvider, OpenCodeAccent) {
                    filter = it
                    backend.prefs.setPickerProvider(it)
                }
                Spacer(Modifier.height(8.dp))
            }
            error?.let { Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
            val shown = models.filter {
                (shownProvider.isEmpty() || (shownProvider == FREE_KEY && it.isFree) ||
                    (shownProvider == WORKING_KEY && it.id in workingIds) || it.id.substringBefore('/') == shownProvider) &&
                    (query.isBlank() || it.displayName.contains(query, true) || it.id.contains(query, true) || it.description.contains(query, true))
            }
            // in "All", the free models are also listed first in their own group, so a model that costs nothing is easy to find
            val freeGroup = if (shownProvider.isEmpty() && freeChip.isNotEmpty()) shown.filter { it.isFree } else emptyList()
            val groups = (if (freeGroup.isNotEmpty()) mapOf(L.opencode.model.freeGroup to freeGroup) else emptyMap()) +
                shown.groupBy { it.baseName.ifBlank { it.id.substringBefore('/') } }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                groups.forEach { (provider, list) ->
                    item(key = "h_$provider") {
                        Text(
                            provider.uppercase(), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                            modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp)
                        )
                    }
                    items(list, key = { "$provider|${it.id}" }) { m ->
                        val isOn = m.id == selected
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isOn) OpenCodeAccent.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, if (isOn) OpenCodeAccent.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                            // selectable: TalkBack says "Selected" / "Not selected" (same tap and ripple as clickable)
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp)).selectable(selected = isOn, role = Role.RadioButton) {
                                backend.selectModel(m.id)
                                onDismiss()
                            }
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            m.displayName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (m.isFree) {
                                            Spacer(Modifier.width(6.dp))
                                            FreeBadge()
                                        }
                                    }
                                    Text(
                                        m.description + if (m.isDefault) " · default" else "",
                                        fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    // live status: is this endpoint answering right now, the limit it reports, what the last chat did
                                    remember(m.id, liveMap, liveVer, tick) { backend.liveOf(m.id) }?.let { st ->
                                        val tone = when (st.tone) {
                                            OpenCodeChatBackend.LiveTone.GOOD -> Color(0xFF22C55E)
                                            OpenCodeChatBackend.LiveTone.WARN -> Color(0xFFF59E0B)
                                            OpenCodeChatBackend.LiveTone.BAD -> MaterialTheme.colorScheme.error
                                            OpenCodeChatBackend.LiveTone.INFO -> Color(0xFF38BDF8)
                                            OpenCodeChatBackend.LiveTone.NEUTRAL -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                        }
                                        val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                                        val line = buildAnnotatedString {
                                            withStyle(SpanStyle(color = tone, fontWeight = FontWeight.Medium)) { append(st.text) }
                                            st.limit?.let {
                                                withStyle(SpanStyle(color = dim)) { append(" · ") }
                                                withStyle(SpanStyle(color = Color(0xFFF59E0B))) { append(it) }
                                            }
                                            st.last?.let {
                                                withStyle(SpanStyle(color = dim)) { append(" · ") }
                                                withStyle(SpanStyle(color = dim)) { append(it) }
                                            }
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        Text(line, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                                if (isOn) Icon(Icons.Outlined.Check, null, tint = OpenCodeAccent, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { onDismiss(); onOpenSettings() }) {
                Icon(Icons.Outlined.Settings, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(L.opencode.model.connectProvidersOrAddAnOpenai)
            }
        }
    }
}

/** Filter key of the "Free" chip (never a provider id: those have no underscores at the start). */
private const val FREE_KEY = "__free"

/** Filter key of the "Free & working" chip. */
private const val WORKING_KEY = "__working"

/** Small green "FREE" tag on a model that costs nothing. */
@Composable
internal fun FreeBadge() {
    Surface(shape = RoundedCornerShape(6.dp), color = androidx.compose.ui.graphics.Color(0xFF22C55E).copy(alpha = 0.16f)) {
        Text(
            L.opencode.model.freeBadge, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
            color = androidx.compose.ui.graphics.Color(0xFF22C55E), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}


/**
 * What's left of today's free caps + today's usage per gateway — the remaining-daily-limit line.
 * Caps are each provider's own published free tier (2026-12-11/17): APIsFree10,000 requests/day,
 * Kitani200 requests/day, Inferway2,000,000 tokens/day. Everything else shows today's use only.
 */
@Composable
private fun LimitsLine(backend: OpenCodeChatBackend) {
    val usage = remember(backend) { backend.prefs.usageToday() }
    val caps = mapOf(
        "apisfreellm" to (10_000L to null),      // free-ai:10,000 requests/day
        "kitani" to (200L to null),              // 200 requests/day
        "inferway" to (null to 2_000_000L)       // 2,000,000 tokens/day
    )
    val ids = (usage.keys + caps.keys).sorted()
    if (ids.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            L.opencode.model.limitsTitle,
            fontSize = 10.5.sp, fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
        )
        Spacer(Modifier.height(4.dp))
        ids.forEach { id ->
            val (req, tok) = usage[id] ?: (0L to 0L)
            val cap = caps[id]
            val capReq = cap?.first
            val capTok = cap?.second
            val line = when {
                capReq != null -> L.opencode.model.limitRemaining((capReq - req).coerceAtLeast(0L), capReq)
                capTok != null -> L.opencode.model.limitRemaining((capTok - tok).coerceAtLeast(0L), capTok)
                else -> L.opencode.model.usedTodayOnly(req, tok)
            }
            Text(
                "$id — $line",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            val frac = when {
                capReq != null && capReq > 0 -> (req.toFloat() / capReq).coerceIn(0f, 1f)
                capTok != null && capTok > 0 -> (tok.toFloat() / capTok).coerceIn(0f, 1f)
                else -> null
            }
            if (frac != null) {
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                )
                Spacer(Modifier.height(6.dp))
            } else {
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}
