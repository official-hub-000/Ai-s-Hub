package com.aishub.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aishub.R
import com.aishub.data.homescreen.HomeLinks
import com.aishub.i18n.L
import com.aishub.theme.GeminiTheme

/*
 * The phosphor dashboard (chosen as mockup #110: the #18 accent-bento grid x the #108 retro terminal):
 * a left icon rail, a blinking green terminal banner, a 2x2 grid of cells and a floating pill nav, all in
 * green-on-black CRT phosphor. Every control routes through [HomeRouter] like the drawer's quick-action strip.
 */

// CRT phosphor palette (the dashboard's own accent; the app theme stays as it is).
private val Phosphor = Color(0xFFA3E635)
private val PhosphorDim = Color(0xFF6FBF6F)
private val PhosBg = Color(0xFF0A120A)
private val PhosBorder = Color(0xFF1F3A1F)
private val PhosShadow = Color(0xFF061006)
private val NearBlack = Color(0xFF0A0A0B)
private val RailBg = Color(0xFF101012)
private val PillBg = Color(0xFF17171A)
private val Line = Color(0xFF2A2A2E)

/** The launch screen: rail + terminal banner + four cells + pill nav, in phosphor green. */
@Composable
fun HomeScreen(
    onRoute: (HomeLinks.Target) -> Unit,
    modifier: Modifier = Modifier,
) {
    val blink = rememberInfiniteTransition(label = "phosCursor")
    val cursorAlpha by blink.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(530, easing = LinearEasing), RepeatMode.Reverse),
        label = "phosCursorAlpha",
    )

    Box(
        modifier
            .fillMaxSize()
            .background(NearBlack)
    ) {
        Row(Modifier.fillMaxSize()) {
            HomeRail(onRoute)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp)
            ) {
                HomeHeader(onRoute)
                TerminalBanner(cursorAlpha, Modifier.padding(top = 10.dp))
                CellsGrid(onRoute, Modifier.padding(top = 10.dp))
                Spacer(Modifier.weight(1f))
            }
        }
        HomePillNav(onRoute, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
    }
}

@Composable
private fun HomeHeader(onRoute: (HomeLinks.Target) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(26.dp)) { drawRobot() }
        Column(Modifier.padding(start = 8.dp)) {
            Text(L.home.screen.aishub, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFAFAFA))
            Text(
                L.home.screen.allSystemsGreenDashboardOnline,
                fontSize = 9.5.sp,
                color = Phosphor,
                fontFamily = FontFamily.Monospace
            )
        }
        Spacer(Modifier.weight(1f))
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(RailBg)
                .border(1.dp, Line, RoundedCornerShape(8.dp))
                .clickable { onRoute(HomeLinks.Target.Settings()) }
                .semantics { contentDescription = L.home.screen.openSettings },
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.ic_home_settings),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                colorFilter = ColorFilter.tint(PhosphorDim)
            )
        }
    }
}

/** The #108 terminal block: scanlines, boot lines and a blinking cursor. */
@Composable
private fun TerminalBanner(cursorAlpha: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .drawBehind {
                // CRT scanlines over the whole block
                val stripe = 2.dp.toPx()
                val step = 4.dp.toPx()
                var y = 0f
                while (y < size.height) {
                    drawRect(Color.Black.copy(alpha = 0.16f), topLeft = Offset(0f, y), size = Size(size.width, stripe))
                    y += step
                }
            }
            .shadow(4.dp, RoundedCornerShape(5.dp), clip = false, spotColor = PhosShadow)
            .clip(RoundedCornerShape(5.dp))
            .background(PhosBg)
            .border(2.dp, PhosBorder, RoundedCornerShape(5.dp))
            .padding(horizontal = 9.dp, vertical = 8.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                L.home.screen.aishubTerminalV1,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = Phosphor,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(PhosBorder))
            Text(L.home.screen.loadChat, fontSize = 10.sp, color = Phosphor, fontFamily = FontFamily.Monospace)
            Text(L.home.screen.modelQwen34b, fontSize = 10.sp, color = Phosphor, fontFamily = FontFamily.Monospace)
            Text(L.home.screen.statusUncensored, fontSize = 10.sp, color = Phosphor, fontFamily = FontFamily.Monospace)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L.home.screen.ready, fontSize = 10.sp, color = Phosphor, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.size(4.dp))
                Box(
                    Modifier
                        .size(width = 5.dp, height = 10.dp)
                        .background(Phosphor.copy(alpha = cursorAlpha))
                )
            }
        }
    }
}

/** The #18 four cells (Chat / Create / Tools / Models) in phosphor skin, each a real destination. */
@Composable
private fun CellsGrid(onRoute: (HomeLinks.Target) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhosCell(
                title = L.home.screen.chat,
                line = L.home.screen.resumeLastSession,
                action = L.home.screen.start,
                onClick = { onRoute(HomeLinks.Target.OpenPage(HomeLinks.Page.CHAT)) },
                modifier = Modifier.weight(1f)
            )
            PhosCell(
                title = L.home.screen.create,
                line = L.home.screen.imageVideoCode,
                action = L.home.screen.open,
                onClick = { onRoute(HomeLinks.Target.NewChat(null)) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhosCell(
                title = L.home.screen.tools,
                line = L.home.screen.ghidraJadxReady,
                action = L.home.screen.run,
                onClick = { onRoute(HomeLinks.Target.Settings("REA")) },
                modifier = Modifier.weight(1f)
            )
            PhosCell(
                title = L.home.screen.models,
                line = L.home.screen.qwen34bUncensored,
                action = L.home.screen.load,
                onClick = { onRoute(HomeLinks.Target.Settings("OFFLINE_AI")) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PhosCell(
    title: String,
    line: String,
    action: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .drawBehind { drawRect(PhosShadow, topLeft = Offset(3.dp.toPx(), 3.dp.toPx())) }
            .clip(RoundedCornerShape(5.dp))
            .background(PhosBg)
            .border(2.dp, PhosBorder, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp)
            .semantics { contentDescription = title },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Phosphor, fontFamily = FontFamily.Monospace)
                Text(line, fontSize = 9.5.sp, color = PhosphorDim, fontFamily = FontFamily.Monospace)
                Box(
                    Modifier
                        .padding(top = 2.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Phosphor)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(action, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = PhosBg, fontFamily = FontFamily.Monospace)
                }
            }
        }
    )
}

@Composable
private fun HomeRail(onRoute: (HomeLinks.Target) -> Unit) {
    Column(
        Modifier
            .fillMaxHeight()
            .width(48.dp)
            .background(RailBg)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RailItem(R.drawable.ic_home_circle, L.home.screen.dashboard, active = true, onClick = null)
        RailItem(R.drawable.ic_home_chat, L.home.screen.openChat, active = false,
            onClick = { onRoute(HomeLinks.Target.OpenPage(HomeLinks.Page.CHAT)) })
        RailItem(R.drawable.ic_home_add_chat, L.home.screen.startANewChat, active = false,
            onClick = { onRoute(HomeLinks.Target.NewChat(null)) })
        RailItem(R.drawable.ic_home_terminal, L.home.screen.openReverseEngineeringTools, active = false,
            onClick = { onRoute(HomeLinks.Target.Settings("REA")) })
        RailItem(R.drawable.ic_home_apps, L.home.screen.openOfflineModels, active = false,
            onClick = { onRoute(HomeLinks.Target.Settings("OFFLINE_AI")) })
        Spacer(Modifier.weight(1f))
        RailItem(R.drawable.ic_home_settings, L.home.screen.openSettings, active = false,
            onClick = { onRoute(HomeLinks.Target.Settings()) })
    }
}

@Composable
private fun RailItem(glyph: Int, cd: String, active: Boolean, onClick: (() -> Unit)?) {
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(if (active) Phosphor.copy(alpha = 0.16f) else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = cd },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(glyph),
            contentDescription = null,
            modifier = Modifier.size(17.dp),
            colorFilter = ColorFilter.tint(if (active) Phosphor else PhosphorDim)
        )
    }
}

/** The floating pill nav of #18/#110: home · chat · new · terminal · settings. */
@Composable
private fun HomePillNav(onRoute: (HomeLinks.Target) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .shadow(10.dp, CircleShape, clip = false, spotColor = Color.Black)
            .clip(CircleShape)
            .background(PillBg)
            .border(1.dp, Line, CircleShape)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RailItem(R.drawable.ic_home_circle, L.home.screen.dashboard, active = true, onClick = null)
        RailItem(R.drawable.ic_home_chat, L.home.screen.openChat, active = false,
            onClick = { onRoute(HomeLinks.Target.OpenPage(HomeLinks.Page.CHAT)) })
        RailItem(R.drawable.ic_home_add, L.home.screen.startANewChat, active = false,
            onClick = { onRoute(HomeLinks.Target.NewChat(null)) })
        RailItem(R.drawable.ic_home_terminal, L.home.screen.openTheTerminal, active = false,
            onClick = { onRoute(HomeLinks.Target.OpenPage(HomeLinks.Page.TERMINAL)) })
        RailItem(R.drawable.ic_home_settings, L.home.screen.openSettings, active = false,
            onClick = { onRoute(HomeLinks.Target.Settings()) })
    }
}

/** The little white robot of the mockups: rounded head, two eyes, red mouth. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRobot() {
    val w = size.width
    val h = size.height
    drawLine(Color(0xFFC9C9C9), Offset(w / 2f, 0f), Offset(w / 2f, h * 0.1f), strokeWidth = w * 0.07f)
    drawCircle(Color(0xFFC9C9C9), radius = w * 0.06f, center = Offset(w / 2f, h * 0.06f))
    drawRoundRect(
        Color(0xFFF2F2F2),
        topLeft = Offset(0f, h * 0.1f),
        size = Size(w, h * 0.88f),
        cornerRadius = CornerRadius(w * 0.24f, w * 0.24f)
    )
    val eye = w * 0.085f
    drawCircle(Color(0xFF171717), eye, Offset(w * 0.32f, h * 0.46f))
    drawCircle(Color(0xFF171717), eye, Offset(w * 0.68f, h * 0.46f))
    drawRoundRect(
        Color(0xFFF43F5E),
        topLeft = Offset(w * 0.3f, h * 0.68f),
        size = Size(w * 0.4f, h * 0.09f),
        cornerRadius = CornerRadius(h * 0.045f, h * 0.045f)
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 740)
@Composable
private fun HomeScreenPreview() {
    GeminiTheme { HomeScreen(onRoute = {}) }
}
