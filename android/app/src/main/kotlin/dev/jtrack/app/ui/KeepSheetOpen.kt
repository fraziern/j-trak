package dev.jtrack.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity

/**
 * Put before `verticalScroll` in a bottom sheet (`Modifier.nestedScroll(KeepSheetOpen)`): scrolling the list back to its
 * top never pulls the sheet down. Without it the list hands the rest of the swipe to the sheet, which starts to close.
 * The sheet's handle, a tap outside it and Back still close it, and pulling the list up still opens a half-open sheet.
 */
internal object KeepSheetOpen : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = Offset(0f, available.y.coerceAtLeast(0f))

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity = Velocity(0f, available.y.coerceAtLeast(0f))
}
