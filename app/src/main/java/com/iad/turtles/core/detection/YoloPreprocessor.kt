package com.iad.turtles.core.detection

/**
 * Converts an already letterboxed ARGB pixel array into a CHW float tensor in 0..1 RGB.
 * Kept free of Android classes so channel order and normalization can be unit tested on the JVM.
 */
object YoloPreprocessor {
    const val PADDING_COLOR = 114
    const val PADDING_ARGB = 0xFF727272.toInt()

    fun argbPixelsToNchw(pixels: IntArray, inputSize: Int, out: FloatArray = FloatArray(3 * inputSize * inputSize)): FloatArray {
        val plane = inputSize * inputSize
        require(pixels.size == plane) { "Expected $plane pixels, got ${pixels.size}" }
        require(out.size == 3 * plane) { "Expected ${3 * plane} floats, got ${out.size}" }
        for (i in pixels.indices) {
            val color = pixels[i]
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            out[i] = r / 255f
            out[plane + i] = g / 255f
            out[2 * plane + i] = b / 255f
        }
        return out
    }
}
