package com.aishub.ui.components

import android.content.Context
import android.content.SharedPreferences
import android.view.Choreographer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Animated icons: every icon moves the way the thing it stands for works — the gear turns, the rocket takes off, the
 * download arrow drops, the bug crawls, the terminal cursor blinks, the paw hops… Each icon plays its short move, rests,
 * and plays it again; icons start at different times so a page never moves in lockstep.
 * Settings → Appearance → Animated icons turns them all off (they then draw as plain icons).
 */
enum class IconMotion {
    SPIN, SPIN_STEP, REWIND, WOBBLE, SWING, HAMMER, BOUNCE, PULSE, HEARTBEAT, FLOAT, RISE, DROP, SHAKE, BLINK, TYPE,
    FLIP, TILT, ROCKET, TWINKLE, FLASH, CRAWL, SLIDE, NOD, REV, TAP, GLOW, BREATHE, PUZZLE, TALK, KEY, SHINE, JIGGLE,
    SWIRL, ENTER, EYE, NONE
}

/** The on/off switch for animated icons (on by default), saved in the app's preferences. */
object IconMotionPrefs {
    private const val KEY = "animated_icons"
    private var sp: SharedPreferences? = null
    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> get() = _enabled

    fun init(context: Context) {
        if (sp != null) return
        val p = context.applicationContext.getSharedPreferences("aishub_icon_motion", Context.MODE_PRIVATE)
        sp = p
        _enabled.value = p.getBoolean(KEY, true)
    }

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        sp?.edit()?.putBoolean(KEY, on)?.apply()
    }
}

/** The move that fits an icon, picked by the icon's name ("Outlined.Palette" → Palette). */
fun motionFor(icon: ImageVector): IconMotion = motionForName(icon.name.substringAfterLast('.'))

fun motionForName(name: String): IconMotion = when (name) {
    // turning things
    "Settings", "Api", "Refresh", "Sync", "Autorenew", "Cached", "Loop", "Timer", "Schedule", "AccessTime",
    "Update", "SettingsSuggest", "Build" -> IconMotion.SPIN_STEP
    "Hub", "Language", "Public", "Explore", "Cyclone", "DataUsage", "Toys" -> IconMotion.SPIN
    "History", "Restore", "Undo", "Replay", "RestartAlt" -> IconMotion.REWIND
    // making / editing
    "Palette", "Brush", "ColorLens", "FormatPaint", "Edit", "EditNote", "Create", "Draw", "Search", "ManageSearch" -> IconMotion.WOBBLE
    "Handyman", "Construction", "Hardware", "Gavel" -> IconMotion.HAMMER
    "Science", "Biotech", "Coffee", "LocalDrink" -> IconMotion.SWIRL
    // hanging / swinging
    "Cable", "Notifications", "NotificationsActive", "NotificationsNone", "Link", "Attachment", "AttachFile", "Label" -> IconMotion.SWING
    // living things
    "Pets", "Info", "Group", "People", "Groups", "EmojiEmotions", "Mood", "Celebration", "SportsEsports" -> IconMotion.BOUNCE
    "SmartToy", "Android", "Person", "Face", "AccountCircle", "SupportAgent" -> IconMotion.TILT
    "BugReport", "PestControl" -> IconMotion.CRAWL
    "Visibility", "RemoveRedEye", "Preview" -> IconMotion.EYE
    // talking
    "RecordVoiceOver", "HeadsetMic", "Headset", "Mic", "MicNone", "KeyboardVoice", "VolumeUp", "Campaign",
    "ChatBubbleOutline", "ChatBubble", "Chat", "Forum", "Message", "Sms", "GraphicEq" -> IconMotion.TALK
    // moving data
    "Backup", "CloudUpload", "Upload", "FileUpload", "Publish", "OpenInBrowser", "OpenInNew", "IosShare", "Share" -> IconMotion.RISE
    "SystemUpdateAlt", "Download", "CloudDownload", "FileDownload", "GetApp", "Downloading", "InstallMobile" -> IconMotion.DROP
    "Cloud", "CloudOff", "CloudQueue", "CloudDone", "Image", "Photo", "Email", "Mail", "Air", "Satellite" -> IconMotion.FLOAT
    "RocketLaunch", "Rocket", "Send", "Flight", "FlightTakeoff" -> IconMotion.ROCKET
    "Login", "Input", "ArrowForward", "East", "DoubleArrow", "Logout", "ExitToApp" -> IconMotion.ENTER
    // screens and machines
    "Computer", "DesktopWindows", "DesktopMac", "Laptop", "Tv", "Monitor", "Devices", "Memory", "Battery5Bar",
    "BatteryFull", "Lightbulb", "LightMode", "DarkMode", "Brightness6" -> IconMotion.GLOW
    "Terminal", "Dns", "Storage", "Router", "Keyboard" -> IconMotion.BLINK
    "Code", "DataObject", "Javascript", "Html", "Css", "Integration", "IntegrationInstructions" -> IconMotion.TYPE
    "PhonelinkSetup", "PhoneAndroid", "Smartphone", "PhoneIphone", "Vibration", "Phone", "Call", "Delete",
    "DeleteOutline", "Warning", "ErrorOutline", "Error", "ReportProblem" -> IconMotion.SHAKE
    "TouchApp", "AdsClick", "Mouse", "PanTool", "BackHand", "FrontHand" -> IconMotion.TAP
    "Speed" -> IconMotion.REV
    // safety
    "Security", "Shield", "Lock", "LockOpen", "VerifiedUser", "GppGood", "AdminPanelSettings", "PrivacyTip" -> IconMotion.SHINE
    "HealthAndSafety", "Favorite", "FavoriteBorder", "MonitorHeart", "LocalHospital" -> IconMotion.HEARTBEAT
    "Key", "VpnKey", "Password", "Fingerprint" -> IconMotion.KEY
    // sparkle and energy
    "AutoAwesome", "Star", "StarOutline", "AutoFixHigh", "NewReleases", "WorkspacePremium", "EmojiObjects" -> IconMotion.TWINKLE
    "Bolt", "FlashOn", "ElectricBolt", "OfflineBolt", "Power", "PowerSettingsNew" -> IconMotion.FLASH
    // tiles, folders, pieces
    "Widgets", "GridView", "Apps", "Dashboard", "Layers", "ViewModule", "Category" -> IconMotion.JIGGLE
    "Extension" -> IconMotion.PUZZLE
    "FolderShared", "Folder", "FolderOpen", "FolderZip", "Inventory2", "Archive", "Inbox", "Description" -> IconMotion.NOD
    "Translate", "SwapHoriz", "SwapVert", "Flip", "CompareArrows" -> IconMotion.FLIP
    "Tune", "DragIndicator", "Sort", "FilterList", "Equalizer", "LinearScale" -> IconMotion.SLIDE
    "AccountTree", "Wifi", "Bluetooth", "Sensors", "Radar", "Podcasts", "Cast", "Hotspot", "PlayCircle",
    "PlayArrow", "Videocam", "Movie" -> IconMotion.PULSE
    "Check", "CheckCircle", "Done", "DoneAll", "TaskAlt" -> IconMotion.PULSE
    else -> IconMotion.BREATHE
}

/** Length of one loop (the move, then a rest) in ms. Steady moves (spin, float, glow, breathe) use the whole loop. */
private fun periodOf(m: IconMotion): Int = when (m) {
    IconMotion.SPIN -> 6000
    IconMotion.FLOAT, IconMotion.GLOW -> 2600
    IconMotion.BREATHE -> 2800
    IconMotion.BLINK -> 1800
    else -> 2700
}

/** Moves that run all the time (no rest in the loop). */
private fun isSteady(m: IconMotion) = m == IconMotion.SPIN || m == IconMotion.FLOAT || m == IconMotion.GLOW || m == IconMotion.BREATHE

/** Part of the loop the move takes (the rest of the loop the icon sits still). */
private const val ACT = 0.5f

private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }

/** Overshoots a little before settling: a springy 0 → 1. */
private fun backOut(x: Float): Float {
    val c = x.coerceIn(0f, 1f) - 1f
    val s = 2.2f
    return 1f + c * c * ((s + 1f) * c + s)
}

/** 0 → 1 → 0 inside the move, 0 while resting. */
private fun bump(p: Float, a: Float = ACT): Float = if (p < 0f || p >= a) 0f else sin(PI.toFloat() * p / a)

/** A swing that dies out: [cycles] back-and-forths inside the move, 0 while resting. */
private fun wave(p: Float, cycles: Float, a: Float = ACT): Float {
    if (p < 0f || p >= a) return 0f
    val q = p / a
    return sin(2f * PI.toFloat() * cycles * q) * (1f - q)
}

private val TAU = (2 * PI).toFloat()

/** How "lit" the icon is at [p]: 0 at rest, up to 1 at the peak of its move (the tile glows with it). */
fun iconEnergy(m: IconMotion, p: Float): Float = when {
    m == IconMotion.NONE -> 0f
    isSteady(m) -> 0.35f + 0.35f * (0.5f + 0.5f * sin(TAU * p))
    else -> bump(p)
}

/** Sets the layer's transform for [m] at loop position [p] (0..1). */
fun GraphicsLayerScope.applyIconMotion(m: IconMotion, p: Float) {
    val px = 1.dp.toPx()
    when (m) {
        IconMotion.SPIN -> { rotationZ = p * 360f; val s = 1f + 0.08f * sin(TAU * p * 2f); scaleX = s; scaleY = s }
        IconMotion.SPIN_STEP -> { rotationZ = if (p < ACT) 360f * backOut(p / ACT) else 0f; val s = 1f + 0.22f * bump(p); scaleX = s; scaleY = s }
        IconMotion.REWIND -> { rotationZ = if (p < ACT) -360f * backOut(p / ACT) else 0f; val s = 1f + 0.18f * bump(p); scaleX = s; scaleY = s }
        IconMotion.WOBBLE -> { rotationZ = 26f * wave(p, 2.5f); val s = 1f + 0.18f * bump(p); scaleX = s; scaleY = s }
        IconMotion.SWING -> { transformOrigin = TransformOrigin(0.5f, 0f); rotationZ = 34f * wave(p, 3f) }
        IconMotion.HAMMER -> {
            transformOrigin = TransformOrigin(0.15f, 0.9f)
            // lift, strike, rebound, strike again
            rotationZ = if (p < ACT) {
                val q = p / ACT
                when {
                    q < 0.3f -> -40f * ease(q / 0.3f)
                    q < 0.4f -> -40f + 50f * ease((q - 0.3f) / 0.1f)
                    q < 0.6f -> 10f - 35f * ease((q - 0.4f) / 0.2f)
                    q < 0.7f -> -25f + 33f * ease((q - 0.6f) / 0.1f)
                    else -> 8f * (1f - ease((q - 0.7f) / 0.3f))
                }
            } else 0f
        }
        IconMotion.BOUNCE -> {
            val q = p / ACT
            val hop = if (p < ACT) abs(sin(TAU * q * 1.5f)) * (1f - 0.5f * q) else 0f
            translationY = -8f * px * hop
            transformOrigin = TransformOrigin(0.5f, 1f)
            // squash on landing, stretch in the air
            val squash = if (p < ACT && hop < 0.25f) (0.25f - hop) * 1.2f else 0f
            scaleY = 1f + 0.12f * hop - squash
            scaleX = 1f - 0.06f * hop + squash
        }
        IconMotion.PULSE -> { val s = 1f + 0.32f * bump(p) * (1f + 0.3f * sin(TAU * 3f * p / ACT)); scaleX = s; scaleY = s }
        IconMotion.HEARTBEAT -> {
            val s = 1f + 0.34f * (bump(p, 0.12f) + bump(p - 0.17f, 0.14f) * 0.85f)
            scaleX = s; scaleY = s
        }
        IconMotion.FLOAT -> { translationY = 3.6f * px * sin(TAU * p); translationX = 1.4f * px * cos(TAU * p); rotationZ = 6f * sin(TAU * p) }
        IconMotion.RISE, IconMotion.DROP -> {
            val dir = if (m == IconMotion.RISE) -1f else 1f
            val h = ACT * 0.45f
            when {
                p < h -> { val q = ease(p / h); translationY = dir * 12f * px * q; alpha = 1f - q; scaleY = 1f + 0.2f * q }
                p < ACT -> {
                    val q = (p - h) / (ACT - h)
                    translationY = -dir * 12f * px * (1f - backOut(q)); alpha = ease(q * 1.5f)
                }
                else -> {}
            }
        }
        IconMotion.SHAKE -> {
            val on = if (p < ACT * 0.8f) (1f - p / (ACT * 0.8f)) else 0f
            translationX = 2.8f * px * sin(TAU * 11f * p / ACT) * on
            rotationZ = 12f * sin(TAU * 11f * p / ACT + 1.2f) * on
            val s = 1f + 0.1f * on; scaleX = s; scaleY = s
        }
        IconMotion.BLINK -> {
            val off = p < 0.6f && ((p / 0.1f).toInt() % 2 == 1)
            alpha = if (off) 0.2f else 1f
            val s = if (off) 0.92f else 1f + 0.08f * bump(p, 0.6f); scaleX = s; scaleY = s
        }
        IconMotion.TYPE -> { scaleX = 1f + 0.32f * abs(wave(p, 2.5f)); translationX = 1.2f * px * wave(p, 5f); scaleY = 1f + 0.1f * bump(p) }
        IconMotion.FLIP -> { cameraDistance = 10f * density; rotationY = if (p < ACT) 360f * backOut(p / ACT) else 0f; val s = 1f + 0.15f * bump(p); scaleX = s; scaleY = s }
        IconMotion.TILT -> {
            transformOrigin = TransformOrigin(0.5f, 0.9f); rotationZ = 22f * wave(p, 2f)
            translationY = -2.5f * px * bump(p); val s = 1f + 0.12f * bump(p); scaleX = s; scaleY = s
        }
        IconMotion.ROCKET -> {
            val h = ACT * 0.55f
            when {
                p < h -> {
                    val q = p / h
                    // rumble on the pad, then blast off up and to the right
                    val lift = if (q < 0.3f) 0f else ((q - 0.3f) / 0.7f).let { it * it }
                    translationX = 14f * px * lift + 1.2f * px * sin(80f * q) * (1f - lift)
                    translationY = -14f * px * lift + 0.6f * px * cos(70f * q) * (1f - lift)
                    alpha = 1f - lift
                    val s = 1f + 0.15f * (1f - lift) * ease(q / 0.3f); scaleX = s; scaleY = s
                }
                p < ACT -> {
                    val q = (p - h) / (ACT - h)
                    val e = backOut(q)
                    translationX = -10f * px * (1f - e); translationY = 10f * px * (1f - e); alpha = ease(q * 1.6f)
                }
                else -> {}
            }
        }
        IconMotion.TWINKLE -> { val b = bump(p); scaleX = 1f + 0.4f * b; scaleY = 1f + 0.4f * b; rotationZ = if (p < ACT) 180f * ease(p / ACT) else 0f }
        IconMotion.FLASH -> {
            val flick = p < ACT && (((p / ACT) * 8f).toInt() % 2 == 1)
            alpha = if (flick) 0.25f else 1f
            val s = 1f + 0.3f * bump(p); scaleX = s; scaleY = s
            translationX = if (flick) 1f * px else 0f
        }
        IconMotion.CRAWL -> {
            val on = if (p < ACT) 1f else 0f
            translationX = 4.5f * px * sin(TAU * 2f * p / ACT) * on
            translationY = -1.2f * px * abs(sin(TAU * 6f * p / ACT)) * on
            rotationZ = 16f * sin(TAU * 4f * p / ACT) * on
        }
        IconMotion.SLIDE -> { translationX = 5f * px * wave(p, 2.5f); scaleX = 1f + 0.15f * abs(wave(p, 2.5f)) }
        IconMotion.NOD -> {
            transformOrigin = TransformOrigin(0.5f, 1f)
            val b = bump(p, ACT / 2f) + bump(p - ACT / 2f, ACT / 2f)
            scaleY = 1f - 0.28f * b; scaleX = 1f + 0.14f * b
        }
        IconMotion.REV -> {
            // revs up to the right, wobbles back
            rotationZ = if (p < ACT) { val q = p / ACT; 45f * sin(PI.toFloat() * ease(q)) + 8f * sin(TAU * 6f * q) * (1f - q) } else 0f
            val s = 1f + 0.12f * bump(p); scaleX = s; scaleY = s
        }
        IconMotion.TAP -> {
            val b = bump(p, 0.12f) + bump(p - 0.18f, 0.12f)
            val s = 1f - 0.26f * b; scaleX = s; scaleY = s; translationY = 2.5f * px * b
            rotationZ = -10f * b
        }
        IconMotion.GLOW -> {
            alpha = 0.5f + 0.5f * (0.5f + 0.5f * cos(TAU * p))
            val s = 1f + 0.1f * (0.5f + 0.5f * cos(TAU * p)); scaleX = s; scaleY = s
        }
        IconMotion.BREATHE -> { val s = 1f + 0.12f * sin(TAU * p); scaleX = s; scaleY = s; rotationZ = 5f * sin(TAU * p * 0.5f) }
        IconMotion.PUZZLE -> {
            val h = ACT / 2f
            when {
                p < h -> { val q = ease(p / h); translationX = -8f * px * q; translationY = -3f * px * q; rotationZ = -25f * q }
                p < ACT -> {
                    val q = backOut((p - h) / h)
                    translationX = -8f * px * (1f - q); translationY = -3f * px * (1f - q); rotationZ = -25f * (1f - q)
                    val s = 1f + 0.25f * bump(p - h, h); scaleX = s; scaleY = s
                }
                else -> {}
            }
        }
        IconMotion.TALK -> {
            val s = 1f + 0.22f * (if (p < ACT) abs(sin(TAU * 2.5f * p / ACT)) else 0f); scaleX = s; scaleY = s
            rotationZ = 8f * wave(p, 2.5f)
        }
        IconMotion.KEY -> {
            rotationZ = if (p < ACT) -70f * sin(PI.toFloat() * ease(p / ACT)) else 0f
            translationX = 2f * px * bump(p); val s = 1f + 0.15f * bump(p); scaleX = s; scaleY = s
        }
        IconMotion.SHINE -> { cameraDistance = 10f * density; rotationY = 50f * wave(p, 1.5f); val s = 1f + 0.2f * bump(p); scaleX = s; scaleY = s }
        IconMotion.JIGGLE -> { rotationZ = 16f * wave(p, 3.5f); val s = 1f - 0.2f * bump(p, ACT / 2f) + 0.2f * bump(p - ACT / 2f, ACT / 2f); scaleX = s; scaleY = s }
        IconMotion.SWIRL -> { transformOrigin = TransformOrigin(0.5f, 0.95f); rotationZ = 22f * wave(p, 3f); val s = 1f + 0.1f * bump(p); scaleX = s; scaleY = s }
        IconMotion.ENTER -> {
            val h = ACT * 0.45f
            when {
                p < h -> { val q = ease(p / h); translationX = 11f * px * q; alpha = 1f - q; scaleX = 1f + 0.25f * q }
                p < ACT -> { val q = (p - h) / (ACT - h); translationX = -11f * px * (1f - backOut(q)); alpha = ease(q * 1.5f) }
                else -> {}
            }
        }
        IconMotion.EYE -> {
            val blink = bump(p, 0.1f) + bump(p - 0.16f, 0.1f)
            scaleY = 1f - 0.92f * blink
            translationX = 2f * px * (if (p in 0.3f..0.45f) sin(TAU * (p - 0.3f) / 0.15f) else 0f)
        }
        IconMotion.NONE -> {}
    }
}

/**
 * The extra sparkle drawn around a moving icon (not turned with it): rings, sparks, sound waves, rocket smoke,
 * a dot orbiting a turning icon, speed lines, impact bursts… [r] is the icon's half size.
 */
fun DrawScope.drawIconEffects(m: IconMotion, p: Float, tint: Color) {
    val c = center
    val r = size.minDimension / 2f
    val stroke = 1.6.dp.toPx()
    val q = (p / ACT).coerceIn(0f, 1f)
    val acting = p < ACT
    fun ring(t: Float, from: Float = 0.8f, to: Float = 1.9f, a: Float = 0.55f) {
        if (t <= 0f || t >= 1f) return
        drawCircle(tint.copy(alpha = a * (1f - t)), radius = r * (from + (to - from) * t), center = c, style = Stroke(stroke * (1.4f - t)))
    }
    fun spark(x: Float, y: Float, s: Float) {
        if (s <= 0f) return
        val len = r * 0.42f * s
        val col = tint.copy(alpha = (0.95f * s).coerceIn(0f, 1f))
        val o = Offset(c.x + x * r, c.y + y * r)
        drawLine(col, Offset(o.x - len, o.y), Offset(o.x + len, o.y), stroke, StrokeCap.Round)
        drawLine(col, Offset(o.x, o.y - len), Offset(o.x, o.y + len), stroke, StrokeCap.Round)
        drawCircle(col, radius = stroke * 0.9f * s, center = o)
    }
    fun burst(t: Float, rays: Int = 8, a: Float = 0.8f) {
        if (t <= 0f || t >= 1f) return
        val col = tint.copy(alpha = a * (1f - t))
        for (i in 0 until rays) {
            val ang = TAU * i / rays + 0.3f
            val d0 = r * (1.05f + 0.6f * t)
            val d1 = d0 + r * 0.35f * (1f - t)
            drawLine(col, Offset(c.x + cos(ang) * d0, c.y + sin(ang) * d0), Offset(c.x + cos(ang) * d1, c.y + sin(ang) * d1), stroke, StrokeCap.Round)
        }
    }
    when (m) {
        IconMotion.PULSE, IconMotion.FLIP, IconMotion.SHINE -> { if (acting) { ring(q * 1.3f); ring(q * 1.3f - 0.3f) } }
        IconMotion.HEARTBEAT -> { ring(p / 0.35f, a = 0.7f); ring((p - 0.17f) / 0.35f, a = 0.6f) }
        IconMotion.GLOW, IconMotion.BREATHE -> ring((p * 1.25f) % 1f, from = 0.9f, to = 1.7f, a = 0.35f)
        IconMotion.TALK -> if (acting) {
            // sound waves out of both sides
            for (k in 0..2) {
                val t = (q * 1.6f - k * 0.25f)
                if (t in 0f..1f) {
                    val rr = r * (1.0f + 0.35f * k + 0.25f * t)
                    val col = tint.copy(alpha = 0.75f * (1f - t))
                    drawArc(col, -40f, 80f, false, Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2), style = Stroke(stroke, cap = StrokeCap.Round))
                    drawArc(col, 140f, 80f, false, Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2), style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
        }
        IconMotion.TWINKLE, IconMotion.FLASH, IconMotion.KEY -> if (acting) {
            spark(-1.05f, -0.85f, bump(q, 0.6f))
            spark(1.05f, -0.55f, bump(q - 0.2f, 0.6f))
            spark(0.8f, 1.0f, bump(q - 0.4f, 0.6f))
        }
        IconMotion.SPIN, IconMotion.SPIN_STEP, IconMotion.REWIND, IconMotion.REV -> {
            // a dot (and its fading tail) orbiting the icon
            val dir = if (m == IconMotion.REWIND) -1f else 1f
            val base = when (m) {
                IconMotion.SPIN -> p * TAU * 2f
                else -> if (acting) dir * TAU * ease(q) else 0f
            } - PI.toFloat() / 2f
            val a = if (m == IconMotion.SPIN) 0.85f else bump(p) * 0.95f
            if (a > 0.02f) for (k in 0..4) {
                val ang = base - dir * k * 0.22f
                val rr = r * 1.32f
                drawCircle(tint.copy(alpha = a * (1f - k / 5f)), radius = stroke * (1.3f - k * 0.18f), center = Offset(c.x + cos(ang) * rr, c.y + sin(ang) * rr))
            }
        }
        IconMotion.ROCKET -> if (acting) {
            // smoke puffs left behind at the launch spot
            for (k in 0..3) {
                val t = (q * 1.8f - k * 0.18f)
                if (t in 0f..1f) {
                    val d = r * (0.6f + 0.9f * t)
                    drawCircle(tint.copy(alpha = 0.55f * (1f - t)), radius = r * (0.12f + 0.2f * t), center = Offset(c.x - d * 0.7f + k * 2f, c.y + d * 0.7f))
                }
            }
        }
        IconMotion.RISE, IconMotion.DROP -> if (acting) {
            val dir = if (m == IconMotion.RISE) -1f else 1f
            for (k in 0..2) {
                val t = (q * 1.5f - k * 0.2f)
                if (t in 0f..1f) {
                    val x = c.x + (k - 1) * r * 0.9f
                    val y0 = c.y - dir * r * 0.9f + dir * r * 2.0f * t
                    drawLine(tint.copy(alpha = 0.7f * (1f - t)), Offset(x, y0), Offset(x, y0 + dir * r * 0.4f), stroke, StrokeCap.Round)
                }
            }
        }
        IconMotion.BOUNCE, IconMotion.TAP, IconMotion.NOD, IconMotion.PUZZLE, IconMotion.JIGGLE -> {
            if (acting) burst((q - 0.45f) / 0.5f, a = 0.75f)
        }
        IconMotion.HAMMER -> if (acting) { burst((q - 0.4f) / 0.3f, 6); burst((q - 0.7f) / 0.3f, 6, 0.6f) }
        IconMotion.SHAKE, IconMotion.CRAWL -> if (acting) {
            // little vibration marks on both sides
            val a = 0.7f * bump(q, 1f)
            for (side in listOf(-1f, 1f)) for (k in 0..1) {
                val x = c.x + side * r * (1.25f + 0.3f * k)
                val on = ((q * 12f).toInt() + k) % 2 == 0
                if (on) drawLine(tint.copy(alpha = a), Offset(x, c.y - r * 0.35f), Offset(x, c.y + r * 0.35f), stroke, StrokeCap.Round)
            }
        }
        IconMotion.BLINK -> {
            // a cursor bar under the icon
            if (p < 0.6f && ((p / 0.1f).toInt() % 2 == 0)) {
                drawLine(tint.copy(alpha = 0.85f), Offset(c.x + r * 0.95f, c.y + r * 0.2f), Offset(c.x + r * 0.95f, c.y + r * 1.0f), stroke * 1.2f, StrokeCap.Round)
            }
        }
        IconMotion.TYPE -> if (acting) {
            // typing dots
            for (k in 0..2) {
                val s = bump(q - k * 0.18f, 0.5f)
                if (s > 0f) drawCircle(tint.copy(alpha = 0.9f * s), radius = stroke * 1.1f * s, center = Offset(c.x - r * 0.5f + k * r * 0.5f, c.y + r * 1.3f))
            }
        }
        IconMotion.SLIDE, IconMotion.ENTER -> if (acting) {
            // speed lines trailing on the left
            val a = 0.7f * bump(q, 1f)
            for (k in 0..2) {
                val y = c.y + (k - 1) * r * 0.5f
                val len = r * (0.35f + 0.25f * ((k + 1) % 2))
                drawLine(tint.copy(alpha = a), Offset(c.x - r * 1.5f, y), Offset(c.x - r * 1.5f + len, y), stroke, StrokeCap.Round)
            }
        }
        IconMotion.SWIRL -> if (acting) {
            // bubbles rising out of the flask
            for (k in 0..2) {
                val t = q * 1.4f - k * 0.22f
                if (t in 0f..1f) drawCircle(
                    tint.copy(alpha = 0.75f * (1f - t)), radius = stroke * (0.8f + 0.6f * t),
                    center = Offset(c.x + (k - 1) * r * 0.35f + sin(t * 9f) * r * 0.12f, c.y - r * (0.6f + 1.0f * t))
                )
            }
        }
        IconMotion.WOBBLE, IconMotion.SWING, IconMotion.TILT -> if (acting) {
            // two swoosh arcs following the swing
            val a = 0.6f * bump(q, 1f)
            val rr = r * 1.35f
            val sweep = 40f
            drawArc(tint.copy(alpha = a), -90f - sweep - 20f, sweep, false, Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2), style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(tint.copy(alpha = a), -90f + 20f, sweep, false, Offset(c.x - rr, c.y - rr), Size(rr * 2, rr * 2), style = Stroke(stroke, cap = StrokeCap.Round))
        }
        IconMotion.FLOAT -> {
            // a soft shadow under the floating icon that shrinks as it rises
            val up = 0.5f + 0.5f * sin(TAU * p)
            drawOval(tint.copy(alpha = 0.25f - 0.12f * up), topLeft = Offset(c.x - r * (0.7f - 0.2f * up), c.y + r * 1.15f), size = Size(r * 2f * (0.7f - 0.2f * up), r * 0.28f))
        }
        IconMotion.EYE -> ring((p - 0.3f) / 0.4f, a = 0.45f)
        IconMotion.NONE -> {}
    }
}

/**
 * One clock for every animated icon: a single Choreographer frame loop advances it, and each icon turns it into its
 * own loop position. Compose's `rememberInfiniteTransition` is not used on purpose — the platform can freeze those
 * when the system animator duration scale is 0 (Accessibility → Remove animations, some battery/gaming modes), which
 * made every icon in the app look dead. Raw frame callbacks ignore that scale.
 *
 * [ms] is the shared frame time in milliseconds; [retain]/[release] keep the loop alive while any icon is composed
 * and recover the callback chain after the app was backgrounded.
 */
internal object IconMotionTicker {
    val ms = mutableLongStateOf(0L)
    private var refs = 0
    private val choreographer by lazy { Choreographer.getInstance() }
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            ms.longValue = frameTimeNanos / 1_000_000L
            // while any icon is composed: keep asking for frames (none arrive while the app has no window)
            if (refs > 0) choreographer.postFrameCallback(this)
        }
    }

    /** An icon started animating: start (or restart) the clock. */
    fun retain() {
        refs++
        // re-post even if a chain was lost while backgrounded — a no-op when one is already queued
        choreographer.removeFrameCallback(frame)
        choreographer.postFrameCallback(frame)
    }

    /** An icon left composition: stop the clock when the last one is gone. */
    fun release() {
        refs--
        if (refs <= 0) {
            refs = 0
            choreographer.removeFrameCallback(frame)
        }
    }
}

/** The loop position for an animated icon (0..1), or null when animation is off or the move is NONE. */
@Composable
fun rememberIconMotionPhase(motion: IconMotion, seed: String, enabled: Boolean = true): State<Float>? {
    val on by IconMotionPrefs.enabled.collectAsState()
    if (!on || !enabled || motion == IconMotion.NONE) return null
    val period = periodOf(motion)
    val offset = remember(seed, period) { (seed.hashCode().toLong() and 0x7fffffff).toInt() % period }
    DisposableEffect(Unit) {
        IconMotionTicker.retain()
        onDispose { IconMotionTicker.release() }
    }
    // derivedStateOf tracks the read of the shared clock, so draw/layer blocks that read .value redraw every frame
    return remember(period, offset) {
        derivedStateOf {
            ((IconMotionTicker.ms.longValue + offset) % period).toFloat() / period
        }
    }
}

/** Modifier that animates any icon/content with [motion] (no-op while animated icons are off). */
@Composable
fun Modifier.iconMotion(motion: IconMotion, seed: String, enabled: Boolean = true, effects: Color? = null): Modifier {
    val phase = rememberIconMotionPhase(motion, seed, enabled) ?: return this
    // the phase is read inside the draw/layer blocks: only those redraw each frame, nothing recomposes
    return this
        .then(if (effects != null) Modifier.drawBehind { drawIconEffects(motion, phase.value, effects) } else Modifier)
        .graphicsLayer { applyIconMotion(motion, phase.value) }
}

/**
 * Drop-in for [Icon] that moves the way the icon's meaning works (see [motionFor]), with its sparkle around it.
 * [motion] overrides the automatic pick; [seed] (default: the icon name) spreads the start times.
 */
@Composable
fun AnimatedIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    motion: IconMotion = motionFor(imageVector),
    seed: String = imageVector.name,
    enabled: Boolean = true,
    effects: Boolean = true
) {
    Icon(imageVector, contentDescription, modifier.iconMotion(motion, seed, enabled, if (effects) tint else null), tint = tint)
}

/**
 * An icon in its soft colored tile (the settings rows' look), fully alive: the icon does its move with its sparkle,
 * the tile lights up and glows around its edge at the peak of the move, and a streak of light sweeps across it.
 */
@Composable
fun AnimatedIconTile(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    tileSize: Dp = 32.dp,
    iconSize: Dp = 19.dp,
    corner: Dp = 9.dp,
    baseAlpha: Float = 0.14f,
    seed: String = icon.name,
    contentDescription: String? = null,
    motion: IconMotion = motionFor(icon)
) {
    val shape = RoundedCornerShape(corner)
    val phase = rememberIconMotionPhase(motion, seed)
    if (phase == null) {
        Box(modifier.size(tileSize).clip(shape).background(tint.copy(alpha = baseAlpha)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, Modifier.size(iconSize), tint = tint)
        }
        return
    }
    Box(
        modifier
            .size(tileSize)
            // glow just outside the tile at the peak of the move
            .drawBehind {
                val e = iconEnergy(motion, phase.value)
                if (e > 0.02f) {
                    val cr = corner.toPx()
                    for (k in 1..3) {
                        val g = k * 1.4.dp.toPx()
                        drawRoundRect(
                            tint.copy(alpha = 0.16f * e / k), topLeft = Offset(-g, -g), size = Size(size.width + 2 * g, size.height + 2 * g),
                            cornerRadius = CornerRadius(cr + g, cr + g)
                        )
                    }
                }
            }
            .clip(shape)
            .drawBehind {
                val p = phase.value
                val e = iconEnergy(motion, p)
                // the tile lights up with the move
                drawRect(tint.copy(alpha = (baseAlpha + 0.2f * e).coerceAtMost(0.5f)))
                // a diagonal streak of light sweeping across once per loop
                val sweep = ((p + 0.85f) % 1f) / 0.3f
                if (sweep in 0f..1f) {
                    val w = size.width
                    val x = -w * 0.6f + sweep * w * 2.2f
                    drawRect(
                        Brush.linearGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.28f), Color.Transparent),
                            start = Offset(x - w * 0.35f, 0f), end = Offset(x + w * 0.35f, size.height * 0.6f)
                        )
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, contentDescription,
            Modifier.size(iconSize)
                .drawBehind { drawIconEffects(motion, phase.value, tint) }
                .graphicsLayer { applyIconMotion(motion, phase.value) },
            tint = tint
        )
    }
}
