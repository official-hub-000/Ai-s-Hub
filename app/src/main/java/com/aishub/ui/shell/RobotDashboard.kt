package com.aishub.ui.shell

import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aishub.data.homescreen.HomeAction
import com.aishub.data.homescreen.HomeRouter
import com.aishub.data.preferences.PinnedChats
import com.aishub.domain.model.AgentKind
import com.aishub.domain.model.Conversation
import com.aishub.i18n.L
import com.aishub.ui.chat.ChatViewModel

/**
 * The shell's home dashboard: quick-action grid, then a chat list under the top tabs (Recents / Pinned / Jarvis).
 * Rows open through [HomeRouter] exactly like a launcher shortcut; the pinned star toggles [PinnedChats].
 */
@Composable
fun RobotDashboard(
    activity: ComponentActivity,
    viewModel: ChatViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    remember { PinnedChats.init(context) }

    val conversations by viewModel.conversations.collectAsState()
    val jarvisConversations by viewModel.jarvisConversations.collectAsState()
    val enabledAgents by viewModel.enabledAgents.collectAsState()
    val showArchived by viewModel.showArchivedChats.collectAsState()
    val pinnedIds by PinnedChats.ids.collectAsState()

    var tab by remember { mutableStateOf(0) } // 0 recents · 1 pinned · 2 jarvis

    val recents = remember(conversations, showArchived) {
        conversations
            .filter { showArchived || !it.archived }
            .sortedByDescending { it.updatedAt }
    }
    val pinned = remember(conversations, pinnedIds) {
        conversations.filter { it.id in pinnedIds }.sortedByDescending { it.updatedAt }
    }
    val rows = when (tab) {
        1 -> pinned
        2 -> jarvisConversations
        else -> recents
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        // Header: the mascot's mark + the app's name, and the full chat list one tap away
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(
                    painterResource(com.aishub.R.drawable.ic_shortcut_jarvis),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Ai'sHub",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = L.components.appPermissions.welcomeToAishub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = L.shell.home.allChats,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { viewModel.setShowChatListDrawer(true) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Quick actions: every tile the home screen offers, same glyph discs, same router
        val actions = HomeAction.entries.filter { it.availableFor(enabledAgents) }
        actions.chunked(4).forEach { rowActions ->
            Row(modifier = Modifier.fillMaxWidth()) {
                rowActions.forEach { action ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            if (action == HomeAction.SETTINGS) onOpenSettings()
                            else HomeRouter.route(activity, viewModel, action.target)
                        }
                        .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .background(Color(action.color), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.foundation.Image(
                                painter = painterResource(action.glyph),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White),
                            )
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = action.label,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                repeat(4 - rowActions.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Top tabs over the chat list
        Row(modifier = Modifier.fillMaxWidth()) {
            listOf(
                L.shell.home.recents to 0,
                L.shell.home.pinned to 1,
                "Jarvis" to 2,
            ).forEach { (label, index) ->
                val active = tab == index
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { tab = index }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = label,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .height(2.5.dp)
                            .width(46.dp)
                            .background(
                                if (active) MaterialTheme.colorScheme.primary
                                else Color.Transparent,
                                RoundedCornerShape(2.dp),
                            ),
                    )
                }
            }
        }

        if (tab == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = L.shell.home.archived,
                    fontSize = 12.sp,
                    color = if (showArchived) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { viewModel.setShowArchivedChats(!showArchived) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(rows, key = { it.id }) { conv ->
                ChatRow(
                    conv = conv,
                    pinned = conv.id in pinnedIds,
                    onOpen = {
                        HomeRouter.route(
                            activity,
                            viewModel,
                            com.aishub.data.homescreen.HomeLinks.Target.Chat(conv.agent, conv.id),
                        )
                    },
                    onTogglePin = { PinnedChats.setPinned(conv.id, conv.id !in pinnedIds) },
                )
            }
        }
    }
}

private fun agentColor(agent: AgentKind): Color = when (agent) {
    AgentKind.AGY -> Color(0xFF3B82F6)
    AgentKind.CLAUDE -> Color(0xFFD97757)
    AgentKind.OPENCODE -> Color(0xFF10B981)
    AgentKind.CODEX -> Color(0xFF8B5CF6)
    else -> MaterialThemeColorFallback
}

// A non-composable fallback for agents without a brand color (MaterialTheme needs composition)
private val MaterialThemeColorFallback = Color(0xFFDB133B)

@Composable
private fun ChatRow(
    conv: Conversation,
    pinned: Boolean,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(agentColor(conv.agent), CircleShape),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = conv.title.ifBlank { "New Chat" },
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = DateUtils.getRelativeTimeSpanString(conv.updatedAt).toString(),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Icon(
            imageVector = if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
            contentDescription = null,
            tint = if (pinned) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .clickable(onClick = onTogglePin),
        )
    }
}
