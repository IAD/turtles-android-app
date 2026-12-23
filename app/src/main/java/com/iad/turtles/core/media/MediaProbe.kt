package com.iad.turtles.core.media

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

object MediaProbe {
    fun isDecodableImage(file: File): Boolean {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        return options.outWidth > 0 && options.outHeight > 0 && options.outMimeType?.startsWith("image/") == true
    }

    fun isReadableUri(context: Context, uri: Uri): Boolean = try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (_: Throwable) {
        false
    }
}
