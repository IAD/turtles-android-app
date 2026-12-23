package com.iad.turtles.core.detection

import kotlin.math.floor
import kotlin.math.min

/**
 * Geometry of the aspect-preserving letterbox resize into a square model input.
 * Mirrors Ultralytics/YOLO11 preprocessing: scale to fit, center, pad with colour 114.
 */
data class LetterboxTransform(
    val originalWidth: Int,
    val originalHeight: Int,
    val inputSize: Int,
    val resizedWidth: Int,
    val resizedHeight: Int,
    val padX: Int,
    val padY: Int,
) {
    val scaleX: Float get() = resizedWidth.toFloat() / originalWidth.toFloat()
    val scaleY: Float get() = resizedHeight.toFloat() / originalHeight.toFloat()

    /**
     * Maps a box expressed in model input pixels (0..inputSize) back to original frame pixels,
     * clipped to the original frame bounds.
     */
    fun mapToOriginal(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
    ): FloatArray {
        val ox1 = ((x1 - padX) / scaleX).coerceIn(0f, originalWidth.toFloat())
        val oy1 = ((y1 - padY) / scaleY).coerceIn(0f, originalHeight.toFloat())
        val ox2 = ((x2 - padX) / scaleX).coerceIn(0f, originalWidth.toFloat())
        val oy2 = ((y2 - padY) / scaleY).coerceIn(0f, originalHeight.toFloat())
        return floatArrayOf(ox1, oy1, ox2, oy2)
    }

    companion object {
        fun create(originalWidth: Int, originalHeight: Int, inputSize: Int = 640): LetterboxTransform {
            require(originalWidth > 0 && originalHeight > 0) { "Image dimensions must be positive" }
            require(inputSize > 0) { "Input size must be positive" }
            val target = inputSize.toFloat()
            val scale = min(target / originalHeight.toFloat(), target / originalWidth.toFloat())
            val resizedWidth = (originalWidth * scale).roundToPositiveInt()
            val resizedHeight = (originalHeight * scale).roundToPositiveInt()
            val dw = (target - resizedWidth) / 2f
            val dh = (target - resizedHeight) / 2f
            // Match the reference implementation used by the model's original repository.
            val padX = floor(dw - 0.1f + 0.5f).toInt().coerceAtLeast(0)
            val padY = floor(dh - 0.1f + 0.5f).toInt().coerceAtLeast(0)
            return LetterboxTransform(
                originalWidth = originalWidth,
                originalHeight = originalHeight,
                inputSize = inputSize,
                resizedWidth = resizedWidth,
                resizedHeight = resizedHeight,
                padX = padX,
                padY = padY,
            )
        }

        private fun Float.roundToPositiveInt(): Int = floor(this + 0.5f).toInt().coerceAtLeast(1)
    }
}
