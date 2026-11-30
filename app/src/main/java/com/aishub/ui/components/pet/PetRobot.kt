package com.aishub.ui.components.pet

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.aishub.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/*
 * The robot buddy (the only pet). It is a rigged cut-out character: the original artwork is split into transparent
 * parts (res/drawable-nodpi/robot_*.png: neck, arms, body, antenna, head, ear lights, eyes) and every part gets its
 * own transform each frame, chained like a skeleton (antenna / eyes / ear lights ride the head, arms ride the body,
 * the whole robot hops and squashes on its feet). Nothing is drawn behind it, so the background stays transparent.
 *
 * All 12 expressions of design/robot-pet/anims.py are ported 1:1 (same pose numbers, same timing, same effects):
 * sleep, laugh, think, surprised, love, sad, angry, dizzy, celebrate, scan (analyzing), charging and shy.
 * They play as the pet's moods (sleep, happy, love, dizzy, surprised, angry, thinking) or as 4.2 s clips
 * ([PetExpr], started with [PetSim.express]). Coordinates are those of the 603×760 source sprite ("robot units").
 */

/** One body part: its bitmap and where it sits in the 603×760 sprite (robot units). */
internal class RobotPart(val img: ImageBitmap, val x: Int, val y: Int, val w: Int, val h: Int)

/** The parts, decoded once per process (about 70 KB of PNGs) with mipmaps so they stay smooth when drawn small. */
internal object RobotSprites {
    @Volatile
    private var parts: Array<RobotPart>? = null

    fun get(context: Context): Array<RobotPart> =
        parts ?: synchronized(this) { parts ?: load(context.applicationContext).also { parts = it } }

    private fun load(c: Context): Array<RobotPart> {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        fun part(id: Int, x: Int, y: Int, w: Int, h: Int): RobotPart {
            val b = BitmapFactory.decodeResource(c.resources, id, opts)
            b.setHasMipMap(true)
            return RobotPart(b.asImageBitmap(), x, y, w, h)
        }
        // order = the P_* indices below; x / y / w / h = the crop of each part in the source sprite
        return arrayOf(
            part(R.drawable.robot_neck, 115, 386, 304, 35),
            part(R.drawable.robot_arm_l, 0, 424, 91, 193),
            part(R.drawable.robot_body, 148, 410, 231, 246),
            part(R.drawable.robot_arm_r, 440, 343, 163, 151),
            part(R.drawable.robot_antenna, 135, 0, 162, 111),
            part(R.drawable.robot_head, 15, 95, 500, 303),
            part(R.drawable.robot_ear_glow, 10, 192, 510, 110),
            part(R.drawable.robot_eye_l, 0, 0, 95, 60),
            part(R.drawable.robot_eye_r, 0, 0, 95, 60)
        )
    }

    const val P_NECK = 0
    const val P_ARM_L = 1
    const val P_BODY = 2
    const val P_ARM_R = 3
    const val P_ANTENNA = 4
    const val P_HEAD = 5
    const val P_EAR_GLOW = 6
    const val P_EYE_L = 7
    const val P_EYE_R = 8
}

// eye shapes
private const val EYE_NORMAL = 0 // the artwork's own ^ ^ eyes
private const val EYE_CLOSED = 1
private const val EYE_SAD = 2
private const val EYE_ANGRY = 3
private const val EYE_DOT = 4
private const val EYE_O = 5
private const val EYE_HEART = 6
private const val EYE_STAR = 7
private const val EYE_SPIRAL = 8

// effect sets (what drawEffects draws)
private const val FX_NONE = 0
private const val FX_SLEEP = 1
private const val FX_LAUGH = 2
private const val FX_THINK = 3
private const val FX_THINKING = 4 // the mood: question marks only, looping
private const val FX_SURPRISED = 5
private const val FX_LOVE = 6
private const val FX_SAD = 7
private const val FX_ANGRY = 8
private const val FX_DIZZY = 9
private const val FX_CELEBRATE = 10
private const val FX_SCAN = 11
private const val FX_CHARGE = 12
private const val FX_SHY = 13
private const val FX_BATTERY = 14 // the treat: battery filling up

private const val LOOP = 4.2f // clip / loop length (s), like anims.py
private const val TAU = 2f * PI_F

// rig pivots (robot units)
private const val FEET_X = 262f
private const val FEET_Y = 650f
private const val ORIGIN_Y = 416f // the robot point drawn at the body center
private val NECK = Offset(262f, 395f)
private val ANT = Offset(266f, 100f)
private val SHOULDER_L = Offset(55f, 455f)
private val SHOULDER_R = Offset(472f, 462f)
private val EYE_L_POS = Offset(141f, 230f)
private val EYE_R_POS = Offset(295f, 230f)
private val EYE_L_C = Offset(188f, 260f)
private val EYE_R_C = Offset(342f, 260f)
private val EYE_PIVOT = Offset(47.5f, 36f)

private val PINK = Color(0xFFFB7185)
private val GOLD = Color(0xFFFFD65A)
private val HEART_RED = Color(0xFFFF486C)
private val HEART_LIGHT = Color(0xFFFF96AF)
private val CYAN = Color(0xFF78E6FF)
private val FX_INK = Color(0xFF1E1E28) // the dark rim around effects
private val Z_BLUE = Color(0xFF7C86FF)
private val Q_BLUE = Color(0xFF4FB3FF)
private val LAUGH_ORANGE = Color(0xFFFFA726)
private val TEAR_BLUE = Color(0xFF3D9BFF)
private val STEAM = Color(0xFFB4BAC6)
private val SHY_PINK = Color(0xFFFF5C8A)
private val SCAN_BLUE = Color(0xFF22B8F0)
private const val FXS = 1.7f // effects are drawn this much bigger than in the preview GIFs
private const val BAT_X = 650f // the charging battery, beside the head (head space)
private const val BAT_Y = 20f
private val CONFETTI = listOf(
    Color(0xFFFF5A78), Color(0xFFFFD65A), Color(0xFF6EC8FF), Color(0xFF82E696), Color(0xFFC88CFF), Color(0xFFFFA050)
)

private fun osc(t: Float, k: Float, ph: Float = 0f) = sin(TAU * k * t / LOOP + ph)
private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun sm(x: Float): Float {
    val c = clamp01(x)
    return c * c * (3f - 2f * c)
}

/** 0 outside [t0, t1], eases to 1 inside. */
private fun win(t: Float, t0: Float, t1: Float, fin: Float, fout: Float = fin) = sm((t - t0) / fin) * sm((t1 - t) / fout)

/** 0 → 1 → 0 hop curve during [t0, t0 + dur]. */
private fun arc01(t: Float, t0: Float, dur: Float) = if (t > t0 && t < t0 + dur) sin(PI_F * clamp01((t - t0) / dur)) else 0f

/** Overshoot pop-in scale, [x] seconds after appearing. */
private fun pop(x: Float): Float = when {
    x <= 0f -> 0f
    x < 0.12f -> 1.25f * x / 0.12f
    else -> 1f + 0.25f * exp(-12f * (x - 0.12f)) * cos(25f * (x - 0.12f))
}

/** Damped oscillation kicked at [t0] (antenna boing). */
private fun spring(t: Float, t0: Float, amp: Float, freq: Float = 3.2f, damp: Float = 4f): Float {
    if (t < t0) return 0f
    val k = t - t0
    return amp * exp(-damp * k) * sin(TAU * freq * k)
}

private fun mixf(a: Float, b: Float, e: Float) = a + (b - a) * e

/** Every value one frame of the rig needs. x / y move the whole robot (robot units), angles in degrees. */
internal class RobotPose {
    var x = 0f
    var y = 0f
    var rot = 0f
    var sqy = 1f
    var headDy = 0f
    var headRot = 0f
    var ant = 0f
    var armL = 0f
    var armR = 0f
    var eyeDx = 0f
    var eyeDy = 0f
    var eyeSx = 1f
    var eyeSy = 1f
    var eyeRot = 0f
    var glow = 0.5f
    var blush = 0f
    var eyes = EYE_NORMAL

    fun set(o: RobotPose) {
        x = o.x; y = o.y; rot = o.rot; sqy = o.sqy; headDy = o.headDy; headRot = o.headRot; ant = o.ant
        armL = o.armL; armR = o.armR; eyeDx = o.eyeDx; eyeDy = o.eyeDy; eyeSx = o.eyeSx; eyeSy = o.eyeSy
        eyeRot = o.eyeRot; glow = o.glow; blush = o.blush; eyes = o.eyes
    }

    /** Moves every value [e] of the way to [o] (the eye shape switches half way), like anims.py's mix(). */
    fun mixTo(o: RobotPose, e: Float) {
        if (e <= 0f) return
        x = mixf(x, o.x, e); y = mixf(y, o.y, e); rot = mixf(rot, o.rot, e); sqy = mixf(sqy, o.sqy, e)
        headDy = mixf(headDy, o.headDy, e); headRot = mixf(headRot, o.headRot, e); ant = mixf(ant, o.ant, e)
        armL = mixf(armL, o.armL, e); armR = mixf(armR, o.armR, e); eyeDx = mixf(eyeDx, o.eyeDx, e)
        eyeDy = mixf(eyeDy, o.eyeDy, e); eyeSx = mixf(eyeSx, o.eyeSx, e); eyeSy = mixf(eyeSy, o.eyeSy, e)
        eyeRot = mixf(eyeRot, o.eyeRot, e); glow = mixf(glow, o.glow, e); blush = mixf(blush, o.blush, e)
        if (e >= 0.5f) eyes = o.eyes
    }
}

internal class RobotArt(d: Float, private val parts: Array<RobotPart>) : PetArt(d) {

    /** Robot units → body px: the robot (antenna tip to feet, 650 units) is 3.2 body radii tall. */
    private val k = 3.2f * r / 650f

    override val face = FaceSpec(mouthY = (260f - ORIGIN_Y) * 3.2f / 650f, headTop = -2.05f, ink = Color(0xFF14141A))
    override val heartColor = HEART_RED
    override val sparkleColor = GOLD
    override val zColor = Color.Transparent // its own floating Z's (drawn with the sleep pose) replace the shared ones
    override val bobScale = 0.6f
    override val shadowAlpha = 1.5f

    // ---- the clip being played (Trick.SPECIAL) ----

    private var pending: PetExpr? = null
    private var quietNext = false
    private var clip = PetExpr.SCAN
    private var nextIdle = 0

    override fun prepareClip(e: PetExpr, quiet: Boolean) {
        pending = e
        quietNext = quiet
    }

    override val specialDur = LOOP
    override fun specialMood(s: PetSim): Mood = Mood.NORMAL

    override fun specialStart(s: PetSim) {
        val idle = pending == null
        clip = pending ?: IDLE_CLIPS[nextIdle++ % IDLE_CLIPS.size] // shows off on its own: a different clip each time
        val quiet = quietNext || (idle && (clip == PetExpr.ANGRY || clip == PetExpr.DIZZY))
        pending = null
        quietNext = false
        if (quiet) return
        val line = when (clip) {
            PetExpr.LAUGH -> s.lines.laugh()
            PetExpr.THINK -> s.lines.hmm()
            PetExpr.SURPRISED -> s.lines.whoa()
            PetExpr.LOVE -> s.lines.love()
            PetExpr.SAD -> s.lines.sad()
            PetExpr.ANGRY -> s.lines.angry()
            PetExpr.DIZZY -> s.lines.dizzy()
            PetExpr.CELEBRATE -> null // celebrate() says its own line
            PetExpr.SCAN -> s.lines.special()
            PetExpr.CHARGE -> s.lines.charging()
            PetExpr.SHY -> s.lines.shy()
            PetExpr.SLEEP -> s.lines.nap()
        }
        if (line != null) s.say(line, 2.2f)
    }

    override fun specialTick(s: PetSim, prev: Float, t: Float) {
        when (clip) {
            PetExpr.THINK -> if (crossed(prev, t, 2.95f)) { s.say(s.lines.aha(), 1.4f); s.light(); s.burst(P_SPARKLE, 3) }
            PetExpr.SCAN -> {
                if (crossed(prev, t, 0.9f) || crossed(prev, t, 1.95f) || crossed(prev, t, 3.0f)) s.light()
                if (crossed(prev, t, 3.35f)) { s.say(s.lines.gotIt(), 1.4f); s.burst(P_SPARKLE, 4) }
            }
            PetExpr.CHARGE -> if (crossed(prev, t, 3.0f)) { s.say(s.lines.charged(), 1.4f); s.light() }
            PetExpr.SURPRISED -> if (crossed(prev, t, 0.75f)) s.light()
            PetExpr.CELEBRATE -> {
                if (crossed(prev, t, 2.1f)) s.say(s.lines.woohoo(), 1.6f)
                if (crossed(prev, t, 1.05f) || crossed(prev, t, 2.1f) || crossed(prev, t, 3.15f)) s.light()
            }
            PetExpr.LAUGH -> if (crossed(prev, t, 0.5f)) s.light()
            else -> Unit
        }
    }

    /** The agent finished: the celebrate clip (jumping with star eyes, confetti). */
    override fun celebrate(s: PetSim) {
        if (s.trick == Trick.SPECIAL && clip == PetExpr.CELEBRATE) return
        prepareClip(PetExpr.CELEBRATE, quiet = true)
        s.startTrick(Trick.SPECIAL)
    }

    override fun workTick(s: PetSim) {
        s.fx(FX_GLINT, s.x + (Random.nextFloat() - 0.5f) * s.r * 0.8f, s.y - s.r * 1.9f, (Random.nextFloat() - 0.5f) * 30f, -36f, 1.2f, 3.2f, drag = 1.5f, spin = 160f, slow = true)
    }

    override fun crumbs(s: PetSim) {
        s.fxBurst(FX_GLINT, 5, s.x, s.y - s.r * 0.65f + s.hop, 120f, 0.5f, 3f)
    }

    // ---- per-frame pose state (one art per pet on screen) ----

    private val base = RobotPose()
    private val tgt = RobotPose()
    private val q = RobotPose()
    private val q2 = RobotPose()
    private val from = RobotPose()
    private val out = RobotPose()
    private var lastKey = -1
    private var transStart = 0f
    private var lastMood = Mood.NORMAL
    private var moodStart = 0f
    private var fxKind = FX_NONE
    private var fxT = 0f
    private var fxE = 0f
    private var fxLvl = 0f

    private fun basePose(p: RobotPose, t: Float) {
        p.x = 0f; p.y = 0f
        p.rot = 0.6f * osc(t, 1f)
        p.sqy = 1f + 0.012f * osc(t, 2f)
        p.headDy = 4.5f * osc(t, 2f, -0.7f)
        p.headRot = 1.5f * osc(t, 1f, 0.5f)
        p.ant = -2f * osc(t, 1f, 0.5f) + 3f * osc(t, 3f)
        p.armL = 4f * osc(t, 2f, 1.2f)
        p.armR = -4f * osc(t, 2f, 0.4f)
        p.eyes = EYE_NORMAL
        p.eyeDx = 0f; p.eyeDy = 0f; p.eyeSx = 1f; p.eyeSy = 1f; p.eyeRot = 0f
        p.glow = 0.35f + 0.35f * (0.5f + 0.5f * osc(t, 3f))
        p.blush = 0f
    }

    // ---- the 12 poses (numbers from anims.py; x / y there are frame px = 2 robot units) ----

    private fun sleepPose(p: RobotPose, t: Float) {
        val b = osc(t, 1f)
        p.eyes = EYE_CLOSED
        p.sqy = 1f + 0.03f * b
        p.headDy = 14f + 6f * b
        p.headRot = 7f + 2f * osc(t, 1f, -0.5f)
        p.ant = 24f + 5f * osc(t, 1f, -1f)
        p.armL = -8f + 3f * b
        p.armR = 28f + 4f * b
        p.rot = 1.5f + 0.8f * b
        p.glow = 0.1f + 0.1f * (0.5f + 0.5f * b)
    }

    private fun laughPose(p: RobotPose, t: Float, full: Boolean) {
        val e = if (full) 1f else win(t, 0.3f, 3.9f, 0.3f)
        val s = osc(t, 10f)
        val a = abs(osc(t, 5f))
        q.set(p)
        q.y = -16f * a
        q.sqy = 1f - 0.04f * (1f - a) + 0.02f * a
        q.headDy = -6f + 4f * s
        q.headRot = -5f + 4f * s
        q.rot = 2.5f * osc(t, 5f)
        q.ant = 12f * osc(t, 10f, -1.2f)
        q.armR = 158f + 10f * s
        q.armL = 55f + 22f * osc(t, 10f, 1f)
        q.eyeSy = 1.15f; q.eyeSx = 1.1f; q.eyeDy = -3f
        q.glow = 0.9f
        p.mixTo(q, e)
    }

    private fun thinkQ1(p: RobotPose, t: Float, e: Float) {
        q.set(p)
        q.eyes = EYE_DOT
        q.eyeDx = 16f; q.eyeDy = -12f; q.eyeSx = 0.9f; q.eyeSy = 0.9f
        q.headRot = -7f + 1.5f * osc(t, 2f)
        q.headDy = 2f
        q.armR = -112f + 5f * osc(t, 8f)
        q.armL = -6f
        q.rot = -1.5f
        q.ant = 8f + 4f * osc(t, 2f, -1f)
        p.mixTo(q, e)
    }

    private fun thinkPose(p: RobotPose, t: Float) {
        thinkQ1(p, t, win(t, 0.25f, 2.95f, 0.3f, 0.15f))
        q.set(p)
        q.eyes = EYE_NORMAL
        q.y = -60f * arc01(t, 2.95f, 0.4f)
        q.eyeSy = 1.15f; q.eyeSx = 1.15f
        q.armR = -30f; q.armL = 40f; q.headRot = 4f; q.glow = 1f
        p.mixTo(q, win(t, 2.9f, 3.95f, 0.1f, 0.25f))
        p.ant += spring(t, 3.35f, 22f)
    }

    private fun surprisedPose(p: RobotPose, t: Float) {
        val e = win(t, 0.75f, 3.3f, 0.06f, 0.5f)
        val shake = 2f * osc(t, 21f) * win(t, 1.1f, 2.2f, 0.1f)
        q.set(p)
        q.y = -90f * arc01(t, 0.75f, 0.35f)
        q.x = 20f
        q.rot = -6f + shake
        q.sqy = 1.07f - 0.14f * win(t, 1.08f, 1.25f, 0.05f)
        q.eyes = EYE_O
        q.eyeSx = 1f + 0.1f * osc(t, 12f); q.eyeSy = q.eyeSx
        q.headDy = -10f; q.headRot = -4f
        q.armL = 115f + 6f * osc(t, 14f)
        q.armR = -62f + 6f * osc(t, 14f, 1f)
        q.glow = 1f
        p.mixTo(q, e)
        p.ant += spring(t, 0.75f, -30f, 4f, 3f) + spring(t, 1.1f, 20f)
    }

    private fun lovePose(p: RobotPose, t: Float) {
        val beat = abs(osc(t, 4f)).pow(3)
        p.eyes = EYE_HEART
        p.eyeSx = 0.9f + 0.25f * beat; p.eyeSy = p.eyeSx
        p.x = 20f * osc(t, 1f)
        p.rot = 4f * osc(t, 1f)
        p.headRot = 6f * osc(t, 1f, -0.5f)
        p.armR = 162f + 6f * osc(t, 2f)
        p.armL = -25f + 5f * osc(t, 2f)
        p.blush = 0.75f
        p.ant = -8f * osc(t, 1f, -1.2f) + 2f * osc(t, 4f)
        p.glow = 0.5f + 0.4f * beat
    }

    private fun sadPose(p: RobotPose, t: Float) {
        val b = osc(t, 1f)
        val sigh = win(t, 1.6f, 2.6f, 0.4f)
        p.eyes = EYE_SAD
        p.headDy = 12f + 3f * b + 6f * sigh
        p.headRot = 5f + 1.5f * osc(t, 1f, -0.6f)
        p.ant = 26f + 4f * osc(t, 1f, -1.2f) + 6f * sigh
        p.armL = -12f + 2f * b
        p.armR = 96f + 3f * b
        p.sqy = 0.975f + 0.015f * b - 0.025f * sigh
        p.rot = 2f
        p.glow = 0.12f
        p.eyeDy = 4f
    }

    private fun angryPose(p: RobotPose, t: Float, full: Boolean) {
        val e = if (full) 1f else win(t, 0.25f, 3.95f, 0.25f)
        val sh = osc(t, 21f)
        q.set(p)
        q.eyes = EYE_ANGRY
        q.x = 6f * sh
        q.rot = 1.5f * osc(t, 21f, 1.3f)
        q.headDy = -3f
        q.headRot = 2f * osc(t, 7f)
        q.sqy = 1.03f
        q.armL = 80f + 10f * osc(t, 14f)
        q.armR = -12f + 10f * osc(t, 14f, 1.5f)
        q.ant = 7f * sh
        q.glow = 1f
        p.mixTo(q, e)
    }

    private fun dizzyPose(p: RobotPose, t: Float) {
        p.eyes = EYE_SPIRAL
        p.eyeRot = (-360f * 3f * t / LOOP) % 360f
        p.x = 24f * osc(t, 2f)
        p.y = -8f * (1f + osc(t, 2f, PI_F / 2f))
        p.rot = 7f * osc(t, 2f, PI_F / 2f)
        p.headRot = -10f * osc(t, 2f, 0.6f)
        p.ant = 18f * osc(t, 2f, 1.4f)
        p.armL = 30f + 25f * osc(t, 3f)
        p.armR = 40f + 25f * osc(t, 3f, 2f)
        p.glow = 0.3f + 0.3f * abs(osc(t, 3f))
    }

    private fun celebratePose(p: RobotPose, t: Float) {
        val ph = (t / LOOP * 4f) % 1f
        val a = sin(PI_F * ph)
        val land = sm(1f - min(ph, 1f - ph) / 0.08f)
        p.eyes = EYE_STAR
        p.eyeRot = 72f * t / LOOP
        p.eyeSx = 1f + 0.1f * a; p.eyeSy = p.eyeSx
        p.y = -96f * a
        p.sqy = 1f + 0.07f * a - 0.10f * land
        p.armL = 118f + 18f * osc(t, 8f)
        p.armR = -42f - 14f * osc(t, 8f, 1f)
        p.headRot = 5f * osc(t, 4f)
        p.ant = -14f * osc(t, 4f, -1.2f)
        p.glow = 0.6f + 0.4f * a
    }

    private fun scanPose(p: RobotPose, t: Float) {
        q.set(p)
        q.eyes = EYE_DOT
        q.eyeDx = 24f * osc(t, 2f)
        q.eyeSx = 0.75f; q.eyeSy = 0.75f
        q.headRot = 2.5f * osc(t, 2f)
        q.glow = 0.6f + 0.4f * abs(osc(t, 6f))
        p.mixTo(q, win(t, 0.2f, 3.35f, 0.2f, 0.12f))
        q.set(p)
        q.eyes = EYE_NORMAL
        q.y = -48f * arc01(t, 3.4f, 0.35f)
        q.eyeSx = 1.12f; q.eyeSy = 1.12f
        q.armR = -38f
        q.glow = 1f
        p.mixTo(q, win(t, 3.35f, 4.05f, 0.1f, 0.2f))
        p.ant += spring(t, 3.75f, 20f)
    }

    private fun chargePose(p: RobotPose, t: Float) {
        val lvl = clamp01((t - 0.3f) / 2.7f)
        q.set(p)
        q.eyes = EYE_CLOSED
        q.headDy = 13f * (1f - lvl)
        q.headRot = 5f * (1f - lvl)
        q.ant = 22f * (1f - lvl) + 2f * osc(t, 10f) * lvl
        q.armL = -8f * (1f - lvl)
        q.armR = 25f * (1f - lvl)
        q.sqy = 0.98f + 0.02f * lvl + 0.006f * osc(t, 21f) * lvl
        q.x = 1.6f * osc(t, 21f) * lvl
        q.glow = 0.1f + 0.5f * lvl
        p.mixTo(q, win(t, 0.05f, 3.02f, 0.3f, 0.06f))
        q.set(p)
        q.eyes = EYE_NORMAL
        q.y = -72f * arc01(t, 3.05f, 0.4f)
        q.armL = 110f; q.armR = -45f
        q.eyeSx = 1.12f; q.eyeSy = 1.12f
        q.glow = 1f
        p.mixTo(q, win(t, 3.0f, 4.15f, 0.06f, 0.3f))
        p.ant += spring(t, 3.45f, 24f)
    }

    private fun shyPose(p: RobotPose, t: Float) {
        val g = win(t, 1.5f, 2.3f, 0.15f, 0.2f)
        p.eyeDx = -12f + 18f * g
        p.eyeDy = 9f - 14f * g
        p.eyeSy = 0.85f
        p.headRot = -9f + 3f * osc(t, 1f) + 5f * g
        p.headDy = 6f - 3f * g
        p.x = 12f * osc(t, 1f)
        p.rot = -2f * osc(t, 1f)
        p.armR = 160f + 8f * osc(t, 4f)
        p.armL = -18f + 4f * osc(t, 4f, 1f)
        p.blush = 0.65f + 0.3f * win(t, 2.1f, 3.2f, 0.15f)
        p.ant = 6f * osc(t, 1f, -1.3f)
    }

    private fun clipPose(p: RobotPose, c: PetExpr, t: Float) = when (c) {
        PetExpr.LAUGH -> laughPose(p, t, full = false)
        PetExpr.THINK -> thinkPose(p, t)
        PetExpr.SURPRISED -> surprisedPose(p, t)
        PetExpr.LOVE -> lovePose(p, t)
        PetExpr.SAD -> sadPose(p, t)
        PetExpr.ANGRY -> angryPose(p, t, full = false)
        PetExpr.DIZZY -> dizzyPose(p, t)
        PetExpr.CELEBRATE -> celebratePose(p, t)
        PetExpr.SCAN -> scanPose(p, t)
        PetExpr.CHARGE -> chargePose(p, t)
        PetExpr.SHY -> shyPose(p, t)
        PetExpr.SLEEP -> sleepPose(p, t)
    }

    private fun clipFx(c: PetExpr) = when (c) {
        PetExpr.LAUGH -> FX_LAUGH
        PetExpr.THINK -> FX_THINK
        PetExpr.SURPRISED -> FX_SURPRISED
        PetExpr.LOVE -> FX_LOVE
        PetExpr.SAD -> FX_SAD
        PetExpr.ANGRY -> FX_ANGRY
        PetExpr.DIZZY -> FX_DIZZY
        PetExpr.CELEBRATE -> FX_CELEBRATE
        PetExpr.SCAN -> FX_SCAN
        PetExpr.CHARGE -> FX_CHARGE
        PetExpr.SHY -> FX_SHY
        PetExpr.SLEEP -> FX_SLEEP
    }

    /** Works out this frame's pose ([out]) and effects from the sim: clip > held > treat > dance > mood. */
    private fun compute(s: PetSim, mood: Mood) {
        val t = s.animT
        if (mood != lastMood) {
            lastMood = mood
            moodStart = s.time
        }
        val mt = s.time - moodStart
        basePose(base, t)
        tgt.set(base)
        var key: Int
        fxKind = FX_NONE
        fxE = 1f
        val tt = s.trickT
        when {
            s.trick == Trick.SPECIAL -> {
                key = 100 + clip.ordinal
                q2.set(base)
                clipPose(q2, clip, tt)
                val eo = win(tt, 0f, LOOP, 0.25f, 0.3f) // eases in from / back out to the idle pose
                tgt.mixTo(q2, eo)
                fxKind = clipFx(clip)
                fxT = tt
                fxE = eo
            }
            s.held -> {
                key = if (mood == Mood.SURPRISED) 2 else 3
                tgt.armL = 60f + 22f * sin(t * 16f)
                tgt.armR = -50f + 22f * sin(t * 16f + PI_F)
                if (mood == Mood.SURPRISED) tgt.eyes = EYE_O else { tgt.eyeSx = 1.1f; tgt.eyeSy = 1.15f }
                if (mood == Mood.DIZZY) { dizzyPose(tgt, t); key = 4; fxKind = FX_DIZZY; fxT = t % LOOP }
            }
            s.trick == Trick.EAT && tt < 1.75f -> {
                if (tt < 0.7f) {
                    key = 5
                    tgt.eyes = EYE_O
                    tgt.eyeSx = 0.75f; tgt.eyeSy = 0.75f
                    tgt.eyeDy = -14f
                    tgt.armL = 45f; tgt.armR = -30f
                    tgt.glow = 0.8f
                } else {
                    key = 6
                    val lvl = clamp01((tt - 0.7f) / 1.0f)
                    tgt.eyes = EYE_CLOSED
                    tgt.headDy = 6f * (1f - lvl)
                    tgt.glow = 0.1f + 0.7f * lvl
                    tgt.x = 1.6f * osc(t, 21f) * lvl
                    fxKind = FX_BATTERY
                    fxLvl = lvl
                    fxT = t
                    fxE = sm((tt - 0.7f) / 0.15f)
                }
            }
            s.trick == Trick.DANCE -> {
                key = 7
                val beat = sin(TAU * tt * 1.6f)
                tgt.x += 28f * beat
                tgt.rot += 3.5f * beat
                tgt.y -= 20f * abs(beat)
                tgt.headRot += 7f * sin(TAU * tt * 1.6f - 0.5f)
                tgt.armL += 35f + 25f * sin(TAU * tt * 3.2f)
                tgt.armR += -20f - 25f * sin(TAU * tt * 3.2f + 1.5f)
                tgt.eyeDx += 6f * sin(TAU * tt * 0.8f)
                tgt.eyeSx = 1.1f; tgt.eyeSy = 1.12f
                tgt.glow = 0.9f
            }
            else -> {
                key = 10 + mood.ordinal
                when (mood) {
                    Mood.SLEEP -> { sleepPose(tgt, t); fxKind = FX_SLEEP; fxT = t % LOOP }
                    Mood.HAPPY -> laughPose(tgt, t, full = true)
                    Mood.LOVE -> { lovePose(tgt, t); fxKind = FX_LOVE; fxT = t % LOOP }
                    Mood.DIZZY -> { dizzyPose(tgt, t); fxKind = FX_DIZZY; fxT = t % LOOP }
                    Mood.SURPRISED -> { surprisedPose(tgt, mt + 0.75f); fxKind = FX_SURPRISED; fxT = mt + 0.75f }
                    Mood.ANGRY -> { angryPose(tgt, 0.6f + mt % 3f, full = true); fxKind = FX_ANGRY; fxT = 0.6f + mt % 3f }
                    Mood.THINKING -> { thinkQ1(tgt, t, 1f); fxKind = FX_THINKING; fxT = mt % 3f }
                    Mood.NORMAL -> Unit
                }
            }
        }

        // what the sim adds on top: waving, hops, the antenna spring, looking around, blinks, yawns, walking
        if (s.wave > 0f) {
            tgt.armR += (-28f + 24f * sin(TAU * t * 5f)) * s.wave
            tgt.headRot += -6f * s.wave
            tgt.eyeDx += 9f * s.wave
            tgt.glow += 0.3f * s.wave
        }
        if (s.hop < 0f) {
            val h = clamp01(-s.hop / (30f * d))
            tgt.armL += 70f * h
            tgt.armR -= 40f * h
            tgt.eyeSx *= 1f + 0.18f * h
            tgt.eyeSy *= 1f + 0.18f * h
        }
        if (s.yawn > 0f) {
            tgt.armL += 85f * s.yawn
            tgt.armR -= 55f * s.yawn
            tgt.headRot -= 5f * s.yawn
            tgt.eyeSy *= 1f - 0.8f * s.yawn
        }
        if (s.trick == Trick.WANDER) {
            tgt.armL += 10f * sin(t * 11f)
            tgt.armR += 10f * sin(t * 11f + PI_F)
        }
        tgt.ant += s.antenna.v * 0.7f
        tgt.eyeDx += s.lookX * 12f
        tgt.eyeDy += s.lookY * 7f
        tgt.eyeSy *= 1f - 0.92f * s.blink

        // a quick blend whenever the pose source changes (oscillations keep running through it)
        if (key != lastKey) {
            if (lastKey >= 0) from.set(out) else from.set(tgt)
            transStart = s.time
            lastKey = key
        }
        val e = sm((s.time - transStart) / 0.22f)
        out.set(from)
        if (e >= 1f) out.set(tgt) else out.mixTo(tgt, e)
        if (key >= 10 && fxKind != FX_NONE) fxE = e
    }

    // ---- drawing ----

    private val eyeStroke = Stroke(width = 13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val angryStroke = Stroke(width = 15.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val spiralStroke = Stroke(width = 9.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val ringStroke = Stroke(width = 11f)
    private val fx5 = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val qStroke = Stroke(width = 0.26f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val qOutline = Stroke(width = 0.46f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val zOutline = Stroke(width = 0.52f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val fx9 = Stroke(width = 9f, cap = StrokeCap.Round)
    private val fx11 = Stroke(width = 11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val textOutline = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = android.graphics.Paint.Align.CENTER
        style = android.graphics.Paint.Style.STROKE
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    private val path = Path()
    private val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = android.graphics.Paint.Align.CENTER
    }

    /** A question mark in unit space (about -1..1), drawn with [qStroke] plus a dot. */
    private val question = Path().apply {
        moveTo(-0.42f, -0.42f)
        cubicTo(-0.42f, -1.02f, 0.5f, -1.05f, 0.5f, -0.45f)
        cubicTo(0.5f, -0.08f, 0f, -0.06f, 0f, 0.32f)
    }
    private val drop = Path().apply {
        moveTo(0f, -2.3f)
        for (i in 0..12) {
            val a = PI_F * (-0.15f + 1.3f * i / 12f)
            lineTo(cos(a), sin(a))
        }
        close()
    }
    private val bolt = Path().apply {
        val pts = floatArrayOf(4f, -30f, -14f, 4f, -2f, 4f, -6f, 30f, 14f, -4f, 2f, -4f)
        moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) { lineTo(pts[i], pts[i + 1]); i += 2 }
        close()
    }

    private fun DrawScope.part(i: Int, alpha: Float = 1f) {
        val p = parts[i]
        drawImage(
            p.img, srcOffset = IntOffset.Zero, srcSize = IntSize(p.img.width, p.img.height),
            dstOffset = IntOffset(p.x, p.y), dstSize = IntSize(p.w, p.h), alpha = alpha.coerceIn(0f, 1f)
        )
    }

    /** G: the whole robot standing on its feet (moves, leans, squashes). */
    private inline fun DrawScope.inBody(p: RobotPose, block: DrawScope.() -> Unit) {
        val qx = 1f + (1f - p.sqy) * 0.7f
        withTransform({
            translate(FEET_X + p.x, FEET_Y + p.y)
            rotate(p.rot, Offset.Zero)
            scale(qx, p.sqy, Offset.Zero)
            translate(-FEET_X, -FEET_Y)
        }) { block() }
    }

    /** Hm: the head (bobs on the neck and tilts around it). Call inside [inBody]. */
    private inline fun DrawScope.inHead(p: RobotPose, block: DrawScope.() -> Unit) {
        withTransform({
            translate(0f, p.headDy)
            rotate(p.headRot, NECK)
        }) { block() }
    }

    /** On the right half of the screen the one-sided effects (Z's, "?", battery...) move to the left side. */
    private var flip = false
    private fun fxX(x: Float) = if (flip) 532f - x else x

    override fun DrawScope.drawCharacter(s: PetSim, mood: Mood) {
        compute(s, mood)
        flip = s.facing() < 0f
        val p = out
        withTransform({
            scale(k, k, Offset.Zero)
            translate(-FEET_X, -ORIGIN_Y)
        }) {
            // effects behind the robot
            if (fxKind == FX_DIZZY) inBody(p) { inHead(p) { dizzyStars(fxT, fxE, back = true) } }
            if (fxKind == FX_CELEBRATE) confetti(fxT, fxE, back = true)

            inBody(p) {
                withTransform({ translate(0f, p.headDy * 0.5f) }) { part(RobotSprites.P_NECK) }
                withTransform({
                    translate(0f, p.headDy * 0.35f)
                    rotate(p.armL, SHOULDER_L)
                }) { part(RobotSprites.P_ARM_L) }
                part(RobotSprites.P_BODY)
                withTransform({
                    translate(0f, p.headDy * 0.35f)
                    rotate(p.armR, SHOULDER_R)
                }) { part(RobotSprites.P_ARM_R) }
                inHead(p) {
                    withTransform({ rotate(p.ant, ANT) }) {
                        part(RobotSprites.P_ANTENNA)
                        antennaFx(fxKind, fxT, fxE)
                    }
                    part(RobotSprites.P_HEAD)
                    part(RobotSprites.P_EAR_GLOW, alpha = p.glow)
                    drawEyes(p)
                    drawBlush(p.blush)
                    headFx(fxKind, fxT, fxE)
                }
            }

            // effects in front
            when (fxKind) {
                FX_LOVE -> loveHearts(fxT, fxE)
                FX_CELEBRATE -> confetti(fxT, fxE, back = false)
                FX_DIZZY -> inBody(p) { inHead(p) { dizzyStars(fxT, fxE, back = false) } }
            }
        }
    }

    // ---- eyes & blush (head space) ----

    private fun DrawScope.drawEyes(p: RobotPose) {
        if (p.eyes == EYE_NORMAL) {
            for (side in 0..1) {
                val pos = if (side == 0) EYE_L_POS else EYE_R_POS
                val sg = if (side == 0) 1f else -1f
                withTransform({
                    translate(pos.x + p.eyeDx, pos.y + p.eyeDy)
                    rotate(sg * p.eyeRot, EYE_PIVOT)
                    scale(p.eyeSx, p.eyeSy.coerceAtLeast(0.02f), EYE_PIVOT)
                }) { part(if (side == 0) RobotSprites.P_EYE_L else RobotSprites.P_EYE_R) }
            }
            return
        }
        for (side in 0..1) {
            val c = if (side == 0) EYE_L_C else EYE_R_C
            val sg = if (side == 0) 1f else -1f
            val cx = c.x + p.eyeDx
            val cy = c.y + p.eyeDy
            val a = sg * p.eyeRot * PI_F / 180f
            val co = cos(a)
            val si = sin(a)
            val sx = sg * p.eyeSx
            val sy = p.eyeSy
            // local eye space (anims.py's Le) → head space
            fun lx(u: Float, v: Float) = cx + co * sx * u - si * sy * v
            fun ly(u: Float, v: Float) = cy + si * sx * u + co * sy * v
            when (p.eyes) {
                EYE_CLOSED, EYE_SAD, EYE_ANGRY -> {
                    path.reset()
                    for (i in 0..16) {
                        val u = i / 8f - 1f
                        val px = 32f * u
                        val (uu, vv) = when (p.eyes) {
                            EYE_CLOSED -> px to (-4f + 11f * (1f - u * u))
                            EYE_SAD -> (30f * u) to (4f - 10f * (1f - u * u) - 8f * u)
                            else -> (30f * u) to (9f * u - 3f * (1f - u * u))
                        }
                        if (i == 0) path.moveTo(lx(uu, vv), ly(uu, vv)) else path.lineTo(lx(uu, vv), ly(uu, vv))
                    }
                    drawPath(path, PINK, style = if (p.eyes == EYE_ANGRY) angryStroke else eyeStroke)
                }
                EYE_DOT -> drawOval(PINK, Offset(cx - 15f * p.eyeSx, cy - 15f * abs(sy)), Size(30f * p.eyeSx, 30f * abs(sy)))
                EYE_O -> {
                    drawOval(PINK, Offset(cx - 22f * p.eyeSx, cy - 22f * abs(sy)), Size(44f * p.eyeSx, 44f * abs(sy)), style = ringStroke)
                    drawOval(PINK, Offset(cx - 8f * p.eyeSx, cy - 8f * abs(sy)), Size(16f * p.eyeSx, 16f * abs(sy)))
                }
                EYE_HEART -> {
                    withTransform({
                        translate(cx, cy)
                        rotate(sg * p.eyeRot, Offset.Zero)
                        scale(sx * 28f, sy.coerceAtLeast(0.02f) * 28f, Offset.Zero)
                    }) { drawPath(heart, HEART_RED) }
                    val hx = lx(-12f, -12f)
                    val hy = ly(-12f, -12f)
                    drawOval(Color.White.copy(alpha = 0.75f), Offset(hx - 5f * p.eyeSx, hy - 3.5f * abs(sy)), Size(10f * p.eyeSx, 7f * abs(sy)))
                }
                EYE_STAR -> withTransform({
                    translate(cx, cy)
                    rotate(sg * p.eyeRot, Offset.Zero)
                    scale(sx * 30f, sy.coerceAtLeast(0.02f) * 30f, Offset.Zero)
                }) { drawPath(star, GOLD) }
                EYE_SPIRAL -> {
                    path.reset()
                    val n = 44
                    for (i in 0..n) {
                        val rr = 3f + 25f * i / n
                        val ang = 5f * PI_F * i / n
                        val u = rr * cos(ang)
                        val v = rr * sin(ang)
                        if (i == 0) path.moveTo(lx(u, v), ly(u, v)) else path.lineTo(lx(u, v), ly(u, v))
                    }
                    drawPath(path, PINK, style = spiralStroke)
                }
            }
        }
    }

    private fun DrawScope.drawBlush(a: Float) {
        if (a <= 0.02f) return
        for (bx in floatArrayOf(160f, 372f)) {
            drawOval(Color(0xFFFF6987).copy(alpha = (0.6f * a).coerceIn(0f, 1f)), Offset(bx - 26f, 308f - 11f), Size(52f, 22f))
            if (a > 0.5f) {
                val c = Color(0xFFFFC8D2).copy(alpha = ((a - 0.5f) * 1.6f).coerceIn(0f, 1f))
                for (j in -1..1) drawLine(c, Offset(bx + 12f * j - 4f, 302f), Offset(bx + 12f * j + 4f, 314f), strokeWidth = 4f, cap = StrokeCap.Round)
            }
        }
    }

    // ---- effects (motion and timing from anims.py; offsets there are frame px = 2 robot units) ----
    // In the app the robot is small and floats over light and dark screens, so every effect is drawn [FXS]× bigger
    // than in the preview GIFs and in mid-tone colors with a dark outline, so it reads on any background.

    private fun DrawScope.text(str: String, x: Float, y: Float, size: Float, color: Color) {
        if (size < 1f || color.alpha <= 0.01f) return
        textPaint.textSize = size
        textOutline.textSize = size
        textOutline.strokeWidth = size * 0.16f
        textOutline.color = FX_INK.copy(alpha = color.alpha * 0.85f).toArgb()
        textPaint.color = color.toArgb()
        drawIntoCanvas {
            it.nativeCanvas.drawText(str, x, y, textOutline)
            it.nativeCanvas.drawText(str, x, y, textPaint)
        }
    }

    private fun DrawScope.questionMark(x: Float, y: Float, h: Float, color: Color) {
        if (h <= 0.5f || color.alpha <= 0.01f) return
        unit(x, y, h / 2f) {
            val ink = FX_INK.copy(alpha = color.alpha * 0.8f)
            drawPath(question, ink, style = qOutline)
            drawCircle(ink, radius = 0.25f, center = Offset(0f, 0.78f))
            drawPath(question, color, style = qStroke)
            drawCircle(color, radius = 0.15f, center = Offset(0f, 0.78f))
        }
    }

    /** A filled unit path with a thin dark rim. */
    private fun DrawScope.outlinedUnit(shape: Path, x: Float, y: Float, size: Float, color: Color, rot: Float = 0f) {
        if (color.alpha <= 0.01f) return
        unit(x, y, size, rot) {
            drawPath(shape, color)
            drawPath(shape, FX_INK.copy(alpha = color.alpha * 0.7f), style = unitOutline)
        }
    }

    private fun DrawScope.antennaFx(kind: Int, t: Float, e: Float) {
        when (kind) {
            FX_SURPRISED -> {
                val ee = win(t, 0.75f, 3.3f, 0.06f, 0.5f) * e
                if (ee > 0.01f) {
                    val h = 80f * FXS * pop(t - 0.78f)
                    val c = Color(0xFFFF3B55).copy(alpha = ee.coerceIn(0f, 1f))
                    val ink = FX_INK.copy(alpha = (ee * 0.8f).coerceIn(0f, 1f))
                    if (h > 1f) withTransform({ translate(fxX(340f), -100f) }) {
                        drawLine(ink, Offset(0f, -h * 0.5f), Offset(0f, h * 0.18f), strokeWidth = h * 0.2f + 12f, cap = StrokeCap.Round)
                        drawCircle(ink, radius = h * 0.11f + 6f, center = Offset(0f, h * 0.45f))
                        drawLine(c, Offset(0f, -h * 0.5f), Offset(0f, h * 0.18f), strokeWidth = h * 0.2f, cap = StrokeCap.Round)
                        drawCircle(c, radius = h * 0.11f, center = Offset(0f, h * 0.45f))
                    }
                }
            }
            FX_SCAN -> {
                val ee = win(t, 0.2f, 3.35f, 0.2f, 0.12f) * e
                if (ee > 0.01f) for (j in 0..2) {
                    val qq = (t / LOOP * 3f + j / 3f) % 1f
                    val rr = (8f + 34f * qq) * 2f * 1.4f
                    drawArc(
                        SCAN_BLUE.copy(alpha = ((1f - qq) * ee).coerceIn(0f, 1f)), startAngle = -150f, sweepAngle = 120f, useCenter = false,
                        topLeft = Offset(266f - rr, 6f - rr), size = Size(2f * rr, 2f * rr), style = fx9
                    )
                }
            }
            FX_SAD -> {
                val cx = 266f + 8f * osc(t, 1f)
                val cy = -120f
                withTransform({ scale(1.6f, 1.6f, Offset(cx, cy)) }) {
                    for (k2 in 0..6) {
                        val qq = (t / LOOP * 6f + k2 / 7f) % 1f
                        val rx = cx + (-30f + 10f * k2) * 2f
                        drawLine(
                            Color(0xFF4F86D6).copy(alpha = ((1f - qq) * 0.9f * e).coerceIn(0f, 1f)),
                            Offset(rx, cy + (14f + 32f * qq) * 2f), Offset(rx - 4f, cy + (22f + 32f * qq) * 2f), strokeWidth = 5f, cap = StrokeCap.Round
                        )
                    }
                    val rim = FX_INK.copy(alpha = (0.5f * e).coerceIn(0f, 1f))
                    for (c in CLOUD) drawOval(rim, Offset(cx + c[0] * 2f - c[2] * 2f - 3f, cy + c[1] * 2f - c[2] * 1.7f - 3f), Size(c[2] * 4f + 6f, c[2] * 3.4f + 6f))
                    val cloud = Color(0xFF767E91).copy(alpha = e.coerceIn(0f, 1f))
                    for (c in CLOUD) drawOval(cloud, Offset(cx + c[0] * 2f - c[2] * 2f, cy + c[1] * 2f - c[2] * 1.7f), Size(c[2] * 4f, c[2] * 3.4f))
                    drawOval(Color(0xFFAAB2C3).copy(alpha = (0.9f * e).coerceIn(0f, 1f)), Offset(cx - 10f - 16f, cy - 18f - 10f), Size(32f, 20f))
                }
            }
        }
    }

    private fun DrawScope.headFx(kind: Int, t: Float, e: Float) {
        when (kind) {
            FX_SLEEP -> for (j in 0..2) {
                val qq = (t / LOOP * 2f + j / 3f) % 1f
                val a = (sm(qq / 0.2f) * (1f - qq) * e).coerceIn(0f, 1f)
                val sz = (12f + 16f * qq) * 2f * 0.62f * FXS
                unit(fxX(450f + 90f * qq + 14f * sin(TAU * qq)), 140f - 230f * qq, sz, rot = if (flip) 8f else -8f) {
                    drawPath(zPath, FX_INK.copy(alpha = a * 0.7f), style = zOutline)
                    drawPath(zPath, Z_BLUE.copy(alpha = a), style = zStroke)
                }
            }
            FX_LAUGH -> {
                val ee = win(t, 0.3f, 3.9f, 0.3f) * e
                for (j in 0..3) {
                    val qq = (t / LOOP * 4f + j / 4f) % 1f
                    val left = j % 2 == 0
                    val a = sm(qq / 0.15f) * (1f - qq) * ee
                    val x = (if (left) 10f else 520f) + ((if (left) -40f else 30f) * qq - (if (left) 28f else 0f)) * 2f
                    text("Ha!", x + 30f, 200f - 160f * qq, (13f + 7f * qq) * 2f * FXS * 1.3f, LAUGH_ORANGE.copy(alpha = a.coerceIn(0f, 1f)))
                }
            }
            FX_THINK -> {
                val e1 = win(t, 0.25f, 2.95f, 0.3f, 0.15f) * e
                val e2 = win(t, 2.9f, 3.95f, 0.1f, 0.25f) * e
                questionMarks(t, e1, t, 0f)
                if (e2 > 0.01f) bulb(t, e2)
            }
            FX_THINKING -> {
                val a = sm(t / 0.25f) * sm((3f - t) / 0.3f) * e
                questionMarks(t, a, t, -0.25f)
            }
            FX_SURPRISED -> {
                val sl = win(t, 0.78f, 1.6f, 0.05f, 0.3f) * e
                if (sl > 0.01f) for (i in 0..6) {
                    val ang = -PI_F + PI_F * i / 6f
                    val r0 = (150f + 10f * osc(t, 12f, i.toFloat())) * 2f
                    val r1 = r0 + 70f
                    drawLine(
                        Color(0xFF8A93A6).copy(alpha = (0.9f * sl).coerceIn(0f, 1f)),
                        Offset(262f + r0 * cos(ang), 240f + 0.75f * r0 * sin(ang)),
                        Offset(262f + r1 * cos(ang), 240f + 0.75f * r1 * sin(ang)), strokeWidth = 10f, cap = StrokeCap.Round
                    )
                }
            }
            FX_SAD -> for (j in 0..1) for (k2 in 0..1) {
                val ex = if (j == 0) 148f else 382f
                val qq = (t / LOOP * 3f + j * 0.37f + k2 * 0.5f) % 1f
                val a = sm(qq / 0.1f) * (1f - qq * qq * qq) * e
                outlinedUnit(drop, ex, 280f + 150f * qq.pow(1.6f), 9f * FXS, TEAR_BLUE.copy(alpha = (0.95f * a).coerceIn(0f, 1f)))
            }
            FX_ANGRY -> {
                val ee = win(t, 0.25f, 3.95f, 0.25f) * e
                if (ee < 0.01f) return
                for (side in intArrayOf(-1, 1)) for (j in 0..2) {
                    val qq = (t / LOOP * 6f + j / 3f + (if (side > 0) 0.15f else 0f)) % 1f
                    val a = (0.8f * (1f - qq) * sm(qq / 0.15f) * ee).coerceIn(0f, 1f)
                    val rr = (6f + 14f * qq) * 2f * FXS
                    val c = Offset((if (side < 0) 50f else 480f) + side * 120f * qq, 150f - 200f * qq)
                    drawCircle(FX_INK.copy(alpha = a * 0.35f), radius = rr + 4f, center = c)
                    drawCircle(STEAM.copy(alpha = a), radius = rr, center = c)
                }
                val kk = (1f + 0.25f * abs(osc(t, 7f))) * ee * FXS
                val vx = fxX(440f)
                val red = Color(0xFFFF2D46).copy(alpha = ee.coerceIn(0f, 1f))
                for (qx in intArrayOf(1, -1)) for (qy in intArrayOf(1, -1)) {
                    path.reset()
                    path.moveTo(vx + qx * 6f * kk, 80f + qy * 22f * kk)
                    path.lineTo(vx + qx * 6f * kk, 80f + qy * 6f * kk)
                    path.lineTo(vx + qx * 22f * kk, 80f + qy * 6f * kk)
                    drawPath(path, red, style = fx11)
                }
            }
            FX_SCAN -> {
                val ee = win(t, 0.2f, 3.35f, 0.2f, 0.12f) * e
                if (ee < 0.01f) return
                val xb = 267f + 140f * osc(t, 2f)
                for ((w, a) in BEAM) drawRect(CYAN.copy(alpha = (a * 1.3f * ee).coerceIn(0f, 1f)), Offset(xb - w / 2f, 174f), Size(w * 1.4f, 162f))
            }
            FX_CHARGE -> {
                val a = win(t, 0.05f, 4.15f, 0.3f) * e
                if (a < 0.01f) return
                battery(clamp01((t - 0.3f) / 2.7f), a, t)
                if (t in 3.0f..3.7f) {
                    val sp = clamp01((t - 3f) / 0.7f)
                    for (j in 0..5) {
                        val ang = TAU * j / 6f
                        outlinedUnit(
                            star, fxX(BAT_X) + cos(ang) * (20f + 34f * sp) * 2f * FXS, BAT_Y + sin(ang) * (14f + 26f * sp) * 2f * FXS,
                            (8f - 4f * sp) * 2f * FXS, GOLD.copy(alpha = (1f - sp) * a)
                        )
                    }
                }
            }
            FX_BATTERY -> battery(fxLvl, e, t)
            FX_SHY -> {
                val ee = win(t, 2.2f, 3.8f, 0.2f) * e
                for (j in 0..2) {
                    val qq = clamp01((t - 2.2f - 0.25f * j) / 1.4f)
                    if (qq > 0f && qq < 1f) outlinedUnit(
                        heart, fxX(480f + 40f * j + 60f * qq), 220f - 200f * qq, 32f * (0.35f + 0.1f * j) * FXS,
                        SHY_PINK.copy(alpha = ((1f - qq) * ee).coerceIn(0f, 1f))
                    )
                }
            }
        }
    }

    /** The three popping "?" of the think pose; [ph] shifts their appearance times. */
    private fun DrawScope.questionMarks(t: Float, alpha: Float, popT: Float, ph: Float) {
        if (alpha <= 0.01f) return
        for (i in 0..2) {
            val t0 = floatArrayOf(0.6f, 1.2f, 1.8f)[i] + ph
            if (popT <= t0) continue
            val x = floatArrayOf(480f, 560f, 450f)[i]
            val y = floatArrayOf(120f, 40f, -20f)[i]
            val sz = floatArrayOf(22f, 28f, 34f)[i] * 2f * 0.8f * FXS
            questionMark(fxX(x + sz * 0.25f), y - sz * 0.35f + 8f * osc(t, 4f, t0), sz * pop(popT - t0), Q_BLUE.copy(alpha = alpha.coerceIn(0f, 1f)))
        }
    }

    private fun DrawScope.bulb(t: Float, e: Float) {
        val x = fxX(520f)
        val y = 10f
        val kk = pop(t - 2.95f) * 1.6f
        val al = e.coerceIn(0f, 1f)
        val gold = Color(0xFFFFB300).copy(alpha = al)
        for (i in 0..7) {
            val ang = TAU * i / 8f + t
            drawLine(gold, Offset(x + 44f * kk * cos(ang), y + 44f * kk * sin(ang)), Offset(x + 62f * kk * cos(ang), y + 62f * kk * sin(ang)), strokeWidth = 8f, cap = StrokeCap.Round)
        }
        drawCircle(FX_INK.copy(alpha = al * 0.7f), radius = 32f * kk + 4f, center = Offset(x, y))
        drawCircle(Color(0xFFFFE26E).copy(alpha = al), radius = 32f * kk, center = Offset(x, y))
        path.reset()
        path.moveTo(x - 14f * kk, y + 26f * kk)
        path.lineTo(x + 14f * kk, y + 26f * kk)
        path.lineTo(x + 12f * kk, y + 44f * kk)
        path.lineTo(x - 12f * kk, y + 44f * kk)
        path.close()
        drawPath(path, Color(0xFF7A7A88).copy(alpha = al))
    }

    /** The battery icon next to the head, filling up to [lvl] (charging clip and the treat). */
    private fun DrawScope.battery(lvl: Float, a: Float, t: Float) {
        val x = fxX(BAT_X)
        val y = BAT_Y
        val al = a.coerceIn(0f, 1f)
        withTransform({ scale(FXS, FXS, Offset(x, y)) }) {
            drawRoundRect(Color.White.copy(alpha = al * 0.92f), Offset(x - 46f, y - 22f), Size(92f, 44f), CornerRadius(8f))
            val rim = FX_INK.copy(alpha = al)
            drawRoundRect(rim, Offset(x - 46f, y - 22f), Size(92f, 44f), CornerRadius(8f), style = fx5)
            drawRect(rim, Offset(x + 50f, y - 10f), Size(8f, 20f))
            val segs = lvl * 5f
            val col = when {
                lvl < 0.25f -> Color(0xFFFF4757)
                lvl < 0.6f -> Color(0xFFFFB020)
                else -> Color(0xFF2ED573)
            }
            for (sgi in 0..4) {
                var on = clamp01(segs - sgi)
                if (sgi == segs.toInt() && lvl < 1f) on *= 0.5f + 0.5f * abs(osc(t, 10f))
                if (on <= 0.02f) continue
                drawRect(col.copy(alpha = on * al), Offset(x - 46f + 8f + sgi * 16f, y - 14f), Size(12f, 28f))
            }
            withTransform({ translate(x, y - 50f) }) {
                drawPath(bolt, FX_INK.copy(alpha = al * 0.7f), style = fx5)
                drawPath(bolt, Color(0xFFFFC107).copy(alpha = al * (0.65f + 0.35f * abs(osc(t, 6f)))))
            }
        }
    }

    /** Hearts floating up around the robot (love), in sprite space. */
    private fun DrawScope.loveHearts(t: Float, e: Float) {
        for (j in 0..6) {
            val qq = (t / LOOP * 2f + j / 7f) % 1f
            val x = LOVE_X[j] * 1.15f - 40f + 24f * sin(TAU * (qq * 2f + j / 3f))
            val y = 330f - 420f * qq
            val a = sm(qq / 0.15f) * (1f - qq).pow(0.8f) * e
            val c = if (j % 2 == 1) HEART_RED else HEART_LIGHT
            outlinedUnit(heart, x, y, 32f * (0.45f + 0.35f * qq + 0.1f * (j % 3)) * FXS, c.copy(alpha = a.coerceIn(0f, 1f)))
        }
    }

    /** Stars circling the head (dizzy): the ones behind the head are drawn before the robot. Head space. */
    private fun DrawScope.dizzyStars(t: Float, e: Float, back: Boolean) {
        for (j in 0..2) {
            val th = TAU * (t / LOOP * 3f) + j * TAU / 3f
            val dd = sin(th)
            if ((dd < 0f) != back) continue
            outlinedUnit(
                star, 266f + 220f * cos(th), 40f + 40f * dd, (8f + 3f * dd) * 2f * FXS,
                Color(0xFFFFC21A).copy(alpha = ((0.7f + 0.3f * dd) * e).coerceIn(0f, 1f)), rot = t * 90f
            )
        }
    }

    /** Confetti raining over the robot (celebrate). anims.py frame (420×540, robot at half size) → sprite space. */
    private fun DrawScope.confetti(t: Float, e: Float, back: Boolean) {
        if (e <= 0.01f) return
        for (j in 0 until 28) {
            if ((j % 3 == 0) != back) continue
            val kk = 1f + (j % 2)
            val qq = (t / LOOP * kk + j * 0.37f) % 1f
            val fx = ((j * 97 + 23) % 420) + 14f * sin(TAU * (qq * 3f + j * 0.2f))
            val fy = -20f + (540f * 0.95f + 40f) * qq
            val ang = TAU * qq * 4f * (if (j % 3 != 0) 1f else -1f) + j
            val x = FEET_X + (fx - 210f) * 2f
            val y = FEET_Y + (fy - 468f) * 2f
            val co = cos(ang)
            val si = sin(ang)
            path.reset()
            var first = true
            for ((u0, v0) in CONF_RECT) {
                val u = u0 * FXS
                val v = v0 * FXS
                val px = x + co * u - si * v
                val py = y + si * u * 0.6f + co * v
                if (first) { path.moveTo(px, py); first = false } else path.lineTo(px, py)
            }
            path.close()
            drawPath(path, CONFETTI[j % CONFETTI.size].copy(alpha = e.coerceIn(0f, 1f)))
        }
    }

    // ---- the treat: a battery ----

    override fun DrawScope.drawTreat() {
        drawRoundRect(Color(0xFF2B2B33), Offset(-0.5f, -0.75f), Size(1f, 1.6f), CornerRadius(0.18f))
        drawRect(Color(0xFF2B2B33), Offset(-0.2f, -0.95f), Size(0.4f, 0.24f))
        drawRoundRect(Color(0xFF5AE182), Offset(-0.36f, -0.6f), Size(0.72f, 1.3f), CornerRadius(0.1f))
        unit(0f, 0.05f, 0.022f) { drawPath(bolt, GOLD) }
    }

    override fun DrawScope.drawFx(variant: Int, alpha: Float) {
        drawPath(sparkle, CYAN.copy(alpha = alpha))
    }

    companion object {
        private val IDLE_CLIPS = arrayOf(
            PetExpr.SCAN, PetExpr.LAUGH, PetExpr.SHY, PetExpr.LOVE, PetExpr.THINK, PetExpr.CHARGE, PetExpr.SURPRISED,
            PetExpr.CELEBRATE, PetExpr.SAD, PetExpr.DIZZY, PetExpr.ANGRY
        )
        private val LOVE_X = floatArrayOf(90f, 470f, 160f, 400f, 60f, 520f, 262f)
        private val CLOUD = arrayOf(
            floatArrayOf(-22f, 4f, 14f), floatArrayOf(0f, -6f, 19f), floatArrayOf(22f, 2f, 15f),
            floatArrayOf(8f, 8f, 14f), floatArrayOf(-10f, 8f, 13f)
        )
        private val BEAM = arrayOf(30f to 0.10f, 14f to 0.20f, 5f to 0.6f)
        private val CONF_RECT = arrayOf(-12f to -6f, 12f to -6f, 12f to 6f, -12f to 6f)
    }
}
