package com.iad.turtles.core.media

import android.graphics.Bitmap
import com.iad.turtles.core.detection.Detection
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class CropSaver @Inject constructor(private val mediaStoreWriter: MediaStoreWriter) {
    /**
     * Saves one tight crop per detection, capped by [maxCrops]. Crop rectangles are clamped to the
     * frame and never upscaled. Returns URI strings aligned with the input detections.
     */
    suspend fun saveCrops(
        frameBitmap: Bitmap,
        detections: List<Detection>,
        maxCrops: Int,
        quality: Int,
        namePrefix: String,
    ): List<String?> = withContext(Dispatchers.IO) {
        detections.mapIndexed { index, detection ->
            if (index >= maxCrops) {
                null
            } else {
                val rect = CoordinateTransforms.cropRect(detection.box, frameBitmap.width, frameBitmap.height)
                if (rect == null) {
                    null
                } else {
                    try {
                        val crop = Bitmap.createBitmap(frameBitmap, rect.left, rect.top, rect.width, rect.height)
                        try {
                            val name = mediaStoreWriter.uniqueName("${namePrefix}_crop_$index", "jpg")
                            mediaStoreWriter.saveBitmap(crop, MediaStoreWriter.PICTURES_CROPS, name, quality).toString()
                        } finally {
                            if (crop !== frameBitmap) crop.recycle()
                        }
                    } catch (_: Throwable) {
                        null
                    }
                }
            }
        }
    }
}
