package com.iad.turtles.core.detection

/**
 * Normalized bounding box relative to an upright frame. Coordinates are in the range 0..1.
 */
data class NormalizedBox(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
) {
    val width: Float get() = x2 - x1
    val height: Float get() = y2 - y1

    fun clamped(): NormalizedBox = NormalizedBox(
        x1 = x1.coerceIn(0f, 1f),
        y1 = y1.coerceIn(0f, 1f),
        x2 = x2.coerceIn(0f, 1f),
        y2 = y2.coerceIn(0f, 1f),
    )

    fun isValid(): Boolean = x2 > x1 && y2 > y1
}

data class Detection(
    val confidence: Float,
    val box: NormalizedBox,
)
