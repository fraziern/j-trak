package dev.jtrack.app.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

/**
 * A bottom sheet with a list, which scrolling the list does not close by accident (see [SheetPull]). It opens all the way
 * at once: from half open, a flick up only opened it further, and the way back down then closed it. The side margins
 * belong to the list ([listModifier]), because a swipe that starts beside the list always moves the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScrollingSheet(
    onDismiss: () -> Unit,
    listModifier: Modifier = Modifier,
    spacing: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            listModifier.fillMaxWidth().sheetScroll().padding(horizontal = SHEET_MARGIN),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
}

private val SHEET_MARGIN = 24.dp

/** `verticalScroll` for the list in a bottom sheet: see [SheetPull]. */
@Composable
private fun Modifier.sheetScroll(): Modifier {
    val scroll = rememberScrollState()
    val pull = remember(scroll) { SheetPull(SystemClock::uptimeMillis) { scroll.value == 0 } }
    return nestedScroll(pull).verticalScroll(scroll)
}

/**
 * Decides whether pulling a sheet's list down moves the sheet. A swipe that starts with the list at its top does, so
 * the sheet can be swiped away from anywhere on it: its handle is so near the screen's edge that a swipe there can open
 * Android's own panel. A swipe that scrolls the list back to its top does not: the list would hand the rest of it to
 * the sheet, which would start to close. Nor does a swipe within [SHEET_REST_MS] of the list last moving: after a few
 * quick flicks back up, the one after the list has reached its top is still meant for the list.
 */
internal class SheetPull(
    private val nowMs: () -> Long,
    private val atTop: () -> Boolean,
) : NestedScrollConnection {
    private var newSwipe = true
    private var movesSheet = false
    private var listMovedMs: Long? = null

    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source == NestedScrollSource.UserInput) {
            val rested = listMovedMs?.let { nowMs() - it >= SHEET_REST_MS } ?: true
            movesSheet = ((newSwipe && rested) || movesSheet) && atTop()
            newSwipe = false
        }
        return Offset.Zero
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (consumed.y != 0f) listMovedMs = nowMs()
        return if (movesSheet) Offset.Zero else Offset(0f, available.y.coerceAtLeast(0f))
    }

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

/** How long the list must have been still before a swipe down from its top moves the sheet. */
internal const val SHEET_REST_MS = 700L
