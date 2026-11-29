package com.aishub.ui.origami

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aishub.i18n.L

/** Which paper flap of the origami home was tapped. */
enum class OrigamiSection { CHATS, PAGES, SETTINGS }

// Washi-paper palette — the fold home keeps its own paper look in both app themes.
private val PaperCream = Color(0xFFF6F1E7)
private val PaperSakura = Color(0xFFF2B5C4)
private val PaperCrane = Color(0xFFFFFFFF)
private val PaperIndigo = Color(0xFF3A4680)
private val InkDark = Color(0xFF2A2620)

private fun pinkPath(w: Float, h: Float, dy: Float = 0f) = Path().apply {
    moveTo(0f, dy)
    lineTo(w * 0.66f, dy)
    lineTo(0f, h * 0.62f + dy)
    close()
}

private fun cranePath(w: Float, h: Float, dy: Float = 0f) = Path().apply {
    moveTo(w, dy)
    lineTo(w * 0.34f, dy)
    lineTo(w, h * 0.62f + dy)
    close()
}

private fun indigoPath(w: Float, h: Float, dy: Float = 0f) = Path().apply {
    moveTo(0f, h + dy)
    lineTo(w, h + dy)
    lineTo(w * 0.5f, h * 0.40f + dy)
    close()
}

/** Barycentric point-in-triangle test (edge-inclusive) for the flap hit areas. */
private fun inTriangle(
    px: Float,
    py: Float,
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
    cx: Float,
    cy: Float,
): Boolean {
    val d1 = (px - bx) * (ay - by) - (ax - bx) * (py - by)
    val d2 = (px - cx) * (by - cy) - (bx - cx) * (py - cy)
    val d3 = (px - ax) * (cy - ay) - (cx - ax) * (py - ay)
    val hasNeg = (d1 < 0f) || (d2 < 0f) || (d3 < 0f)
    val hasPos = (d1 > 0f) || (d2 > 0f) || (d3 > 0f)
    return !(hasNeg && hasPos)
}

/**
 * The U11 origami-fold home: three paper flaps (sakura / crane white / indigo) meeting at the
 * centre of a washi sheet; tapping a flap unfolds its section. Landing screen of the layout.
 */
@Composable
fun OrigamiHome(
    onSelect: (OrigamiSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PaperCream)
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val x = pos.x
                    val y = pos.y
                    when {
                        inTriangle(x, y, 0f, 0f, w * 0.66f, 0f, 0f, h * 0.62f) ->
                            onSelect(OrigamiSection.CHATS)
                        inTriangle(x, y, w, 0f, w * 0.34f, 0f, w, h * 0.62f) ->
                            onSelect(OrigamiSection.PAGES)
                        inTriangle(x, y, 0f, h, w, h, w * 0.5f, h * 0.40f) ->
                            onSelect(OrigamiSection.SETTINGS)
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // paper drop shadows
            drawPath(pinkPath(w, h, 16f), Color.Black.copy(alpha = 0.15f))
            drawPath(cranePath(w, h, 16f), Color.Black.copy(alpha = 0.15f))
            drawPath(indigoPath(w, h, 16f), Color.Black.copy(alpha = 0.15f))
            // flap fills, back to front
            drawPath(indigoPath(w, h), PaperIndigo)
            drawPath(cranePath(w, h), PaperCrane)
            drawPath(pinkPath(w, h), PaperSakura)
            // fold seams along the free edges
            val seam = Color.Black.copy(alpha = 0.16f)
            drawLine(seam, Offset(w * 0.66f, 0f), Offset(0f, h * 0.62f), strokeWidth = 3f)
            drawLine(seam, Offset(w * 0.34f, 0f), Offset(w, h * 0.62f), strokeWidth = 3f)
            drawLine(seam, Offset(w * 0.5f, h * 0.40f), Offset(0f, h), strokeWidth = 3f)
            drawLine(seam, Offset(w * 0.5f, h * 0.40f), Offset(w, h), strokeWidth = 3f)
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 36.dp, top = 104.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Chat,
                contentDescription = null,
                tint = InkDark,
                modifier = Modifier.size(34.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(L.shell.nav.chats, color = InkDark, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 36.dp, top = 104.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Icon(
                imageVector = Icons.Filled.GridView,
                contentDescription = null,
                tint = InkDark,
                modifier = Modifier.size(34.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(L.shell.nav.pages, color = InkDark, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 112.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(34.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(L.shell.nav.settings, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * The slim paper ribbon pinned to the left edge while inside a section: tap to fold everything
 * back to the origami home. Sits in the screen margin, away from the top bars.
 */
@Composable
fun HomeRibbon(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .width(18.dp)
            .height(56.dp)
            .clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
            .background(PaperIndigo)
            .clickable(onClick = onClick)
            .padding(top = 9.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Icon(
            imageVector = Icons.Filled.Home,
            contentDescription = L.origami.backHome,
            tint = Color.White,
            modifier = Modifier.size(13.dp),
        )
    }
}
