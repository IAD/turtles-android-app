package com.iad.turtles.feature.camera

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import com.iad.turtles.core.detection.TurtleDetector
import com.iad.turtles.core.detection.VideoSaveTrigger
import com.iad.turtles.core.media.BitmapUtils
import com.iad.turtles.core.media.CropSaver
import com.iad.turtles.core.media.MediaStoreWriter
import com.iad.turtles.core.media.UprightImageDecoder
import com.iad.turtles.core.media.VideoFrameExtractor
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CaptureMode { PHOTO, VIDEO }

sealed interface PhotoResultState {
    data object Idle : PhotoResultState
    data object Processing : PhotoResultState
    data class NoTurtle(val tempPath: String) : PhotoResultState
    data class Saved(
        val assetId: Long,
        val detections: List<Detection>,
        val frameUri: String,
    ) : PhotoResultState
    data class Error(val message: String, val tempPath: String?) : PhotoResultState
}

data class CameraUiState(
    val mode: CaptureMode = CaptureMode.PHOTO,
    val processingPhoto: Boolean = false,
    val photoResult: PhotoResultState = PhotoResultState.Idle,
    val liveDetections: List<Detection> = emptyList(),
    val liveFrameWidth: Int = 0,
    val liveFrameHeight: Int = 0,
    val isRecording: Boolean = false,
    val recordingAssetId: Long? = null,
    val liveDetectionSupported: Boolean = true,
    val savedSnapshotCount: Int = 0,
    val cameraError: String? = null,
    val message: String? = null,
)

@HiltViewModel
class CameraViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val detector: TurtleDetector,
    private val settingsRepository: SettingsRepository,
    private val mediaStoreWriter: MediaStoreWriter,
    private val cropSaver: CropSaver,
    private val libraryRepository: LibraryRepository,
    private val inferenceGate: InferenceGate,
    private val videoFrameExtractor: VideoFrameExtractor,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    @Volatile
    private var latestSettings: AppSettings = AppSettings()

    private val analysisScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val analysisInFlight = AtomicBoolean(false)
    private var videoSaveTrigger: VideoSaveTrigger? = null
    private var recordingStartElapsedMs = 0L
    private var videoAssetDeferred: CompletableDeferred<Long?>? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { latestSettings = it }
        }
    }

    fun setMode(mode: CaptureMode) {
        _uiState.update { it.copy(mode = mode) }
    }

    fun setCameraScreenActive(active: Boolean) {
        inferenceGate.setCameraActive(active)
    }

    fun onLiveDetectionSupported(supported: Boolean) {
        _uiState.update {
            it.copy(
                liveDetectionSupported = supported,
                liveDetections = if (supported) it.liveDetections else emptyList(),
            )
        }
    }

    fun onCameraError(message: String) {
        _uiState.update { it.copy(cameraError = message) }
    }

    fun clearCameraError() {
        _uiState.update { it.copy(cameraError = null) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    fun onPhotoCaptureStarted() {
        _uiState.update { it.copy(processingPhoto = true, photoResult = PhotoResultState.Processing) }
    }

    fun onPhotoCaptureFailed(message: String) {
        _uiState.update {
            it.copy(processingPhoto = false, photoResult = PhotoResultState.Error(message, null))
        }
    }

    fun onPhotoCaptured(tempFile: File) {
        processPhotoFile(tempFile, saveWithoutCrops = false)
    }

    fun retakePhoto() {
        val result = _uiState.value.photoResult
        when (result) {
            is PhotoResultState.NoTurtle -> File(result.tempPath).delete()
            is PhotoResultState.Error -> result.tempPath?.let { File(it).delete() }
            else -> Unit
        }
        _uiState.update { it.copy(photoResult = PhotoResultState.Idle, processingPhoto = false) }
    }

    fun savePhotoWithoutCrops() {
        val result = _uiState.value.photoResult as? PhotoResultState.NoTurtle ?: return
        processPhotoFile(File(result.tempPath), saveWithoutCrops = true)
    }

    fun retryPhoto() {
        val result = _uiState.value.photoResult as? PhotoResultState.Error ?: return
        val path = result.tempPath ?: return
        processPhotoFile(File(path), saveWithoutCrops = false)
    }

    private fun processPhotoFile(tempFile: File, saveWithoutCrops: Boolean) {
        // Capture start already marks the UI as busy, so this is called while processingPhoto is true.
        _uiState.update { it.copy(processingPhoto = true, photoResult = PhotoResultState.Processing) }
        viewModelScope.launch {
            var fullBitmap: Bitmap? = null
            var inferenceBitmap: Bitmap? = null
            try {
                val settings = settingsRepository.settings.first()
                val createdAt = System.currentTimeMillis()
                val originalBytes = withContext(Dispatchers.IO) {
                    if (!tempFile.exists()) error("Captured photo is no longer available")
                    tempFile.readBytes()
                }
                if (!saveWithoutCrops) {
                    val decoded = withContext(Dispatchers.IO) { UprightImageDecoder.decodeFile(tempFile) }
                        ?: error("Unable to decode captured photo")
                    fullBitmap = decoded
                    inferenceBitmap = withContext(Dispatchers.Default) {
                        BitmapUtils.scaleCopyToMaxSide(decoded, 1280)
                    }
                    val detections = detector.detect(inferenceBitmap, settings)
                    if (inferenceBitmap !== fullBitmap) {
                        inferenceBitmap.recycle()
                        inferenceBitmap = null
                    }
                    if (detections.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                processingPhoto = false,
                                photoResult = PhotoResultState.NoTurtle(tempFile.absolutePath),
                            )
                        }
                        return@launch
                    }
                    saveCameraPhoto(
                        tempFile = tempFile,
                        originalBytes = originalBytes,
                        fullBitmap = decoded,
                        detections = detections,
                        settings = settings,
                        createdAt = createdAt,
                    )
                } else {
                    val decoded = withContext(Dispatchers.IO) { UprightImageDecoder.decodeFile(tempFile) }
                        ?: error("Unable to decode captured photo")
                    fullBitmap = decoded
                    saveCameraPhoto(
                        tempFile = tempFile,
                        originalBytes = originalBytes,
                        fullBitmap = decoded,
                        detections = emptyList(),
                        settings = settings,
                        createdAt = createdAt,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(
                        processingPhoto = false,
                        photoResult = PhotoResultState.Error(
                            error.message ?: "Photo processing failed",
                            tempFile.absolutePath.takeIf { tempFile.exists() },
                        ),
                    )
                }
            } finally {
                inferenceBitmap?.let { if (!it.isRecycled && it !== fullBitmap) it.recycle() }
                fullBitmap?.let { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    private suspend fun saveCameraPhoto(
        tempFile: File,
        originalBytes: ByteArray,
        fullBitmap: Bitmap,
        detections: List<Detection>,
        settings: AppSettings,
        createdAt: Long,
    ) {
        var savedFrameUri: String? = null
        val savedCropUris = mutableListOf<String?>()
        try {
            val savePrefix = mediaStoreWriter.uniqueName("turtle_photo", "jpg").removeSuffix(".jpg")
            savedFrameUri = withContext(Dispatchers.IO) {
                mediaStoreWriter.saveJpegBytes(
                    originalBytes,
                    MediaStoreWriter.PICTURES_TURTLES,
                    mediaStoreWriter.uniqueName("turtle_photo", "jpg"),
                ).toString()
            }
            val cropUris = if (detections.isEmpty()) {
                emptyList()
            } else {
                cropSaver.saveCrops(
                    frameBitmap = fullBitmap,
                    detections = detections,
                    maxCrops = settings.maxCropsPerFrame,
                    quality = settings.cropJpegQuality,
                    namePrefix = savePrefix,
                )
            }
            savedCropUris.addAll(cropUris)
            val assetId = withContext(Dispatchers.IO) {
                val assetId = libraryRepository.insertAsset(
                    MediaAssetEntity(
                        type = MediaType.PHOTO,
                        source = MediaSource.CAMERA_PHOTO,
                        sourceUri = null,
                        url = null,
                        storageUri = savedFrameUri,
                        width = fullBitmap.width,
                        height = fullBitmap.height,
                        durationMs = null,
                        processingState = ProcessingState.DONE,
                        createdAt = createdAt,
                        error = null,
                    ),
                )
                libraryRepository.addFrameWithDetections(
                    frame = SavedFrameEntity(
                        assetId = assetId,
                        frameUri = savedFrameUri!!,
                        timestampMs = null,
                        width = fullBitmap.width,
                        height = fullBitmap.height,
                        isOriginal = true,
                        createdAt = createdAt,
                    ),
                    detections = detections.mapIndexed { index, detection ->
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
                    },
                )
                assetId
            }
            withContext(Dispatchers.IO) { tempFile.delete() }
            _uiState.update {
                it.copy(
                    processingPhoto = false,
                    photoResult = PhotoResultState.Saved(assetId, detections, savedFrameUri!!),
                )
            }
        } catch (error: Throwable) {
            withContext(Dispatchers.IO) {
                savedFrameUri?.let { mediaStoreWriter.delete(it) }
                savedCropUris.filterNotNull().forEach { mediaStoreWriter.delete(it) }
            }
            throw error
        }
    }

    fun onRecordingStarted() {
        recordingStartElapsedMs = SystemClock.elapsedRealtime()
        val settings = latestSettings
        videoSaveTrigger = VideoSaveTrigger(
            confirmations = settings.confirmations,
            cooldownMs = settings.cooldownMs,
            rearmMs = settings.rearmMs,
        )
        val deferred = CompletableDeferred<Long?>()
        videoAssetDeferred = deferred
        _uiState.update {
            it.copy(
                isRecording = true,
                recordingAssetId = null,
                savedSnapshotCount = 0,
                liveDetections = emptyList(),
                message = null,
            )
        }
        viewModelScope.launch {
            try {
                val id = withContext(Dispatchers.IO) {
                    libraryRepository.insertAsset(
                        MediaAssetEntity(
                            type = MediaType.VIDEO,
                            source = MediaSource.CAMERA_VIDEO,
                            sourceUri = null,
                            url = null,
                            storageUri = null,
                            width = 0,
                            height = 0,
                            durationMs = null,
                            processingState = ProcessingState.PROCESSING,
                            createdAt = System.currentTimeMillis(),
                            error = null,
                        ),
                    )
                }
                _uiState.update { it.copy(recordingAssetId = id) }
                deferred.complete(id)
            } catch (error: Throwable) {
                deferred.complete(null)
                _uiState.update { it.copy(message = error.message ?: "Unable to start recording") }
            }
        }
    }

    fun onRecordingStopped(outputUri: Uri?, error: String?) {
        val assetId = _uiState.value.recordingAssetId
        val deferred = videoAssetDeferred
        videoSaveTrigger = null
        videoAssetDeferred = null
        _uiState.update {
            it.copy(
                isRecording = false,
                recordingAssetId = null,
                liveDetections = emptyList(),
                message = if (error == null) "Video saved" else error,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val id = assetId ?: deferred?.await()
            if (id == null) {
                outputUri?.let { mediaStoreWriter.delete(it.toString()) }
                return@launch
            }
            if (error != null) {
                outputUri?.let { mediaStoreWriter.delete(it.toString()) }
                libraryRepository.deleteAsset(id)
            } else {
                outputUri?.let { mediaStoreWriter.finalizeVideo(it) }
                val metadata = outputUri?.let { videoFrameExtractor.probe(it) }
                libraryRepository.updateAssetMedia(
                    assetId = id,
                    storageUri = outputUri?.toString(),
                    width = metadata?.width ?: 0,
                    height = metadata?.height ?: 0,
                    durationMs = metadata?.durationMs,
                )
                libraryRepository.setAssetState(id, ProcessingState.DONE, null)
            }
        }
    }

    fun onRecordingCancelled(outputUri: Uri?) {
        val assetId = _uiState.value.recordingAssetId
        val deferred = videoAssetDeferred
        videoSaveTrigger = null
        videoAssetDeferred = null
        _uiState.update {
            it.copy(
                isRecording = false,
                recordingAssetId = null,
                liveDetections = emptyList(),
                message = "Recording cancelled",
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val id = assetId ?: deferred?.await()
            outputUri?.let { mediaStoreWriter.delete(it.toString()) }
            if (id != null) libraryRepository.deleteAsset(id)
        }
    }

    fun isAnalysisBusy(): Boolean = analysisInFlight.get()

    /**
     * Called from the camera analysis thread with a newly allocated upright bitmap. The view model
     * takes ownership of [frame] and recycles it.
     */
    fun submitAnalysisFrame(frame: Bitmap, elapsedTimestampMs: Long) {
        if (!analysisInFlight.compareAndSet(false, true)) {
            frame.recycle()
            return
        }
        analysisScope.launch {
            var keepBitmap = false
            try {
                val settings = latestSettings
                val detections = detector.detect(frame, settings)
                val hasDetection = detections.isNotEmpty()
                val frameWidth = frame.width
                val frameHeight = frame.height
                _uiState.update {
                    it.copy(
                        liveDetections = detections,
                        liveFrameWidth = frameWidth,
                        liveFrameHeight = frameHeight,
                    )
                }
                val trigger = videoSaveTrigger
                if (_uiState.value.isRecording && trigger != null) {
                    val shouldSave = trigger.onAnalysis(elapsedTimestampMs, hasDetection)
                    if (shouldSave && hasDetection) {
                        keepBitmap = true
                        saveSnapshot(frame, detections, elapsedTimestampMs, settings)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                _uiState.update { it.copy(liveDetections = emptyList()) }
            } finally {
                if (!keepBitmap && !frame.isRecycled) frame.recycle()
                analysisInFlight.set(false)
            }
        }
    }

    private suspend fun saveSnapshot(
        frame: Bitmap,
        detections: List<Detection>,
        elapsedTimestampMs: Long,
        settings: AppSettings,
    ) {
        val createdUris = mutableListOf<String>()
        try {
            val assetId = videoAssetDeferred?.await() ?: return
            val timestampMs = (elapsedTimestampMs - recordingStartElapsedMs).coerceAtLeast(0L)
            val createdAt = System.currentTimeMillis()
            val prefix = mediaStoreWriter.uniqueName("turtle_frame", "jpg").removeSuffix(".jpg")
            val frameUri = withContext(Dispatchers.IO) {
                mediaStoreWriter.saveBitmap(
                    frame,
                    MediaStoreWriter.PICTURES_TURTLES,
                    "$prefix.jpg",
                    quality = 90,
                ).toString()
            }
            createdUris.add(frameUri)
            val cropUris = cropSaver.saveCrops(
                frameBitmap = frame,
                detections = detections,
                maxCrops = settings.maxCropsPerFrame,
                quality = settings.cropJpegQuality,
                namePrefix = prefix,
            )
            createdUris.addAll(cropUris.filterNotNull())
            withContext(Dispatchers.IO) {
                libraryRepository.addFrameWithDetections(
                    frame = SavedFrameEntity(
                        assetId = assetId,
                        frameUri = frameUri,
                        timestampMs = timestampMs,
                        width = frame.width,
                        height = frame.height,
                        isOriginal = false,
                        createdAt = createdAt,
                    ),
                    detections = detections.mapIndexed { index, detection ->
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
                    },
                )
            }
            _uiState.update { it.copy(savedSnapshotCount = it.savedSnapshotCount + 1) }
        } catch (_: Throwable) {
            withContext(Dispatchers.IO) { createdUris.forEach { mediaStoreWriter.delete(it) } }
        }
    }

    override fun onCleared() {
        super.onCleared()
        inferenceGate.setCameraActive(false)
        analysisScope.cancel()
    }
}
