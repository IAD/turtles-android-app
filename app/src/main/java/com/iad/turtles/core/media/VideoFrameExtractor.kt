package com.iad.turtles.core.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

data class VideoMetadata(
    val durationMs: Long,
    val width: Int,
    val height: Int,
)

@Singleton
class VideoFrameExtractor @Inject constructor(@ApplicationContext private val context: Context) {
    fun probe(uri: Uri): VideoMetadata? {
        val retriever = MediaMetadataRetriever()
        return try {
            setDataSource(retriever, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                val tmp = width
                width = height
                height = tmp
            }
            if (duration <= 0 || width <= 0 || height <= 0) null else VideoMetadata(duration, width, height)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun extractFrames(
        uri: Uri,
        intervalMs: Long,
        maxSide: Int = 1280,
        onFrame: suspend (timestampMs: Long, frame: Bitmap) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            setDataSource(retriever, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val step = intervalMs.coerceAtLeast(100L)
            if (durationMs <= 0L) {
                coroutineContext.ensureActive()
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                    val upright = if (rotation != 0) BitmapUtils.rotate(raw, rotation) else raw
                    val scaled = BitmapUtils.scaleToMaxSide(upright, maxSide)
                    onFrame(0L, scaled)
                }
                return@withContext
            }
            var timestamp = 0L
            while (timestamp < durationMs) {
                coroutineContext.ensureActive()
                val raw = retriever.getFrameAtTime(
                    timestamp * 1_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                )
                if (raw != null) {
                    val upright = if (rotation != 0) BitmapUtils.rotate(raw, rotation) else raw
                    val scaled = BitmapUtils.scaleToMaxSide(upright, maxSide)
                    onFrame(timestamp, scaled)
                }
                timestamp += step
            }
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun setDataSource(retriever: MediaMetadataRetriever, uri: Uri) {
        if (uri.scheme == "file" && uri.path != null) {
            retriever.setDataSource(uri.path)
        } else {
            retriever.setDataSource(context, uri)
        }
    }
}
