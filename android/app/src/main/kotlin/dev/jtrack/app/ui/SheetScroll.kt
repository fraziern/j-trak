package dev.jtrack.app.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/** `verticalScroll` for the list in a bottom sheet: see [SheetPull]. */
@Composable
internal fun Modifier.sheetScroll(): Modifier {
    val scroll = rememberScrollState()
    val pull = remember(scroll) { SheetPull { scroll.value == 0 } }
    return nestedScroll(pull).verticalScroll(scroll)
}

/**
 * Decides whether pulling a sheet's list down moves the sheet. A swipe that starts with the list at its top does, so
 * the sheet can be swiped away from anywhere on it: its handle is so near the screen's edge that a swipe there can open
 * Android's own panel. A swipe that scrolls the list back to its top does not: the list would hand the rest of it to
 * the sheet, which would start to close.
 */
internal class SheetPull(
    private val atTop: () -> Boolean,
) : NestedScrollConnection {
    private var newSwipe = true
    private var movesSheet = false

    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source == NestedScrollSource.UserInput) {
            movesSheet = (newSwipe || movesSheet) && atTop()
            newSwipe = false
        }
        return Offset.Zero
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = if (movesSheet) Offset.Zero else Offset(0f, available.y.coerceAtLeast(0f))

    /** The finger is up; what the list still does on its own belongs to this swipe. */
    override suspend fun onPreFling(available: Velocity): Velocity {
        newSwipe = true
        return Velocity.Zero
    }

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity = if (movesSheet) Velocity.Zero else Velocity(0f, available.y.coerceAtLeast(0f))
}
