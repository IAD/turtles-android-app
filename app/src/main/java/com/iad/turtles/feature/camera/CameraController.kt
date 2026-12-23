package com.iad.turtles.feature.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Surface
import android.view.WindowManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.iad.turtles.core.media.BitmapUtils
import com.iad.turtles.core.media.MediaStoreWriter
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the CameraX use-case binding for the camera screen. Compose calls [bind] when mode changes
 * and forwards capture/record button presses to this controller.
 */
class CameraController(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val viewModel: CameraViewModel,
    private val mediaStoreWriter: MediaStoreWriter,
) {
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var analysisExecutor: ExecutorService? = null
    private var recording: Recording? = null
    private var cancelRequested = false
    private var bindGeneration = 0
    private val recordingActive = AtomicBoolean(false)

    @Volatile
    private var analysisIntervalMs: Long = 250L
    @Volatile
    private var lastAnalysisAtMs: Long = 0L

    fun setAnalysisIntervalMs(intervalMs: Long) {
        analysisIntervalMs = intervalMs.coerceAtLeast(50L)
    }

    fun bind(previewView: PreviewView, mode: CaptureMode) {
        bindGeneration += 1
        val generation = bindGeneration
        viewModel.clearCameraError()
        cleanupBinding()
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                if (generation != bindGeneration) return@addListener
                try {
                    val provider = future.get()
                    cameraProvider = provider
                    val preview = Preview.Builder().build()
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    val rotation = previewView.display?.rotation ?: displayRotation()
                    val selector = CameraSelector.DEFAULT_BACK_CAMERA
                    when (mode) {
                        CaptureMode.PHOTO -> {
                            val capture = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                .setTargetRotation(rotation)
                                .build()
                            imageCapture = capture
                            provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                            viewModel.onLiveDetectionSupported(true)
                        }
                        CaptureMode.VIDEO -> {
                            val recorder = Recorder.Builder()
                                .setQualitySelector(
                                    QualitySelector.fromOrderedList(
                                        listOf(Quality.HD, Quality.SD, Quality.FHD),
                                        FallbackStrategy.lowerQualityOrHigherThan(Quality.HD),
                                    ),
                                )
                                .build()
                            val capture = VideoCapture.withOutput(recorder)
                            val analysis = buildAnalysis(rotation)
                            val executor = Executors.newSingleThreadExecutor { runnable ->
                                Thread(runnable, "camera-analysis").apply { isDaemon = true }
                            }
                            analysisExecutor = executor
                            analysis.setAnalyzer(executor) { proxy -> analyze(proxy) }
                            videoCapture = capture
                            imageAnalysis = analysis
                            try {
                                provider.bindToLifecycle(lifecycleOwner, selector, preview, capture, analysis)
                                viewModel.onLiveDetectionSupported(true)
                            } catch (_: Throwable) {
                                provider.unbindAll()
                                analysis.clearAnalyzer()
                                executor.shutdown()
                                analysisExecutor = null
                                imageAnalysis = null
                                provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                                viewModel.onLiveDetectionSupported(false)
                            }
                        }
                    }
                } catch (error: Throwable) {
                    viewModel.onCameraError(error.message ?: "Unable to start camera")
                }
            },
            mainExecutor,
        )
    }

    private fun buildAnalysis(rotation: Int): ImageAnalysis =
        ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setTargetRotation(rotation)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            android.util.Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                        ),
                    )
                    .build(),
            )
            .build()

    private fun analyze(proxy: ImageProxy) {
        var bitmap: Bitmap? = null
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastAnalysisAtMs < analysisIntervalMs) return
            if (viewModel.isAnalysisBusy()) return
            lastAnalysisAtMs = now
            val rotationDegrees = proxy.imageInfo.rotationDegrees
            val raw = proxy.toBitmap()
            bitmap = if (rotationDegrees != 0) BitmapUtils.rotate(raw, rotationDegrees) else raw
            // ImageProxy must be released before inference starts.
            proxy.close()
            val submitted = bitmap
            bitmap = null
            viewModel.submitAnalysisFrame(submitted, now)
        } catch (_: Throwable) {
            bitmap?.let { if (!it.isRecycled) it.recycle() }
        } finally {
            runCatching { proxy.close() }
        }
    }

    fun capturePhoto() {
        val capture = imageCapture ?: return
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val tempFile = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        viewModel.onPhotoCaptureStarted()
        capture.takePicture(
            options,
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    viewModel.onPhotoCaptured(tempFile)
                }

                override fun onError(exception: ImageCaptureException) {
                    tempFile.delete()
                    viewModel.onPhotoCaptureFailed(exception.message ?: "Unable to capture photo")
                }
            },
        )
    }

    fun startRecording(audioEnabled: Boolean) {
        val capture = videoCapture ?: return
        if (recording != null) return
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = mediaStoreWriter.videoContentValues(mediaStoreWriter.uniqueName("turtle_video", "mp4"))
        val outputOptions = MediaStoreOutputOptions.Builder(context.contentResolver, collection)
            .setContentValues(values)
            .build()
        var pending = capture.output.prepareRecording(context, outputOptions)
        val canRecordAudio = audioEnabled &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (canRecordAudio) {
            pending = try {
                pending.withAudioEnabled()
            } catch (_: SecurityException) {
                pending
            }
        }
        cancelRequested = false
        recordingActive.set(true)
        recording = pending.start(mainExecutor) { event ->
            when (event) {
                is VideoRecordEvent.Start -> viewModel.onRecordingStarted()
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    recordingActive.set(false)
                    val uri: Uri? = if (event.hasError() && event.error == VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA) {
                        null
                    } else {
                        event.outputResults.outputUri
                    }
                    if (cancelRequested) {
                        cancelRequested = false
                        viewModel.onRecordingCancelled(uri)
                    } else {
                        val error = if (event.hasError()) {
                            "Recording failed (error ${event.error})"
                        } else {
                            null
                        }
                        viewModel.onRecordingStopped(uri, error)
                    }
                }
                else -> Unit
            }
        }
    }

    fun stopRecordingIfActive() {
        if (!recordingActive.get()) return
        cancelRequested = false
        recording?.stop()
    }

    fun stopRecording() {
        stopRecordingIfActive()
    }

    fun cancelRecording() {
        if (!recordingActive.get()) return
        cancelRequested = true
        recording?.stop()
    }

    fun cleanupBinding() {
        try {
            cameraProvider?.unbindAll()
        } catch (_: Throwable) {
        }
        runCatching { imageAnalysis?.clearAnalyzer() }
        analysisExecutor?.shutdown()
        analysisExecutor = null
        imageAnalysis = null
        imageCapture = null
        videoCapture = null
    }

    fun release() {
        bindGeneration += 1
        if (recordingActive.get()) {
            // Give CameraX time to deliver Finalize and finalize the MediaStore item before unbinding.
            stopRecordingIfActive()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                {
                    cleanupBinding()
                    cameraProvider = null
                },
                750L,
            )
        } else {
            cleanupBinding()
            cameraProvider = null
        }
    }

    private fun displayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            @Suppress("DEPRECATION")
            windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        }
    }
}
