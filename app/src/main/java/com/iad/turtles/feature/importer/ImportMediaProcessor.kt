package com.iad.turtles.feature.importer

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.iad.turtles.core.data.AppSettings
import com.iad.turtles.core.data.DetectionEntity
import com.iad.turtles.core.data.LibraryRepository
import com.iad.turtles.core.data.MediaAssetEntity
import com.iad.turtles.core.data.MediaSource
import com.iad.turtles.core.data.MediaType
import com.iad.turtles.core.data.PUBLISH_STATE_NOT_PUBLISHED
import com.iad.turtles.core.data.ProcessingState
import com.iad.turtles.core.data.SavedFrameEntity
import com.iad.turtles.core.data.SettingsRepository
import com.iad.turtles.core.detection.Detection
import com.iad.turtles.core.detection.InferenceGate
import com.iad.turtles.core.detection.OfflineVideoSelector
import com.iad.turtles.core.detection.TurtleDetector
import com.iad.turtles.core.detection.VideoFrameObservation
import com.iad.turtles.core.media.BitmapUtils
import com.iad.turtles.core.media.CropSaver
import com.iad.turtles.core.media.MediaProbe
import com.iad.turtles.core.media.MediaStoreWriter
import com.iad.turtles.core.media.UprightImageDecoder
import com.iad.turtles.core.media.VideoFrameExtractor
import com.iad.turtles.core.network.DownloadedMedia
import com.iad.turtles.core.network.MediaDownloader
import com.iad.turtles.core.network.MediaKind
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

fun interface ProgressReporter {
    suspend fun report(percent: Int, message: String)
}

sealed interface ImportOutcome {
    data class Success(val assetId: Long, val savedFrames: Int) : ImportOutcome
    data object NotFound : ImportOutcome
}

@Singleton
class ImportMediaProcessor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val detector: TurtleDetector,
    private val inferenceGate: InferenceGate,
    private val settingsRepository: SettingsRepository,
    private val libraryRepository: LibraryRepository,
    private val mediaStoreWriter: MediaStoreWriter,
    private val cropSaver: CropSaver,
    private val videoFrameExtractor: VideoFrameExtractor,
    private val mediaDownloader: MediaDownloader,
) {
    suspend fun importFromUri(uri: Uri, mimeType: String?, reporter: ProgressReporter): ImportOutcome {
        val kind = resolveKind(uri, mimeType)
        return when (kind) {
            MediaKind.IMAGE -> processPhoto(
                source = MediaSource.GALLERY_IMPORT,
                sourceUri = uri.toString(),
                url = null,
                galleryUri = uri,
                tempFile = null,
                reporter = reporter,
            )
            MediaKind.VIDEO -> processVideo(
                source = MediaSource.GALLERY_IMPORT,
                sourceUri = uri.toString(),
                url = null,
                mediaUri = uri,
                reporter = reporter,
            )
        }
    }

    suspend fun importFromUrl(url: String, reporter: ProgressReporter): ImportOutcome {
        val downloaded: DownloadedMedia = try {
            mediaDownloader.download(url) { downloadedBytes, totalBytes ->
                val percent = if (totalBytes != null && totalBytes > 0) {
                    ((downloadedBytes * 15) / totalBytes).toInt().coerceIn(1, 15)
                } else {
                    5
                }
                reporter.report(percent, "Downloading media...")
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            throw IllegalStateException(error.message ?: "Download failed", error)
        }
        reporter.report(15, "Validating downloaded media...")
        return try {
            validateDownloaded(downloaded)
            when (downloaded.kind) {
                MediaKind.IMAGE -> processPhoto(
                    source = MediaSource.URL_IMPORT,
                    sourceUri = null,
                    url = url,
                    galleryUri = null,
                    tempFile = downloaded.file,
                    reporter = reporter,
                )
                MediaKind.VIDEO -> processVideo(
                    source = MediaSource.URL_IMPORT,
                    sourceUri = null,
                    url = url,
                    mediaUri = Uri.fromFile(downloaded.file),
                    reporter = reporter,
                )
            }
        } finally {
            mediaDownloader.cleanup(downloaded.file)
        }
    }

    private fun validateDownloaded(downloaded: DownloadedMedia) {
        when (downloaded.kind) {
            MediaKind.IMAGE -> {
                if (!MediaProbe.isDecodableImage(downloaded.file)) {
                    throw IllegalArgumentException("Downloaded file is not a valid image")
                }
            }
            MediaKind.VIDEO -> {
                if (videoFrameExtractor.probe(Uri.fromFile(downloaded.file)) == null) {
                    throw IllegalArgumentException("Downloaded file is not a valid video")
                }
            }
        }
    }

    private suspend fun resolveKind(uri: Uri, mimeType: String?): MediaKind {
        val mime = mimeType ?: context.contentResolver.getType(uri)
        return when {
            mime?.startsWith("video/") == true -> MediaKind.VIDEO
            mime?.startsWith("image/") == true -> MediaKind.IMAGE
            else -> {
                val probe = withContext(Dispatchers.IO) { UprightImageDecoder.decodeUri(context, uri, maxSide = 256) }
                if (probe != null) {
                    probe.recycle()
                    MediaKind.IMAGE
                } else if (videoFrameExtractor.probe(uri) != null) {
                    MediaKind.VIDEO
                } else {
                    throw IllegalArgumentException("Unsupported media type")
                }
            }
        }
    }

    private suspend fun processPhoto(
        source: MediaSource,
        sourceUri: String?,
        url: String?,
        galleryUri: Uri?,
        tempFile: File?,
        reporter: ProgressReporter,
    ): ImportOutcome {
        reporter.report(25, "Analyzing photo...")
        val settings: AppSettings = settingsRepository.settings.first()
        var fullBitmap: Bitmap? = null
        var inferenceBitmap: Bitmap? = null
        var assetId: Long? = null
        var savedFrameUri: String? = null
        val createdUris = mutableListOf<String>()
        try {
            fullBitmap = withContext(Dispatchers.IO) {
                if (galleryUri != null) {
                    UprightImageDecoder.decodeUri(context, galleryUri)
                } else {
                    UprightImageDecoder.decodeFile(tempFile!!)
                }
            } ?: throw IllegalArgumentException("Unable to decode photo")
            val frameBitmap = fullBitmap!!
            inferenceBitmap = withContext(Dispatchers.Default) {
                BitmapUtils.scaleCopyToMaxSide(frameBitmap, 1280)
            }
            val detections = inferenceGate.runBackground { detector.detect(inferenceBitmap, settings) }
            if (detections.isEmpty()) {
                return ImportOutcome.NotFound
            }
            reporter.report(65, "Saving photo results...")
            val createdAt = System.currentTimeMillis()
            val prefix = mediaStoreWriter.uniqueName("turtle_import", "jpg").removeSuffix(".jpg")
            val frameUri: String
            if (source == MediaSource.GALLERY_IMPORT && galleryUri != null) {
                frameUri = galleryUri.toString()
            } else {
                val saved = withContext(Dispatchers.IO) {
                    mediaStoreWriter.saveBitmap(frameBitmap, MediaStoreWriter.PICTURES_TURTLES, "$prefix.jpg", quality = 95)
                }.toString()
                frameUri = saved
                savedFrameUri = saved
                createdUris.add(saved)
            }
            val crops = cropSaver.saveCrops(
                frameBitmap = frameBitmap,
                detections = detections,
                maxCrops = settings.maxCropsPerFrame,
                quality = settings.cropJpegQuality,
                namePrefix = prefix,
            )
            createdUris.addAll(crops.filterNotNull())
            withContext(Dispatchers.IO) {
                val id = libraryRepository.insertAsset(
                    MediaAssetEntity(
                        type = MediaType.PHOTO,
                        source = source,
                        sourceUri = sourceUri,
                        url = url,
                        storageUri = savedFrameUri,
                        width = frameBitmap.width,
                        height = frameBitmap.height,
                        durationMs = null,
                        processingState = ProcessingState.PROCESSING,
                        createdAt = createdAt,
                        error = null,
                    ),
                )
                assetId = id
                libraryRepository.addFrameWithDetections(
                    frame = SavedFrameEntity(
                        assetId = id,
                        frameUri = frameUri,
                        timestampMs = null,
                        width = frameBitmap.width,
                        height = frameBitmap.height,
                        isOriginal = true,
                        createdAt = createdAt,
                    ),
                    detections = detectionsToEntities(detections, crops),
                )
                libraryRepository.setAssetState(id, ProcessingState.DONE, null)
            }
            reporter.report(100, "Photo import finished")
            return ImportOutcome.Success(assetId!!, 1)
        } catch (error: Throwable) {
            withContext(Dispatchers.IO) {
                createdUris.forEach { mediaStoreWriter.delete(it) }
                assetId?.let { libraryRepository.deleteAssetRecord(it) }
            }
            throw error
        } finally {
            inferenceBitmap?.let { if (!it.isRecycled && it !== fullBitmap) it.recycle() }
            fullBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    private suspend fun processVideo(
        source: MediaSource,
        sourceUri: String?,
        url: String?,
        mediaUri: Uri,
        reporter: ProgressReporter,
    ): ImportOutcome {
        val settings: AppSettings = settingsRepository.settings.first()
        val metadata = withContext(Dispatchers.IO) { videoFrameExtractor.probe(mediaUri) }
            ?: throw IllegalArgumentException("Unable to read video")
        val assetId = withContext(Dispatchers.IO) {
            libraryRepository.insertAsset(
                MediaAssetEntity(
                    type = MediaType.VIDEO,
                    source = source,
                    sourceUri = sourceUri,
                    url = url,
                    storageUri = null,
                    width = metadata.width,
                    height = metadata.height,
                    durationMs = metadata.durationMs,
                    processingState = ProcessingState.PROCESSING,
                    createdAt = System.currentTimeMillis(),
                    error = null,
                ),
            )
        }
        val selector = OfflineVideoSelector(settings.offlineSegmentGapMs)
        val createdUris = mutableListOf<String>()
        var currentBestBitmap: Bitmap? = null
        var savedFrames = 0
        try {
            reporter.report(20, "Analyzing video...")
            videoFrameExtractor.extractFrames(mediaUri, settings.offlineFrameIntervalMs, maxSide = 1280) { timestampMs, frame ->
                coroutineContext.ensureActive()
                val detections = inferenceGate.runBackground { detector.detect(frame, settings) }
                coroutineContext.ensureActive()
                val observation = VideoFrameObservation(timestampMs, detections)
                when (val action = selector.onFrame(observation)) {
                    OfflineVideoSelector.Action.None -> frame.recycle()
                    is OfflineVideoSelector.Action.Candidate -> {
                        currentBestBitmap?.recycle()
                        currentBestBitmap = frame
                    }
                    is OfflineVideoSelector.Action.Save -> {
                        currentBestBitmap?.let { bitmap ->
                            saveVideoObservation(assetId, action.observation, bitmap, settings, createdUris)
                            savedFrames += 1
                        }
                        currentBestBitmap?.recycle()
                        currentBestBitmap = null
                        frame.recycle()
                    }
                    is OfflineVideoSelector.Action.SaveAndCandidate -> {
                        currentBestBitmap?.let { bitmap ->
                            saveVideoObservation(assetId, action.saved, bitmap, settings, createdUris)
                            savedFrames += 1
                        }
                        currentBestBitmap?.recycle()
                        currentBestBitmap = frame
                    }
                }
                val percent = (20 + (timestampMs * 75 / metadata.durationMs.coerceAtLeast(1L))).toInt().coerceIn(20, 95)
                reporter.report(percent, "Analyzing video...")
            }
            val leftover = selector.finish()
            if (leftover != null && currentBestBitmap != null) {
                saveVideoObservation(assetId, leftover, currentBestBitmap!!, settings, createdUris)
                savedFrames += 1
            }
            currentBestBitmap?.recycle()
            currentBestBitmap = null
            if (savedFrames == 0) {
                withContext(Dispatchers.IO) { libraryRepository.deleteAssetRecord(assetId) }
                return ImportOutcome.NotFound
            }
            withContext(Dispatchers.IO) {
                libraryRepository.setAssetState(assetId, ProcessingState.DONE, null)
            }
            reporter.report(100, "Video import finished")
            return ImportOutcome.Success(assetId, savedFrames)
        } catch (error: Throwable) {
            currentBestBitmap?.let { if (!it.isRecycled) it.recycle() }
            currentBestBitmap = null
            withContext(Dispatchers.IO) {
                createdUris.forEach { mediaStoreWriter.delete(it) }
                libraryRepository.deleteAssetRecord(assetId)
            }
            throw error
        }
    }

    private suspend fun saveVideoObservation(
        assetId: Long,
        observation: VideoFrameObservation,
        bitmap: Bitmap,
        settings: AppSettings,
        createdUris: MutableList<String>,
    ) {
        val prefix = mediaStoreWriter.uniqueName("turtle_import_frame", "jpg").removeSuffix(".jpg")
        val frameUri = withContext(Dispatchers.IO) {
            mediaStoreWriter.saveBitmap(bitmap, MediaStoreWriter.PICTURES_TURTLES, "$prefix.jpg", quality = 90)
        }.toString()
        createdUris.add(frameUri)
        val crops = cropSaver.saveCrops(
            frameBitmap = bitmap,
            detections = observation.detections,
            maxCrops = settings.maxCropsPerFrame,
            quality = settings.cropJpegQuality,
            namePrefix = prefix,
        )
        createdUris.addAll(crops.filterNotNull())
        val createdAt = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            libraryRepository.addFrameWithDetections(
                frame = SavedFrameEntity(
                    assetId = assetId,
                    frameUri = frameUri,
                    timestampMs = observation.timestampMs,
                    width = bitmap.width,
                    height = bitmap.height,
                    isOriginal = false,
                    createdAt = createdAt,
                ),
                detections = detectionsToEntities(observation.detections, crops),
            )
        }
    }

    private fun detectionsToEntities(detections: List<Detection>, cropUris: List<String?>): List<DetectionEntity> =
        detections.mapIndexed { index, detection ->
            DetectionEntity(
                savedFrameId = 0,
                confidence = detection.confidence,
                x1 = detection.box.x1,
                y1 = detection.box.y1,
                x2 = detection.box.x2,
                y2 = detection.box.y2,
                cropUri = cropUris.getOrNull(index),
                publishState = PUBLISH_STATE_NOT_PUBLISHED,
            )
        }
}
