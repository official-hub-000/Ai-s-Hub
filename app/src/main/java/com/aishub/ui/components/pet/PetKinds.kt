package com.aishub.ui.components.pet

import android.content.Context
import com.aishub.i18n.L
import org.json.JSONObject

/**
 * The pet. There is one now: the robot buddy (its old siblings Gemmy, Kitsu, Frost, Beep, Mochi, Cinder, Mist and Lotl
 * were retired; settings saved with their ids load as the robot). [id] is what Settings saves; [emoji] follows its
 * name in "I'm …!", [treatEmoji] is on the menu's Treat chip.
 */
enum class PetKind(val id: String, val emoji: String, val treatEmoji: String, val specialEmoji: String) {
    ROBOT("robot", "🤖", "🔋", "📡");

    val displayName: String get() = L.pets.robot.name

    /** A few words under the name in the pet grid. */
    val tag: String get() = L.pets.robot.tag

    /** What it is and does (the pet's own settings page). */
    val about: String get() = L.pets.robot.about

    /** The color sets (palette index = position): the robot keeps its original artwork. */
    val lookNames: List<String> get() = listOf(L.pets.looks.classic)

    /** The pet's one extra choice, or null (the robot has none). */
    val optionLabel: String? get() = null

    val optionValues: List<String> get() = emptyList()

    val defaultOption: Int get() = 0

    /** The signature move's name on the long-press menu and in Settings. */
    @Suppress("UNUSED_PARAMETER")
    fun specialLabel(look: PetLook): String = L.pets.robot.special

    companion object {
        fun of(id: String?): PetKind = entries.firstOrNull { it.id == id } ?: ROBOT
    }
}

/** One pet's look: color set, its extra option (-1 = the pet's default) and a nickname ("" = its own name). */
data class PetLook(val palette: Int = 0, val option: Int = -1, val nickname: String = "") {
    fun option(kind: PetKind): Int = if (option in kind.optionValues.indices) option else kind.defaultOption
    fun name(kind: PetKind): String = nickname.trim().ifEmpty { kind.displayName }
}

/** Ready-made battery / smoothness settings: still after [restAfter] s (0 = never), hover and moving frame rates. */
enum class PetPower(val restAfter: Int, val idleFps: Int, val moveFps: Int) {
    SAVER(2, 20, 30),
    BALANCED(5, 30, 0),
    LIVELY(15, 30, 0),
    ALWAYS(0, 30, 0)
}

/**
 * Settings → Pets (saved as one JSON text). On/off stays the old "Gemmy enabled" switch, so existing choices carry over.
 * [restAfterS] / [sleepAfterS] 0 = never; [moveFps] 0 = every screen frame; [activity] 0 off … 3 often.
 */
data class PetSettings(
    val kind: PetKind = PetKind.ROBOT,
    val size: Float = 1f,
    val opacity: Float = 1f,
    val activity: Int = 2,
    val wander: Boolean = true,
    val sleepAfterS: Int = 50,
    val speech: Boolean = true,
    val bubbleTime: Float = 1f,
    val agentReact: Boolean = true,
    val haptics: Boolean = true,
    val effects: Boolean = true,
    val hideWithKeyboard: Boolean = false,
    val restAfterS: Int = 5,
    val idleFps: Int = 30,
    val moveFps: Int = 0,
    val looks: Map<PetKind, PetLook> = emptyMap()
) {
    fun look(k: PetKind = kind): PetLook = looks[k] ?: PetLook()
    fun withLook(k: PetKind, look: PetLook) = copy(looks = looks + (k to look))

    /** The preset these values match, or null (custom). */
    val power: PetPower? get() = PetPower.entries.firstOrNull { it.restAfter == restAfterS && it.idleFps == idleFps && it.moveFps == moveFps }
    fun withPower(p: PetPower) = copy(restAfterS = p.restAfter, idleFps = p.idleFps, moveFps = p.moveFps)

    internal fun tuning() = PetTuning(
        restAfterS = if (restAfterS <= 0) NEVER_S else restAfterS.toFloat(),
        sleepAfterS = if (sleepAfterS <= 0) NEVER_S else sleepAfterS.toFloat(),
        trickEvery = when (activity) {
            0 -> 0f
            1 -> 2f
            3 -> 0.5f
            else -> 1f
        },
        wander = wander,
        speech = speech,
        bubbleTime = bubbleTime,
        agentReact = agentReact,
        haptics = haptics,
        effects = effects,
        idleFps = idleFps,
        moveFps = moveFps
    )

    fun toJson(): String = JSONObject().apply {
        put("kind", kind.id)
        put("size", size.toDouble())
        put("opacity", opacity.toDouble())
        put("activity", activity)
        put("wander", wander)
        put("sleepAfter", sleepAfterS)
        put("speech", speech)
        put("bubble", bubbleTime.toDouble())
        put("agent", agentReact)
        put("haptics", haptics)
        put("effects", effects)
        put("hideKb", hideWithKeyboard)
        put("restAfter", restAfterS)
        put("idleFps", idleFps)
        put("moveFps", moveFps)
        put("looks", JSONObject().apply {
            looks.forEach { (k, l) -> put(k.id, JSONObject().put("p", l.palette).put("o", l.option).put("n", l.nickname)) }
        })
    }.toString()

    companion object {
        val SIZES = 0.6f..1.6f
        val OPACITIES = 0.35f..1f
        val REST_AFTER = listOf(2, 5, 10, 15, 30, 60, 0)
        val SLEEP_AFTER = listOf(30, 50, 120, 300, 0)
        val IDLE_FPS = listOf(15, 20, 30, 60)
        val MOVE_FPS = listOf(30, 60, 0)

        fun fromJson(json: String?): PetSettings {
            if (json.isNullOrBlank()) return PetSettings()
            return runCatching {
                val o = JSONObject(json)
                val looks = HashMap<PetKind, PetLook>()
                o.optJSONObject("looks")?.let { lo ->
                    lo.keys().forEach { id ->
                        val k = PetKind.entries.firstOrNull { it.id == id } ?: return@forEach
                        val l = lo.optJSONObject(id) ?: return@forEach
                        looks[k] = PetLook(
                            palette = 0,
                            option = l.optInt("o", -1),
                            nickname = l.optString("n", "").take(24)
                        )
                    }
                }
                PetSettings(
                    kind = PetKind.of(o.optString("kind")),
                    size = o.optDouble("size", 1.0).toFloat().coerceIn(SIZES.start, SIZES.endInclusive),
                    opacity = o.optDouble("opacity", 1.0).toFloat().coerceIn(OPACITIES.start, OPACITIES.endInclusive),
                    activity = o.optInt("activity", 2).coerceIn(0, 3),
                    wander = o.optBoolean("wander", true),
                    sleepAfterS = o.optInt("sleepAfter", 50).coerceAtLeast(0),
                    speech = o.optBoolean("speech", true),
                    bubbleTime = o.optDouble("bubble", 1.0).toFloat().coerceIn(0.5f, 2.5f),
                    agentReact = o.optBoolean("agent", true),
                    haptics = o.optBoolean("haptics", true),
                    effects = o.optBoolean("effects", true),
                    hideWithKeyboard = o.optBoolean("hideKb", false),
                    restAfterS = o.optInt("restAfter", 5).coerceAtLeast(0),
                    idleFps = o.optInt("idleFps", 30).coerceIn(10, 120),
                    moveFps = o.optInt("moveFps", 0).coerceIn(0, 120),
                    looks = looks
                )
            }.getOrDefault(PetSettings())
        }
    }
}

/** Builds the art for [kind] in [look] at [d] px per dp (already times the user's size). */
@Suppress("UNUSED_PARAMETER")
internal fun createPetArt(kind: PetKind, look: PetLook, d: Float, context: Context): PetArt =
    RobotArt(d, RobotSprites.get(context))

/** What the robot says: shared lines plus its own hello, taps, scan, treat and the expression clips. */
internal class PetLines(private val kind: PetKind, private val petName: String) {

    fun name(): String = L.pets.common.imName(petName, kind.emoji)

    fun hello(): String = listOf("Hi! 👋", L.pets.robot.hello, L.components.floatingMascot.heyThere, L.components.floatingMascot.helloFriend).random()

    fun tap(): String = listOf(
        L.pets.robot.tap1, L.pets.robot.tap2, L.pets.robot.tap3, L.pets.robot.tap4, L.pets.robot.tap5,
        L.components.floatingMascot.heheThatTickles, L.components.floatingMascot.needAHand,
        L.components.floatingMascot.letsBuildSomethingCool, L.components.floatingMascot.youreDoingGreat,
        name()
    ).random()

    fun special(): String = L.pets.robot.specialLine
    fun gotIt(): String = L.pets.robot.gotIt

    fun eat(): String = listOf(L.pets.common.yum, L.pets.robot.eat).random()

    fun work(): String = listOf(
        L.components.floatingMascot.onIt, "Thinking… 🤔", L.components.floatingMascot.agentIsCooking, L.pets.robot.work
    ).random()

    // the expression clips
    fun laugh(): String = L.pets.robot.laugh
    fun hmm(): String = L.pets.robot.hmm
    fun aha(): String = L.pets.robot.aha
    fun whoa(): String = L.pets.robot.whoa
    fun love(): String = L.pets.robot.love
    fun sad(): String = L.pets.robot.sad
    fun charging(): String = L.pets.robot.charging
    fun charged(): String = L.pets.robot.charged
    fun shy(): String = L.pets.robot.shy
    fun woohoo(): String = L.components.floatingMascot.woohoo

    fun grab(): String = listOf("Woah! 😲", L.components.floatingMascot.whereAreWeGoing, L.components.floatingMascot.upWeGo, L.components.floatingMascot.carefulWithMe).random()
    fun fling(): String = listOf("Wheeee! 🚀", "Yaaay! 🎢", L.components.floatingMascot.woohoo).random()
    fun ouch(): String = listOf("Ouch! 💫", L.components.floatingMascot.oof, "Bonk! 🤕").random()
    fun dizzy(): String = listOf(L.components.floatingMascot.woahDizzy, L.components.floatingMascot.theRoomIsSpinning).random()
    fun angry(): String = listOf(L.components.floatingMascot.heyStopPoking, L.components.floatingMascot.grrThatsEnough).random()
    fun wake(): String = listOf(L.components.floatingMascot.huhImAwake, L.components.floatingMascot.fiveMoreMinutes, L.components.floatingMascot.whaOhHi).random()
    fun done(): String = listOf("Done! ✨", L.components.floatingMascot.taDa, L.components.floatingMascot.allFinished).random()
    fun dance(): String = L.components.floatingMascot.letsDance
    fun nap(): String = L.components.floatingMascot.napTime
    fun bye(): String = L.components.floatingMascot.byeBye

    companion object {
        val EMPTY get() = PetLines(PetKind.ROBOT, "Robo")
    }
}
