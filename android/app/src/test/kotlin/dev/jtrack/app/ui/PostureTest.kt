package dev.jtrack.app.ui

import android.graphics.Rect
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class PostureTest {
    private class Fold(
        override val state: FoldingFeature.State,
        override val orientation: FoldingFeature.Orientation,
    ) : FoldingFeature {
        override val occlusionType = FoldingFeature.OcclusionType.NONE
        override val isSeparating = false
        override val bounds = Rect()
    }

    private fun info(
        state: FoldingFeature.State,
        orientation: FoldingFeature.Orientation,
    ) = WindowLayoutInfo(listOf(Fold(state, orientation)))

    @Test
    fun coverScreenInLandscapeIsCoverThoughItIsWide() {
        assertEquals(Layout.COVER, postureOf(960, 411, null).layout)
    }

    @Test
    fun largeWindowIsInner() {
        assertEquals(Layout.INNER, postureOf(832, 750, WindowLayoutInfo(emptyList())).layout)
        assertEquals(Layout.INNER, postureOf(LARGE_MIN_DP, LARGE_MIN_DP, null).layout)
    }

    @Test
    fun halfOpenHorizontalHingeIsTabletop() {
        val p = postureOf(832, 750, info(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.HORIZONTAL))
        assertEquals(Layout.TABLETOP, p.layout)
    }

    @Test
    fun halfOpenVerticalHingeIsNotTabletop() {
        val p = postureOf(832, 750, info(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.VERTICAL))
        assertEquals(Layout.INNER, p.layout)
    }

    @Test
    fun flatHingeIsNotTabletop() {
        val p = postureOf(832, 750, info(FoldingFeature.State.FLAT, FoldingFeature.Orientation.HORIZONTAL))
        assertEquals(Layout.INNER, p.layout)
    }
}
