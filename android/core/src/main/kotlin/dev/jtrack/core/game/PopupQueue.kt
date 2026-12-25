package dev.jtrack.core.game

// The line the arcade popups wait in (SPEC 5.11), as `src/ui/arcadePopups.ts` keeps it: popups that fire together
// start [POPUP_GAP_SEC] apart (or the queue's own gap) so two never write over each other. Pure: the caller gives the
// time.

/** How long a popup rises and fades. */
const val POPUP_LIFE_SEC = 1.8

/** A popup starts at least this long after the one before it. */
const val POPUP_GAP_SEC = 0.65

/** The most popups waiting; a longer line drops the oldest waiting one. */
const val POPUP_MAX_QUEUED = 6

/** A popup on the stage; [dxUnit] and [tiltUnit] (-0.5..0.5 each) are its sideways spread and tilt. */
data class ActivePopup(
    val popup: ArcadePopup,
    val ageSec: Double,
    val dxUnit: Double,
    val tiltUnit: Double,
)

class PopupQueue(
    private val gapSec: Double = POPUP_GAP_SEC,
    private val random: () -> Double = { Math.random() },
) {
    private class Shown(
        val popup: ArcadePopup,
        val startSec: Double,
        val dxUnit: Double,
        val tiltUnit: Double,
    )

    private val waiting = ArrayDeque<ArcadePopup>()
    private val shown = ArrayList<Shown>()
    private var lastStartSec = Double.NEGATIVE_INFINITY

    fun show(popup: ArcadePopup) {
        waiting.addLast(popup)
        if (waiting.size > POPUP_MAX_QUEUED) waiting.removeFirst()
    }

    fun clear() {
        waiting.clear()
        shown.clear()
        lastStartSec = Double.NEGATIVE_INFINITY
    }

    /** Starts the next waiting popup if its turn has come (at most one per call); returns it, or null. */
    fun advance(nowSec: Double): ArcadePopup? {
        shown.removeAll { nowSec - it.startSec >= POPUP_LIFE_SEC || nowSec < it.startSec }
        if (nowSec < lastStartSec) lastStartSec = Double.NEGATIVE_INFINITY // the clock restarted (another clip)
        if (waiting.isEmpty() || nowSec < lastStartSec + gapSec) return null
        val next = waiting.removeFirst()
        lastStartSec = nowSec
        shown.add(Shown(next, nowSec, random() - 0.5, random() - 0.5))
        return next
    }

    fun active(nowSec: Double): List<ActivePopup> =
        shown
            .filter { nowSec - it.startSec in 0.0..POPUP_LIFE_SEC }
            .map { ActivePopup(it.popup, nowSec - it.startSec, it.dxUnit, it.tiltUnit) }
}
