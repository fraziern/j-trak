package dev.jtrack.core.game

// Arcade popups (SPEC 5.11): the messages that pop up for throw milestones, for a higher multiplier, and for tempo
// streaks. Port of `src/game/arcade.ts`, but the multiplier takes the place of the web's hit streaks, and no message
// gives points (SPEC N12). Pure: no audio, no clock. The tracker sees each scored throw and says which popups it earns.

/** What a popup is for; the sound pack plays a sound by it ([ArcadePopup.sound]). */
enum class ArcadeKind { TOSSES, STREAK, GROOVE }

data class ArcadePopup(
    val kind: ArcadeKind,
    val text: String,
    /** The throws in all or on tempo that earned it, or the multiplier reached. */
    val count: Int,
) {
    /** The name of its sound in the sound pack: "2x" and "4x" for the multiplier, else its kind's. */
    val sound: String get() = if (kind == ArcadeKind.STREAK) "${count}x" else kind.name.lowercase()
}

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

fun isGroove(run: Int): Boolean = run == GROOVE_AT || (run > GROOVE_AT && (run - GROOVE_AT) % GROOVE_STEP == 0)

/** One round's popups. [reset] at the start of a round. */
class ArcadeTracker {
    private var tosses = 0
    private var multiplier = 1
    private var grooveRun = 0

    fun reset() {
        tosses = 0
        multiplier = 1
        grooveRun = 0
    }

    /** A scored throw (a hit or a miss; not a low pass), how the throw rate stood, and its multiplier. */
    fun onThrow(
        tempo: TempoClass?,
        multiplier: Int,
    ): List<ArcadePopup> {
        val popups = ArrayList<ArcadePopup>()
        tosses++
        val higher = multiplier > this.multiplier
        this.multiplier = multiplier
        grooveRun = if (tempo == TempoClass.ON_TEMPO) grooveRun + 1 else 0
        if (isGroove(grooveRun)) {
            popups.add(ArcadePopup(ArcadeKind.GROOVE, "IN THE GROOVE!", grooveRun))
        }
        if (higher) popups.add(ArcadePopup(ArcadeKind.STREAK, "${multiplier}x POINTS!", multiplier))
        if (isMilestone(tosses)) popups.add(ArcadePopup(ArcadeKind.TOSSES, "$tosses TOSSES!", tosses))
        return popups
    }
}
