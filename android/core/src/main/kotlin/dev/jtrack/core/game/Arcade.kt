package dev.jtrack.core.game

// Arcade popups (SPEC 5.11): the messages that pop up for throw milestones, for juggling without a stop, and for tempo
// streaks. Port of `src/game/arcade.ts`, but for the time without a stop, which takes the place of the web's hit
// streaks (SPEC N12). Pure: no audio, no clock. The tracker sees each scored throw and says which popups it earns.

/** What a popup is for; the sound pack plays a sound by it and the style colors it. */
enum class ArcadeKind { TOSSES, STREAK, GROOVE }

data class ArcadePopup(
    val kind: ArcadeKind,
    val text: String,
    /** The throws in all or on tempo, or the seconds without a stop, that earned it. */
    val count: Int,
    /** Bonus points the message awards (Points mode); 0 for none. */
    val points: Int,
)

/** Points for an in-the-groove message. */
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

/** Juggling without a stop is called out each time it reaches another this many seconds. */
const val NONSTOP_STEP_SEC = 20

fun isGroove(run: Int): Boolean = run == GROOVE_AT || (run > GROOVE_AT && (run - GROOVE_AT) % GROOVE_STEP == 0)

/** One round's popups. [reset] at the start of a round. */
class ArcadeTracker {
    private var tosses = 0
    private var nonstopSteps = 0
    private var grooveRun = 0

    fun reset() {
        tosses = 0
        nonstopSteps = 0
        grooveRun = 0
    }

    /** A scored throw (a hit or a miss; not a low pass), how the throw rate stood, and the time since the last stop. */
    fun onThrow(
        tempo: TempoClass?,
        nonstopSec: Double,
    ): List<ArcadePopup> {
        val popups = ArrayList<ArcadePopup>()
        tosses++
        val steps = (nonstopSec / NONSTOP_STEP_SEC).toInt()
        val newStep = steps > nonstopSteps
        nonstopSteps = steps
        grooveRun = if (tempo == TempoClass.ON_TEMPO) grooveRun + 1 else 0
        if (isGroove(grooveRun)) {
            val text = "IN THE GROOVE! +$ARCADE_BONUS_POINTS"
            popups.add(ArcadePopup(ArcadeKind.GROOVE, text, grooveRun, ARCADE_BONUS_POINTS))
        }
        if (newStep) {
            // No points: not stopping counts in the round's score.
            val sec = steps * NONSTOP_STEP_SEC
            popups.add(ArcadePopup(ArcadeKind.STREAK, "$sec SECONDS NONSTOP!", sec, 0))
        }
        if (isMilestone(tosses)) popups.add(ArcadePopup(ArcadeKind.TOSSES, "$tosses TOSSES!", tosses, 0))
        return popups
    }
}
