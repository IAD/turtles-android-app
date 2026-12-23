package com.iad.turtles.core.network

enum class MediaKind { IMAGE, VIDEO }

object MediaDownloadPolicy {
    const val IMAGE_MAX_BYTES = 50L * 1024L * 1024L
    const val VIDEO_MAX_BYTES = 500L * 1024L * 1024L
    const val MAX_REDIRECTS = 5

    fun kindForContentType(contentType: String?): MediaKind? {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return when {
            mime.startsWith("image/") -> MediaKind.IMAGE
            mime.startsWith("video/") -> MediaKind.VIDEO
            else -> null
        }
    }

    fun maxBytes(kind: MediaKind): Long = when (kind) {
        MediaKind.IMAGE -> IMAGE_MAX_BYTES
        MediaKind.VIDEO -> VIDEO_MAX_BYTES
    }

    fun exceedsLimit(kind: MediaKind, bytes: Long): Boolean = bytes > maxBytes(kind) || bytes < 0

    fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = buildString {
            for (ch in base) {
                when {
                    ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '-' -> append(ch)
                    else -> append('_')
                }
            }
        }.trim('.', '_', '-')
        val limited = if (cleaned.length > 80) cleaned.take(80) else cleaned
        return limited.ifBlank { "download" }
    }
}
