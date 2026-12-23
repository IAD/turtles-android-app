package com.iad.turtles.core.media

import com.iad.turtles.core.detection.NormalizedBox

/**
 * Pure coordinate transforms between an image captured in sensor/analysis orientation and its
 * upright frame. Rotation is expressed clockwise in degrees (0, 90, 180, 270).
 */
object CoordinateTransforms {
    fun rotateNormalizedBox(box: NormalizedBox, rotationDegrees: Int): NormalizedBox {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        val clamped = box.clamped()
        return when (normalized) {
            0 -> clamped
            90 -> NormalizedBox(
                x1 = 1f - clamped.y2,
                y1 = clamped.x1,
                x2 = 1f - clamped.y1,
                y2 = clamped.x2,
            )
            180 -> NormalizedBox(
                x1 = 1f - clamped.x2,
                y1 = 1f - clamped.y2,
                x2 = 1f - clamped.x1,
                y2 = 1f - clamped.y1,
            )
            270 -> NormalizedBox(
                x1 = clamped.y1,
                y1 = 1f - clamped.x2,
                x2 = clamped.y2,
                y2 = 1f - clamped.x1,
            )
            else -> throw IllegalArgumentException("Unsupported rotation: $rotationDegrees")
        }.clamped()
    }

    /**
     * Maps a box mapped through a 90/180/270 degree rotation back to the original image.
     */
    fun unrotateNormalizedBox(box: NormalizedBox, rotationDegrees: Int): NormalizedBox =
        rotateNormalizedBox(box, (360 - ((rotationDegrees % 360) + 360) % 360) % 360)

    data class PixelRect(val left: Int, val top: Int, val width: Int, val height: Int) {
        val right: Int get() = left + width
        val bottom: Int get() = top + height
    }

    /**
     * Converts a normalized detection box into an integer crop rectangle, clamped to frame bounds.
     * Never upscales: the resulting rectangle always has at least one pixel when the box is valid.
     */
    fun cropRect(box: NormalizedBox, frameWidth: Int, frameHeight: Int): PixelRect? {
        if (frameWidth <= 0 || frameHeight <= 0) return null
        val c = box.clamped()
        val left = kotlin.math.floor(c.x1 * frameWidth).toInt().coerceIn(0, frameWidth - 1)
        val top = kotlin.math.floor(c.y1 * frameHeight).toInt().coerceIn(0, frameHeight - 1)
        val right = kotlin.math.ceil(c.x2 * frameWidth).toInt().coerceIn(left + 1, frameWidth)
        val bottom = kotlin.math.ceil(c.y2 * frameHeight).toInt().coerceIn(top + 1, frameHeight)
        return PixelRect(left = left, top = top, width = right - left, height = bottom - top)
    }
}
