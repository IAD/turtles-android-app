package com.iad.turtles.feature.camera

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Paint
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iad.turtles.R
import com.iad.turtles.core.detection.Detection
import com.iad.turtles.core.media.MediaStoreWriter
import kotlin.math.min

@Composable
fun CameraScreen(viewModel: CameraViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var hasAudioPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var askedPermissions by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasCameraPermission = result[Manifest.permission.CAMERA]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        hasAudioPermission = result[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasAudioPermission = granted
    }

    LaunchedEffect(hasCameraPermission) {
        if (!hasCameraPermission && !askedPermissions) {
            askedPermissions = true
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val controller = remember(lifecycleOwner) {
        CameraController(
            context = context,
            lifecycleOwner = lifecycleOwner,
            viewModel = viewModel,
            mediaStoreWriter = MediaStoreWriter(context.applicationContext),
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setCameraScreenActive(true)
                Lifecycle.Event.ON_STOP -> {
                    viewModel.setCameraScreenActive(false)
                    controller.stopRecordingIfActive()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            viewModel.setCameraScreenActive(true)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setCameraScreenActive(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }

    DisposableEffect(hasCameraPermission, uiState.mode) {
        if (hasCameraPermission) {
            controller.bind(previewView, uiState.mode)
        }
        onDispose { controller.cleanupBinding() }
    }

    LaunchedEffect(settings.analysisIntervalMs) {
        controller.setAnalysisIntervalMs(settings.analysisIntervalMs)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = uiState.mode == CaptureMode.PHOTO,
                onClick = { if (!uiState.isRecording) viewModel.setMode(CaptureMode.PHOTO) },
                label = { Text(stringResource(R.string.photo)) },
                enabled = !uiState.isRecording,
            )
            FilterChip(
                selected = uiState.mode == CaptureMode.VIDEO,
                onClick = {
                    if (!uiState.isRecording) {
                        viewModel.setMode(CaptureMode.VIDEO)
                        if (!hasAudioPermission && hasCameraPermission) {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                },
                label = { Text(stringResource(R.string.video)) },
                enabled = !uiState.isRecording,
            )
        }

        if (!hasCameraPermission) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.camera_permission_needed))
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }) {
                    Text(stringResource(R.string.grant_camera_permission))
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
            ) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                if (uiState.mode == CaptureMode.VIDEO && uiState.liveDetectionSupported && uiState.liveDetections.isNotEmpty()) {
                    DetectionOverlay(
                        detections = uiState.liveDetections,
                        frameWidth = uiState.liveFrameWidth,
                        frameHeight = uiState.liveFrameHeight,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                uiState.cameraError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                uiState.message?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
                if (uiState.mode == CaptureMode.PHOTO) {
                    PhotoControls(uiState, viewModel, controller)
                } else {
                    VideoControls(
                        uiState = uiState,
                        viewModel = viewModel,
                        controller = controller,
                        hasAudioPermission = hasAudioPermission,
                        requestAudioPermission = {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoControls(
    uiState: CameraUiState,
    viewModel: CameraViewModel,
    controller: CameraController,
) {
    when (val result = uiState.photoResult) {
        PhotoResultState.Idle -> {
            Button(
                onClick = { controller.capturePhoto() },
                enabled = !uiState.processingPhoto,
            ) {
                Text(stringResource(R.string.capture))
            }
        }
        PhotoResultState.Processing -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator()
                Text(stringResource(R.string.processing_photo))
            }
        }
        is PhotoResultState.NoTurtle -> {
            Text(stringResource(R.string.no_turtle_found), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.retakePhoto() }) { Text(stringResource(R.string.retake)) }
                Button(onClick = { viewModel.savePhotoWithoutCrops() }) { Text(stringResource(R.string.save_without_crops)) }
            }
        }
        is PhotoResultState.Saved -> {
            val text = if (result.detections.isEmpty()) stringResource(R.string.photo_saved) else stringResource(R.string.photo_saved_with_count, result.detections.size)
            Text(text, style = MaterialTheme.typography.titleMedium)
            Button(onClick = { viewModel.retakePhoto() }) { Text(stringResource(R.string.take_another)) }
        }
        is PhotoResultState.Error -> {
            Text(result.message, color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.retakePhoto() }) { Text(stringResource(R.string.retake)) }
                if (result.tempPath != null) {
                    Button(onClick = { viewModel.retryPhoto() }) { Text(stringResource(R.string.retry)) }
                }
            }
        }
    }
}

@Composable
private fun VideoControls(
    uiState: CameraUiState,
    viewModel: CameraViewModel,
    controller: CameraController,
    hasAudioPermission: Boolean,
    requestAudioPermission: () -> Unit,
) {
    if (!uiState.liveDetectionSupported) {
        Text(
            stringResource(R.string.camera_combination_unsupported),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (!hasAudioPermission) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.audio_permission_missing), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = requestAudioPermission) { Text(stringResource(R.string.allow_audio)) }
        }
    }
    if (uiState.isRecording) {
        Text(stringResource(R.string.recording_status, uiState.savedSnapshotCount))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { controller.stopRecording() }) { Text(stringResource(R.string.stop_recording)) }
            OutlinedButton(onClick = { controller.cancelRecording() }) { Text(stringResource(R.string.cancel_recording)) }
        }
    } else {
        Button(onClick = {
            if (!hasAudioPermission) requestAudioPermission()
            controller.startRecording(audioEnabled = hasAudioPermission)
        }) {
            Text(stringResource(R.string.start_recording))
        }
    }
}

@Composable
private fun DetectionOverlay(
    detections: List<Detection>,
    frameWidth: Int,
    frameHeight: Int,
    modifier: Modifier = Modifier,
) {
    val baseLabel = stringResource(R.string.turtle_label)
    val paint = remember {
        Paint().apply {
            color = android.graphics.Color.GREEN
            style = Paint.Style.STROKE
            strokeWidth = 4f
            textSize = 32f
        }
    }
    Canvas(modifier = modifier) {
        if (frameWidth <= 0 || frameHeight <= 0) return@Canvas
        val frameAspect = frameWidth.toFloat() / frameHeight.toFloat()
        val canvasAspect = size.width / size.height
        val fitWidth: Float
        val fitHeight: Float
        if (frameAspect > canvasAspect) {
            fitWidth = size.width
            fitHeight = size.width / frameAspect
        } else {
            fitHeight = size.height
            fitWidth = size.height * frameAspect
        }
        val offsetX = (size.width - fitWidth) / 2f
        val offsetY = (size.height - fitHeight) / 2f
        detections.forEach { detection ->
            val box = detection.box.clamped()
            val left = offsetX + box.x1 * fitWidth
            val top = offsetY + box.y1 * fitHeight
            val right = offsetX + box.x2 * fitWidth
            val bottom = offsetY + box.y2 * fitHeight
            drawRect(
                color = Color.Green,
                topLeft = Offset(left, top),
                size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f),
            )
            drawIntoCanvas { canvas ->
                val label = String.format(baseLabel, (detection.confidence * 100).toInt())
                val textY = (top - 8f).coerceAtLeast(paint.textSize)
                canvas.nativeCanvas.drawText(label, left, textY, paint)
            }
        }
    }
}
