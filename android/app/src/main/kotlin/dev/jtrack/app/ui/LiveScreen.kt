package dev.jtrack.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.jtrack.app.pipeline.HudState
import dev.jtrack.app.pipeline.LivePipeline
import dev.jtrack.core.detect.ballColorNames
import java.util.Locale

private val classColors =
    listOf(
        Color.Red,
        Color.Green,
        Color(0xFF5078FF),
        Color.Gray,
        Color(0xFFB450FF),
        Color.White,
        Color(0xFF64DCFF),
    )

/** The live camera picture (mirrored like a selfie, display only), the detector's boxes and the HUD. */
@Composable
fun LiveScreen(
    pipeline: LivePipeline,
    permissionDenied: Boolean,
) {
    val view by pipeline.view.collectAsState()
    val hud by pipeline.hud.collectAsState()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val v = view
        if (v != null) {
            Canvas(Modifier.fillMaxSize()) {
                val scale = minOf(size.width / v.uprightWidthPx, size.height / v.uprightHeightPx)
                val drawW = v.uprightWidthPx * scale
                val drawH = v.uprightHeightPx * scale
                val left = (size.width - drawW) / 2
                val top = (size.height - drawH) / 2

                // Mirroring is a display-only transform: the data stays in unmirrored pixels.
                fun mapX(x: Double): Float {
                    val px = (x * scale).toFloat()
                    return if (v.mirrored) left + drawW - px else left + px
                }
                // The bitmap is drawn unmirrored and flipped by scaling the canvas about the picture's center.
                scale(if (v.mirrored) -1f else 1f, 1f, Offset(left + drawW / 2, top + drawH / 2)) {
                    drawImage(
                        v.picture.asImageBitmap(),
                        srcSize = IntSize(v.picture.width, v.picture.height),
                        dstOffset = IntOffset(left.toInt(), top.toInt()),
                        dstSize = IntSize(drawW.toInt(), drawH.toInt()),
                    )
                }
                for (d in v.detections) {
                    val xa = mapX(d.box.x1)
                    val xb = mapX(d.box.x2)
                    val color = classColors.getOrElse(d.classId) { Color.Yellow }
                    drawRect(
                        color,
                        topLeft = Offset(minOf(xa, xb), top + (d.box.y1 * scale).toFloat()),
                        size = Size(kotlin.math.abs(xb - xa), ((d.box.y2 - d.box.y1) * scale).toFloat()),
                        style = Stroke(width = 3f),
                    )
                }
            }
        }
        Hud(hud, permissionDenied, Modifier.padding(8.dp))
    }
}

@Composable
private fun Hud(
    hud: HudState,
    permissionDenied: Boolean,
    modifier: Modifier,
) {
    Column(modifier.background(Color(0x99000000)).padding(6.dp)) {
        val style = FontFamily.Monospace
        if (permissionDenied) Text("The camera permission is needed to track the balls.", color = Color.Yellow, fontSize = 13.sp)
        Text("camera ${hud.camera}", color = Color.White, fontFamily = style, fontSize = 11.sp)
        Text(String.format(Locale.US, "capture %.1f fps", hud.captureFps), color = Color.White, fontFamily = style, fontSize = 11.sp)
        Text(
            String.format(Locale.US, "detect %.1f/s %s", hud.detectionsPerSec, hud.cadence),
            color = Color.White,
            fontFamily = style,
            fontSize = 11.sp,
        )
        Text("ms ${hud.detectMs}", color = Color.White, fontFamily = style, fontSize = 11.sp)
        Text("boxes ${hud.boxes}  thermal ${hud.thermal}", color = Color.White, fontFamily = style, fontSize = 11.sp)
        hud.warning?.let { Text(it, color = Color.Yellow, fontSize = 11.sp) }
        hud.error?.let { Text("error: $it", color = Color.Red, fontSize = 11.sp) }
        Text(ballColorNames.joinToString(" "), color = Color.Gray, fontFamily = style, fontSize = 9.sp)
    }
}
