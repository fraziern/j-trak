package dev.jtrack.core.detect

/** Axis-aligned box: corners in pixels of whichever space the caller says (input or video). */
data class Box(
    val x1: Double,
    val y1: Double,
    val x2: Double,
    val y2: Double,
)

/** One box's color: hue in degrees [0, 360), saturation and value in [0, 1]. */
data class ColorSample(
    val hueDeg: Double,
    val saturation: Double,
    val value: Double,
    val pixels: Int,
)

data class Detection(
    val box: Box,
    val score: Double,
    val classId: Int,
    /** The color of the pixels in the box, when the detector looked. */
    val color: ColorSample? = null,
)

/** COCO class ids used by the pretrained models. */
object CocoClass {
    const val PERSON = 0
    const val SPORTS_BALL = 32
}
