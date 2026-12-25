package dev.jtrack.core.game

// Arcade popups (SPEC 5.11): the messages that pop up for throw and streak milestones and tempo milestones and tempo
// streaks. Port of `src/game/arcade.ts`. Pure: no audio, no clock. The tracker sees each scored throw and says which
// popups it earns.

/** What a popup is for; the sound pack plays a sound by it and the style colors it. */
enum class ArcadeKind { TOSSES, STREAK, GROOVE }

data class ArcadePopup(
    val kind: ArcadeKind,
    val text: String,
    /** The throws in all, in a row or on tempo that earned it. */
    val count: Int,
    /** Bonus points the message awards (Points mode); 0 for none. */
    val points: Int,
)

/** Points for an in-the-groove or an in-a-row message. */
const val ARCADE_BONUS_POINTS = 100

/** The first milestones; after the last one, every [MILESTONE_STEP]. */
private val milestones = listOf(10, 25, 50, 100)
private const val MILESTONE_STEP = 50

/** Consecutive on-tempo throws that earn "In the groove", then each [GROOVE_STEP] after. */
const val GROOVE_AT = 10
private const val GROOVE_STEP = 25

fun isMilestone(n: Int): Boolean {
    if (n <= 0) return false
    if (n in milestones) return true
    return n > milestones.last() && n % MILESTONE_STEP == 0
}

/** Hit streaks are called out only at multiples of 50. */
fun isStreakMilestone(n: Int): Boolean = n > 0 && n % MILESTONE_STEP == 0

fun isGroove(run: Int): Boolean = run == GROOVE_AT || (run > GROOVE_AT && (run - GROOVE_AT) % GROOVE_STEP == 0)

/** One round's popups. [reset] at the start of a round. */
class ArcadeTracker {
    private var tosses = 0
    private var streak = 0
    private var grooveRun = 0

    fun reset() {
        tosses = 0
        streak = 0
        grooveRun = 0
    }

    /** A scored throw (a hit or a miss; not a low pass) and how the throw rate stood. */
    fun onThrow(
        hit: Boolean,
        tempo: TempoClass?,
    ): List<ArcadePopup> {
        val popups = ArrayList<ArcadePopup>()
        tosses++
        streak = if (hit) streak + 1 else 0
        grooveRun = if (tempo == TempoClass.ON_TEMPO) grooveRun + 1 else 0
        if (isGroove(grooveRun)) {
            val text = "IN THE GROOVE! +$ARCADE_BONUS_POINTS"
            popups.add(ArcadePopup(ArcadeKind.GROOVE, text, grooveRun, ARCADE_BONUS_POINTS))
        }
        if (hit && isStreakMilestone(streak)) {
            val text = "$streak IN A ROW! +$ARCADE_BONUS_POINTS"
            popups.add(ArcadePopup(ArcadeKind.STREAK, text, streak, ARCADE_BONUS_POINTS))
        }
        if (isMilestone(tosses)) popups.add(ArcadePopup(ArcadeKind.TOSSES, "$tosses TOSSES!", tosses, 0))
        return popups
    }
}
