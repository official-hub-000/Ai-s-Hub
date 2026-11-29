package com.aishub.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aishub.AppViewMode
import com.aishub.data.homescreen.HomeAction
import com.aishub.data.homescreen.HomeRouter
import com.aishub.i18n.L
import com.aishub.ui.chat.ChatViewModel

/**
 * The shell's chrome: the always-visible quick-action rail on the left and the section bar at the bottom.
 * Everything routes through [HomeRouter] — the exact path the launcher shortcuts take — so the shell can
 * never do anything a home-screen link could not.
 */

private fun pageOf(action: HomeAction): AppViewMode? = when (action) {
    HomeAction.TERMINAL -> AppViewMode.TERMINAL
    HomeAction.BROWSER -> AppViewMode.BROWSER
    HomeAction.IDE -> AppViewMode.IDE
    HomeAction.FILES -> AppViewMode.FILES
    HomeAction.NOTES -> AppViewMode.NOTES
    HomeAction.RUN -> AppViewMode.RUN
    else -> null
}

@Composable
fun AppRail(
    activity: ComponentActivity,
    viewModel: ChatViewModel,
    currentMode: AppViewMode,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actions = listOf(
        HomeAction.NEW_CHAT,
        HomeAction.TERMINAL,
        HomeAction.BROWSER,
        HomeAction.IDE,
        HomeAction.FILES,
        HomeAction.NOTES,
        HomeAction.RUN,
        HomeAction.SETTINGS,
    )
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(56.dp)
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        actions.forEach { action ->
            val active = pageOf(action) == currentMode
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(Color(action.color), CircleShape)
                    .then(
                        if (active) Modifier.border(2.dp, MaterialTheme.colorScheme.tertiary, CircleShape)
                        else Modifier
                    )
                    .clickable {
                        if (action == HomeAction.SETTINGS) onOpenSettings()
                        else HomeRouter.route(activity, viewModel, action.target)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(action.glyph),
                    contentDescription = action.label,
                    modifier = Modifier.size(22.dp),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White),
                )
            }
        }
        Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
fun AppBottomBar(
    activity: ComponentActivity,
    viewModel: ChatViewModel,
    showDashboard: Boolean,
    currentMode: AppViewMode,
    onOpenTools: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RectangleShape)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .height(58.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavItem(
            icon = Icons.Filled.Home,
            label = L.shell.nav.home,
            active = showDashboard,
        ) {
            viewModel.setShowDashboard(true)
        }
        NavItem(
            icon = Icons.AutoMirrored.Filled.Chat,
            label = L.shell.nav.chats,
            active = !showDashboard && currentMode == AppViewMode.CHAT,
        ) {
            viewModel.requestViewMode("CHAT")
        }
        NewChatButton(activity, viewModel)
        NavItem(
            icon = Icons.Filled.GridView,
            label = L.shell.nav.tools,
            active = !showDashboard && currentMode != AppViewMode.CHAT,
        ) {
            viewModel.setShowDashboard(false)
            onOpenTools()
        }
        NavItem(
            icon = Icons.Filled.Settings,
            label = L.shell.nav.settings,
            active = false,
        ) {
            onOpenSettings()
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NewChatButton(
    activity: ComponentActivity,
    viewModel: ChatViewModel,
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable {
                viewModel.requestViewMode("CHAT")
                viewModel.startNewChatFromOutside(null)
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Add,
                contentDescription = L.shell.nav.new,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = L.shell.nav.new,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
