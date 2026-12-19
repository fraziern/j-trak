package dev.jtrack.app.ui

import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo

/** How the phone is held, which picks the layout. */
enum class Layout {
    /** A small screen (the cover display): the picture and the rail only. */
    COVER,

    /** A large screen (the inner display): the picture and a side panel with the stats. */
    INNER,

    /** Half open on a table: the picture on the top half, controls and stats on the bottom half. */
    TABLETOP,
}

/** The layout and, in tabletop, where the hinge is (window pixels from the top). */
data class Posture(
    val layout: Layout,
    val hingeTopPx: Int = 0,
)

/**
 * The smaller side, in dp, from which the screen counts as large. Not the width: in landscape the cover screen is about
 * 960 dp wide, wider than the inner one, but only about 410 dp high.
 */
const val LARGE_MIN_DP = 600

/** The posture for a window of [widthDp] by [heightDp] and the folding feature (if any) in [info]. */
fun postureOf(
    widthDp: Int,
    heightDp: Int,
    info: WindowLayoutInfo?,
): Posture {
    val fold = info?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull()
    if (fold != null && fold.state == FoldingFeature.State.HALF_OPENED && fold.orientation == FoldingFeature.Orientation.HORIZONTAL) {
        return Posture(Layout.TABLETOP, fold.bounds.top)
    }
    return Posture(if (minOf(widthDp, heightDp) >= LARGE_MIN_DP) Layout.INNER else Layout.COVER)
}
