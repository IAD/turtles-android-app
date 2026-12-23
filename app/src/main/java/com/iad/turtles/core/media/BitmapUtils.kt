package com.iad.turtles.core.media

import android.graphics.Bitmap
import android.graphics.Matrix
import kotlin.math.max

object BitmapUtils {
    fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return bitmap
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    fun scaleToMaxSide(bitmap: Bitmap, maxSide: Int): Bitmap {
        val scaled = scaleCopyToMaxSide(bitmap, maxSide)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    fun scaleCopyToMaxSide(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val scale = maxSide.toFloat() / longest
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }
}
