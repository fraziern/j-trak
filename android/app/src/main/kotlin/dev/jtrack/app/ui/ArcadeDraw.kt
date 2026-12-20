package dev.jtrack.app.ui

import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import dev.jtrack.core.game.ActivePopup
import dev.jtrack.core.game.ArcadeKind
import dev.jtrack.core.game.POPUP_LIFE_SEC
import kotlin.math.min

// The arcade popups (SPEC 5.11) as the web's style.css draws them: big italic outlined text with a vertical gradient
// that pops in, rises and fades. A glow would need a blur per frame, so a hard shadow in the edge color stands in.

/** The look of a kind: gradient top and bottom, and the edge, as ARGB. */
private class PopupColors(
    val top: Int,
    val bottom: Int,
    val edge: Int,
)

private val tosses = PopupColors(0xFFB6F7FF.toInt(), 0xFF1EA0FF.toInt(), 0xFF06285C.toInt())
private val streak = PopupColors(0xFFFFD0F0.toInt(), 0xFFFF2FA0.toInt(), 0xFF55003A.toInt())
private val groove = PopupColors(0xFFD6FFB0.toInt(), 0xFF22D05A.toInt(), 0xFF08400F.toInt())

private fun colorsOf(kind: ArcadeKind): PopupColors =
    when (kind) {
        ArcadeKind.TOSSES -> tosses
        ArcadeKind.STREAK -> streak
        ArcadeKind.GROOVE -> groove
    }

private const val TEXT_FRACTION = 0.09f
private const val MIN_TEXT_PX = 40f
private const val SPREAD_FRACTION = 0.1f
private const val TILT_DEG = 10f
private const val BASELINE_FRACTION = 0.9f
private const val EDGE_EM = 0.16f
private const val SHADOW_EM = 0.06f

// The web's keyframes: pop in to 12 %, settle by 25 %, then fade out while rising.
private const val POP_AT = 0.12
private const val SETTLE_AT = 0.25
private const val POP_SCALE_FROM = 0.4
private const val POP_SCALE = 1.25
private const val RISE_POP = 0.04
private const val RISE_SETTLE = 0.08
private const val RISE_END = 0.42

private val fillPaint =
    Paint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
    }
private val edgePaint =
    Paint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

private fun mix(
    from: Double,
    to: Double,
    f: Double,
): Double = from + (to - from) * f

fun DrawScope.drawPopups(popups: List<ActivePopup>) {
    if (popups.isEmpty()) return
    val textPx = maxOf(MIN_TEXT_PX, min(size.width, size.height) * TEXT_FRACTION)
    for (p in popups) {
        val f = (p.ageSec / POPUP_LIFE_SEC).coerceIn(0.0, 1.0)
        val (alpha, scale, rise) =
            when {
                f < POP_AT -> Triple(f / POP_AT, mix(POP_SCALE_FROM, POP_SCALE, f / POP_AT), mix(0.0, RISE_POP, f / POP_AT))
                f < SETTLE_AT -> {
                    val k = (f - POP_AT) / (SETTLE_AT - POP_AT)
                    Triple(1.0, mix(POP_SCALE, 1.0, k), mix(RISE_POP, RISE_SETTLE, k))
                }
                else -> {
                    val k = (f - SETTLE_AT) / (1 - SETTLE_AT)
                    Triple(1.0 - k, 1.0, mix(RISE_SETTLE, RISE_END, k))
                }
            }
        val c = colorsOf(p.popup.kind)
        val x = size.width / 2 + (p.dxUnit * 2 * SPREAD_FRACTION * size.width).toFloat()
        val y = size.height * BASELINE_FRACTION - (rise * size.height).toFloat()
        val a = (alpha * 255).toInt().coerceIn(0, 255)
        val canvas = drawContext.canvas.nativeCanvas
        canvas.save()
        canvas.rotate((p.tiltUnit * TILT_DEG).toFloat(), x, y)
        canvas.scale(scale.toFloat(), scale.toFloat(), x, y)
        for (paint in listOf(edgePaint, fillPaint)) {
            paint.textSize = textPx
            paint.textSkewX = -0.25f
            paint.isFakeBoldText = true
        }
        edgePaint.strokeWidth = textPx * EDGE_EM
        edgePaint.color = c.edge
        edgePaint.alpha = a
        canvas.drawText(p.popup.text, x, y + textPx * SHADOW_EM, edgePaint) // the drop shadow
        canvas.drawText(p.popup.text, x, y, edgePaint)
        fillPaint.shader = LinearGradient(0f, y - textPx, 0f, y, c.top, c.bottom, Shader.TileMode.CLAMP)
        fillPaint.alpha = a
        canvas.drawText(p.popup.text, x, y, fillPaint)
        canvas.restore()
    }
}
