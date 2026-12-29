package dev.jtrack.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The live screen's thin line icons, in the style of a camera app. `Icon` tints them. */
internal object ControlIcons {
    val Settings =
        lineIcon("Settings", "M3 7H13M19 7H21M3 17H5M11 17H21" + circle(16f, 7f, 3f) + circle(8f, 17f, 3f))
    private val threeBalls = ballsIcon(3.7f, 12f to 6.5f, 6.5f to 16f, 17.5f to 16f)
    private val fourBalls = ballsIcon(3.6f, 7f to 7f, 17f to 7f, 7f to 17f, 17f to 17f)
    private val fiveBalls = ballsIcon(3.2f, 5.5f to 5.5f, 18.5f to 5.5f, 12f to 12f, 5.5f to 18.5f, 18.5f to 18.5f)

    /** As many balls as [count], one of `BALL_COUNTS`. */
    fun balls(count: Int): ImageVector =
        when (count) {
            4 -> fourBalls
            5 -> fiveBalls
            else -> threeBalls
        }

    /** Bars of a chart: a clock, the usual sign for a history, would look like [Timer]. */
    val History = lineIcon("History", "M3.5 20.5H20.5M7 16.5V12M12 16.5V4.5M17 16.5V8.5")
    val Timer = lineIcon("Timer", "M12 13.5V9.5M9.5 2.5H14.5" + circle(12f, 13.5f, 7.5f))
    val Edit = lineIcon("Edit", "M4 20L5 15.5L16 4.5L19.5 8L8.5 19ZM13.5 7L17 10.5")

    /** The two targets with a spark over them: they are placed for you. */
    val Suggest =
        lineIcon(
            "Suggest",
            "M12 2.5L13 5L15.5 6L13 7L12 9.5L11 7L8.5 6L11 5Z" + circle(6f, 15f, 4f) + circle(18f, 15f, 4f),
        )
    val Close = lineIcon("Close", "M5 5L19 19M19 5L5 19")
}

private const val GRID = 24f
private const val LINE_WIDTH = 1.6f

private fun circle(
    x: Float,
    y: Float,
    r: Float,
): String = "M${x - r} ${y}A$r $r 0 1 1 ${x + r} ${y}A$r $r 0 1 1 ${x - r} ${y}Z"

private fun ballsIcon(
    r: Float,
    vararg centers: Pair<Float, Float>,
): ImageVector = lineIcon("${centers.size} balls", centers.joinToString("") { (x, y) -> circle(x, y, r) })

private fun lineIcon(
    name: String,
    path: String,
): ImageVector =
    ImageVector
        .Builder(name, defaultWidth = GRID.dp, defaultHeight = GRID.dp, viewportWidth = GRID, viewportHeight = GRID)
        .addPath(
            addPathNodes(path),
            stroke = SolidColor(Color.White),
            strokeLineWidth = LINE_WIDTH,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
