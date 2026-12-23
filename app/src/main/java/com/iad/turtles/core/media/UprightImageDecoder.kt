package com.iad.turtles.core.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * Decodes images into upright ARGB bitmaps. ImageDecoder applies EXIF orientation once, so all
 * downstream detections, stored boxes and crops share the same upright coordinate space.
 */
object UprightImageDecoder {
    private const val MAX_DECODE_PIXELS = 80_000_000L

    fun decodeUri(context: Context, uri: Uri, maxSide: Int? = null): Bitmap? =
        decodeWithMaxSide(maxSide) { listener ->
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri), listener)
        }

    fun decodeFile(file: File, maxSide: Int? = null): Bitmap? =
        decodeWithMaxSide(maxSide) { listener ->
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), listener)
        }

    fun decodeBytes(bytes: ByteArray, maxSide: Int? = null): Bitmap? =
        decodeWithMaxSide(maxSide) { listener ->
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), listener)
        }

    fun decodeResolver(resolver: ContentResolver, uri: Uri, maxSide: Int? = null): Bitmap? =
        decodeWithMaxSide(maxSide) { listener ->
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), listener)
        }

    private fun decodeWithMaxSide(
        maxSide: Int?,
        decodeCall: (ImageDecoder.OnHeaderDecodedListener) -> Bitmap,
    ): Bitmap? {
        return try {
            decodeCall { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val sourceWidth = info.size.width
                val sourceHeight = info.size.height
                if (sourceWidth <= 0 || sourceHeight <= 0) {
                    throw IllegalStateException("Invalid image dimensions")
                }
                if (sourceWidth.toLong() * sourceHeight.toLong() > MAX_DECODE_PIXELS) {
                    throw IllegalStateException("Image is too large to decode safely")
                }
                if (maxSide != null) {
                    val longest = max(sourceWidth, sourceHeight)
                    if (longest > maxSide) {
                        val scale = maxSide.toFloat() / longest
                        decoder.setTargetSize(
                            (sourceWidth * scale).toInt().coerceAtLeast(1),
                            (sourceHeight * scale).toInt().coerceAtLeast(1),
                        )
                    }
                }
            }
        } catch (_: Throwable) {
            null
        }
    }
}
