package dev.jtrack.app.detect

import dev.jtrack.app.capture.CapturedFrame

/**
 * A ball detector: a camera frame in, boxes in upright unmirrored source pixels out. The pipeline depends on this,
 * not on ONNX Runtime, so another model, backend (XNNPACK, a GPU or NPU path) or a fake can replace it (CLAUDE.md).
 * Call [detect] from one thread.
 */
interface Detector : AutoCloseable {
    fun detect(frame: CapturedFrame): DetectionResult
}
