package com.iad.turtles.core.network

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.coroutines.coroutineContext

class DownloadException(message: String) : Exception(message)

data class DownloadedMedia(
    val file: File,
    val mimeType: String,
    val kind: MediaKind,
)

interface MediaDownloader {
    suspend fun download(
        url: String,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): DownloadedMedia

    fun cleanup(file: File)
}

@Singleton
class UrlMediaDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) : MediaDownloader {
    private data class FileResult(
        val file: File,
        val mimeType: String,
        val kind: MediaKind,
    )

    override suspend fun download(
        url: String,
        onProgress: suspend (Long, Long?) -> Unit,
    ): DownloadedMedia = withContext(Dispatchers.IO) {
        var currentUrl = when (val validation = UrlValidator.validate(url)) {
            is UrlValidationResult.Valid -> validation.url
            is UrlValidationResult.Invalid -> throw DownloadException(validation.reason)
        }
        repeat(MediaDownloadPolicy.MAX_REDIRECTS + 1) {
            coroutineContext.ensureActive()
            val call = client.newCall(Request.Builder().url(currentUrl).header("Accept", "image/*,video/*").build())
            val cancellationHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause != null) call.cancel()
            }
            var redirectUrl: String? = null
            val downloaded: FileResult? = try {
                call.execute().use { response ->
                    if (response.isRedirect) {
                        val location = response.header("Location") ?: throw DownloadException("Redirect without Location")
                        redirectUrl = when (val validation = UrlValidator.resolveRedirect(currentUrl, location)) {
                            is UrlValidationResult.Valid -> validation.url
                            is UrlValidationResult.Invalid -> throw DownloadException(validation.reason)
                        }
                        null
                    } else {
                        if (!response.isSuccessful) {
                            throw DownloadException("Server returned HTTP ${response.code}")
                        }
                        val contentType = response.header("Content-Type")
                        val kind = MediaDownloadPolicy.kindForContentType(contentType)
                            ?: throw DownloadException("Unsupported or missing Content-Type")
                        val mimeType = contentType!!.substringBefore(';').trim().lowercase()
                        val limit = MediaDownloadPolicy.maxBytes(kind)
                        val total = response.body.contentLength().takeIf { it >= 0 }
                        if (total != null && total > limit) {
                            throw DownloadException("File is larger than the ${kind.name.lowercase()} limit")
                        }
                        val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
                        val target = File(dir, "download_${UUID.randomUUID()}.tmp")
                        var downloadedBytes = 0L
                        try {
                            response.body.byteStream().use { input ->
                                target.outputStream().use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        coroutineContext.ensureActive()
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        downloadedBytes += read
                                        if (downloadedBytes > limit) {
                                            throw DownloadException("File is larger than the ${kind.name.lowercase()} limit")
                                        }
                                        output.write(buffer, 0, read)
                                        onProgress(downloadedBytes, total)
                                    }
                                }
                            }
                            if (downloadedBytes <= 0L) throw DownloadException("Empty response body")
                            FileResult(target, mimeType, kind)
                        } catch (error: Throwable) {
                            target.delete()
                            throw error
                        }
                    }
                }
            } finally {
                cancellationHandle?.dispose()
            }
            if (downloaded != null) {
                return@withContext DownloadedMedia(downloaded.file, downloaded.mimeType, downloaded.kind)
            }
            currentUrl = redirectUrl ?: throw DownloadException("Invalid redirect")
        }
        throw DownloadException("Too many redirects")
    }

    override fun cleanup(file: File) {
        runCatching { file.delete() }
    }
}
