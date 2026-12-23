package com.iad.turtles.core.data

/**
 * Tunable detection and processing parameters. Defaults come from the reference model repository.
 */
data class AppSettings(
    /** Only detections with confidence >= 80% count as a turtle. */
    val confidenceThreshold: Float = 0.80f,
    val iouThreshold: Float = 0.7f,
    val maxDetections: Int = 300,
    val maxCropsPerFrame: Int = 10,
    val analysisIntervalMs: Long = 250L,
    val confirmations: Int = 2,
    val cooldownMs: Long = 2_000L,
    val rearmMs: Long = 1_500L,
    val offlineFrameIntervalMs: Long = 1_000L,
    val offlineSegmentGapMs: Long = 2_000L,
    val cropJpegQuality: Int = 90,
    val whiteListedMaxImageBytes: Long = 50L * 1024 * 1024,
    val whiteListedMaxVideoBytes: Long = 500L * 1024 * 1024,
)

object FeatureFlags {
    const val facebookPublishingEnabled = false
}

object DetectionDefaults {
    const val MODEL_ASSET_PATH = "models/best.onnx"
    const val MODEL_INPUT_SIZE = 640
    const val MODEL_CLASS_NAME = "turtle"
    const val ONNX_INTRA_OP_THREADS = 2
}
