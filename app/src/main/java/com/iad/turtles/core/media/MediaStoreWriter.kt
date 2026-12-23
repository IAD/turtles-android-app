package com.iad.turtles.core.media

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaStoreWriter @Inject constructor(@ApplicationContext private val context: Context) {
    private val resolver: ContentResolver get() = context.contentResolver

    fun uniqueName(prefix: String, extension: String): String =
        "${prefix}_${TIMESTAMP_FORMAT.format(Instant.now())}_${UUID.randomUUID().toString().take(6)}.$extension"

    fun saveBitmap(
        bitmap: Bitmap,
        relativePath: String,
        displayName: String,
        quality: Int = 90,
        mimeType: String = "image/jpeg",
    ): Uri {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = imageValues(relativePath, displayName, mimeType)
        val uri = resolver.insert(collection, values) ?: throw IOException("Unable to create MediaStore item")
        try {
            resolver.openOutputStream(uri)?.use { output ->
                val format = if (mimeType == "image/png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                if (!bitmap.compress(format, quality, output)) {
                    throw IOException("Failed to encode image")
                }
            } ?: throw IOException("Unable to open MediaStore output stream")
            clearPending(uri)
            return uri
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }

    fun saveJpegBytes(bytes: ByteArray, relativePath: String, displayName: String): Uri {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = imageValues(relativePath, displayName, "image/jpeg")
        val uri = resolver.insert(collection, values) ?: throw IOException("Unable to create MediaStore item")
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IOException("Unable to open MediaStore output stream")
            clearPending(uri)
            return uri
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }

    fun videoContentValues(displayName: String): ContentValues = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, withTrailingSlash(MOVIES_TURTLES))
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }

    fun finalizeVideo(uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
        resolver.update(uri, values, null, null)
    }

    fun delete(uri: String) {
        runCatching { resolver.delete(Uri.parse(uri), null, null) }
    }

    private fun imageValues(relativePath: String, displayName: String, mimeType: String) = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Images.Media.MIME_TYPE, mimeType)
        put(MediaStore.Images.Media.RELATIVE_PATH, withTrailingSlash(relativePath))
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }

    private fun clearPending(uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, values, null, null)
    }

    private fun withTrailingSlash(path: String): String = if (path.endsWith("/")) path else "$path/"

    companion object {
        val PICTURES_TURTLES = Environment.DIRECTORY_PICTURES + "/Turtles"
        val PICTURES_CROPS = Environment.DIRECTORY_PICTURES + "/Turtles/Crops"
        val MOVIES_TURTLES = Environment.DIRECTORY_MOVIES + "/Turtles"
        private val TIMESTAMP_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS").withZone(ZoneId.systemDefault())
    }
}
