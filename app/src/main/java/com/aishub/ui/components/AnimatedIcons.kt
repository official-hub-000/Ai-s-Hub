package com.aishub.ui.components

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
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
    IconMotion.SPIN -> 9000
    IconMotion.FLOAT, IconMotion.GLOW -> 3200
    IconMotion.BREATHE -> 3600
    IconMotion.BLINK -> 2200
    else -> 3400
}

/** Part of the loop the move takes (the rest of the loop the icon sits still). */
private const val ACT = 0.38f

private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }

/** 0 → 1 → 0 inside the move, 0 while resting. */
private fun bump(p: Float, a: Float = ACT): Float = if (p >= a) 0f else sin(PI.toFloat() * p / a)

/** A swing that dies out: [cycles] back-and-forths inside the move, 0 while resting. */
private fun wave(p: Float, cycles: Float, a: Float = ACT): Float {
    if (p >= a) return 0f
    val q = p / a
    return sin(2f * PI.toFloat() * cycles * q) * (1f - q)
}

/** Sets the layer's transform for [m] at loop position [p] (0..1). */
fun GraphicsLayerScope.applyIconMotion(m: IconMotion, p: Float) {
    val px = 1.dp.toPx()
    when (m) {
        IconMotion.SPIN -> rotationZ = p * 360f
        IconMotion.SPIN_STEP -> rotationZ = if (p < ACT) 360f * ease(p / ACT) else 0f
        IconMotion.REWIND -> rotationZ = if (p < ACT) -360f * ease(p / ACT) else 0f
        IconMotion.WOBBLE -> rotationZ = 16f * wave(p, 2f)
        IconMotion.SWING -> { transformOrigin = TransformOrigin(0.5f, 0f); rotationZ = 22f * wave(p, 2.5f) }
        IconMotion.HAMMER -> {
            transformOrigin = TransformOrigin(0.15f, 0.9f)
            // lift, strike, small rebound
            rotationZ = if (p < ACT) {
                val q = p / ACT
                when {
                    q < 0.45f -> -28f * ease(q / 0.45f)
                    q < 0.6f -> -28f + 34f * ease((q - 0.45f) / 0.15f)
                    else -> 6f * (1f - ease((q - 0.6f) / 0.4f))
                }
            } else 0f
        }
        IconMotion.BOUNCE -> {
            val hop = if (p < ACT) abs(sin(2f * PI.toFloat() * p / ACT)) * (1f - 0.4f * p / ACT) else 0f
            translationY = -4.5f * px * hop
            transformOrigin = TransformOrigin(0.5f, 1f)
            scaleY = 1f - 0.08f * (1f - hop) * (if (p < ACT) 1f else 0f) * bump(p)
        }
        IconMotion.PULSE -> { val s = 1f + 0.16f * bump(p); scaleX = s; scaleY = s }
        IconMotion.HEARTBEAT -> {
            val s = 1f + 0.18f * (bump(p, 0.12f) + if (p in 0.16f..0.3f) bump(p - 0.16f, 0.14f) * 0.8f else 0f)
            scaleX = s; scaleY = s
        }
        IconMotion.FLOAT -> { translationY = 2.2f * px * sin(2f * PI.toFloat() * p); translationX = 0.8f * px * cos(2f * PI.toFloat() * p) }
        IconMotion.RISE, IconMotion.DROP -> {
            val dir = if (m == IconMotion.RISE) -1f else 1f
            val h = ACT / 2f
            when {
                p < h -> { val q = ease(p / h); translationY = dir * 7f * px * q; alpha = 1f - q }
                p < ACT -> { val q = ease((p - h) / h); translationY = -dir * 7f * px * (1f - q); alpha = q }
                else -> { translationY = 0f; alpha = 1f }
            }
        }
        IconMotion.SHAKE -> {
            val on = if (p < ACT * 0.8f) (1f - p / (ACT * 0.8f)) else 0f
            translationX = 1.6f * px * sin(2f * PI.toFloat() * 9f * p / ACT) * on
            rotationZ = 6f * sin(2f * PI.toFloat() * 9f * p / ACT + 1.2f) * on
        }
        IconMotion.BLINK -> alpha = if (p < 0.5f && ((p / 0.125f).toInt() % 2 == 1)) 0.3f else 1f
        IconMotion.TYPE -> { scaleX = 1f + 0.18f * abs(wave(p, 2f)); translationX = 0.6f * px * wave(p, 4f) }
        IconMotion.FLIP -> { cameraDistance = 12f * density; rotationY = if (p < ACT) 360f * ease(p / ACT) else 0f }
        IconMotion.TILT -> { transformOrigin = TransformOrigin(0.5f, 0.9f); rotationZ = 14f * wave(p, 1.5f) }
        IconMotion.ROCKET -> {
            val h = ACT * 0.55f
            when {
                p < h -> {
                    val q = p / h
                    val lift = q * q
                    translationX = 8f * px * lift + 0.7f * px * sin(60f * q)
                    translationY = -8f * px * lift
                    alpha = 1f - lift
                }
                p < ACT -> {
                    val q = ease((p - h) / (ACT - h))
                    translationX = -7f * px * (1f - q); translationY = 7f * px * (1f - q); alpha = q
                }
                else -> { translationX = 0f; translationY = 0f; alpha = 1f }
            }
        }
        IconMotion.TWINKLE -> { val b = bump(p); scaleX = 1f + 0.22f * b; scaleY = 1f + 0.22f * b; rotationZ = 18f * wave(p, 1f) }
        IconMotion.FLASH -> {
            alpha = if (p < ACT) (if (((p / ACT) * 6f).toInt() % 2 == 1) 0.35f else 1f) else 1f
            val s = 1f + 0.14f * bump(p); scaleX = s; scaleY = s
        }
        IconMotion.CRAWL -> {
            val on = if (p < ACT) 1f else 0f
            translationX = 2.4f * px * sin(2f * PI.toFloat() * 2f * p / ACT) * on
            rotationZ = 10f * sin(2f * PI.toFloat() * 4f * p / ACT) * on
        }
        IconMotion.SLIDE -> translationX = 3f * px * wave(p, 2f)
        IconMotion.NOD -> { transformOrigin = TransformOrigin(0.5f, 1f); scaleY = 1f - 0.18f * bump(p); scaleX = 1f + 0.06f * bump(p) }
        IconMotion.REV -> { rotationZ = 20f * wave(p, 2.5f) }
        IconMotion.TAP -> {
            val b = bump(p, 0.14f) + if (p in 0.2f..0.34f) bump(p - 0.2f, 0.14f) else 0f
            val s = 1f - 0.16f * b; scaleX = s; scaleY = s; translationY = 1.2f * px * b
        }
        IconMotion.GLOW -> alpha = 0.62f + 0.38f * (0.5f + 0.5f * cos(2f * PI.toFloat() * p))
        IconMotion.BREATHE -> { val s = 1f + 0.06f * sin(2f * PI.toFloat() * p); scaleX = s; scaleY = s }
        IconMotion.PUZZLE -> {
            val h = ACT / 2f
            when {
                p < h -> { val q = ease(p / h); translationX = -5f * px * q; rotationZ = -14f * q }
                p < ACT -> { val q = ease((p - h) / h); translationX = -5f * px * (1f - q); rotationZ = -14f * (1f - q); val s = 1f + 0.12f * bump(p - h, h); scaleX = s; scaleY = s }
                else -> {}
            }
        }
        IconMotion.TALK -> { val s = 1f + 0.12f * (if (p < ACT) abs(sin(2f * PI.toFloat() * 2f * p / ACT)) else 0f); scaleX = s; scaleY = s }
        IconMotion.KEY -> rotationZ = if (p < ACT) -40f * sin(PI.toFloat() * ease(p / ACT)) else 0f
        IconMotion.SHINE -> { cameraDistance = 12f * density; rotationY = 32f * wave(p, 1.5f); val s = 1f + 0.08f * bump(p); scaleX = s; scaleY = s }
        IconMotion.JIGGLE -> { rotationZ = 9f * wave(p, 3f); val s = 1f - 0.1f * bump(p); scaleX = s; scaleY = s }
        IconMotion.SWIRL -> { transformOrigin = TransformOrigin(0.5f, 0.95f); rotationZ = 13f * wave(p, 2.5f) }
        IconMotion.ENTER -> {
            val h = ACT / 2f
            when {
                p < h -> { val q = ease(p / h); translationX = 6f * px * q; alpha = 1f - q }
                p < ACT -> { val q = ease((p - h) / h); translationX = -6f * px * (1f - q); alpha = q }
                else -> { translationX = 0f; alpha = 1f }
            }
        }
        IconMotion.EYE -> { scaleY = if (p < 0.1f) 1f - 0.9f * sin(PI.toFloat() * p / 0.1f) else 1f }
        IconMotion.NONE -> {}
    }
}

/** The loop position for an animated icon (0..1), or null when animation is off or the move is NONE. */
@Composable
fun rememberIconMotionPhase(motion: IconMotion, seed: String, enabled: Boolean = true): State<Float>? {
    val on by IconMotionPrefs.enabled.collectAsState()
    if (!on || !enabled || motion == IconMotion.NONE) return null
    val period = periodOf(motion)
    val offset = remember(seed, period) { (seed.hashCode().toLong() and 0x7fffffff).toInt() % period }
    val t = rememberInfiniteTransition(label = "icon-$seed")
    return t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(period, easing = LinearEasing), initialStartOffset = StartOffset(offset)),
        label = "icon-phase"
    )
}

/** Modifier that animates any icon/content with [motion] (no-op while animated icons are off). */
@Composable
fun Modifier.iconMotion(motion: IconMotion, seed: String, enabled: Boolean = true): Modifier {
    val phase = rememberIconMotionPhase(motion, seed, enabled) ?: return this
    // the phase is read inside the layer block: only the layer redraws each frame, nothing recomposes
    return this.graphicsLayer { applyIconMotion(motion, phase.value) }
}

/**
 * Drop-in for [Icon] that moves the way the icon's meaning works (see [motionFor]).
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
    enabled: Boolean = true
) {
    Icon(imageVector, contentDescription, modifier.iconMotion(motion, seed, enabled), tint = tint)
}
