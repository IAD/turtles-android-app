package com.iad.turtles.feature.library

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.iad.turtles.R
import com.iad.turtles.core.data.DetectionEntity
import com.iad.turtles.core.data.FeatureFlags
import com.iad.turtles.core.data.FrameWithDetections
import com.iad.turtles.core.data.ProcessingState
import com.iad.turtles.core.media.MediaProbe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LibraryDetailScreen(
    onBack: () -> Unit,
    viewModel: LibraryDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    if (uiState.loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val asset = uiState.asset
    if (asset == null) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            OutlinedButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.result_not_found))
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                Button(onClick = { viewModel.delete(onDeleted = onBack) }) { Text(stringResource(R.string.delete)) }
            }
        }
        item {
            Column {
                Text(sourceLabel(asset.source, asset.type), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.created_at, java.text.DateFormat.getDateTimeInstance().format(java.util.Date(asset.createdAt))))
                if (asset.width > 0 && asset.height > 0) {
                    Text(stringResource(R.string.dimensions, asset.width, asset.height))
                }
                asset.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (asset.processingState != ProcessingState.DONE) {
                    Text(stringResource(R.string.state_label, asset.processingState.name.lowercase()))
                }
            }
        }
        items(uiState.frames, key = { it.frame.id }) { frameWithDetections ->
            FrameCard(frameWithDetections = frameWithDetections, context = context)
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = {
                        val frame = uiState.frames.firstOrNull()
                        if (FeatureFlags.facebookPublishingEnabled && frame != null) {
                            viewModel.publish(frame.frame, frame.detections.firstOrNull())
                        }
                    },
                    enabled = FeatureFlags.facebookPublishingEnabled,
                ) {
                    Text(stringResource(R.string.publish_to_facebook))
                }
                if (!FeatureFlags.facebookPublishingEnabled) {
                    Text(stringResource(R.string.publishing_unavailable), style = MaterialTheme.typography.bodySmall)
                }
                uiState.publishMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun FrameCard(frameWithDetections: FrameWithDetections, context: android.content.Context) {
    val frame = frameWithDetections.frame
    val available by produceState(initialValue = true, key1 = frame.frameUri) {
        value = withContext(Dispatchers.IO) {
            runCatching { MediaProbe.isReadableUri(context, Uri.parse(frame.frameUri)) }.getOrDefault(false)
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when {
                    frame.isOriginal -> stringResource(R.string.frame)
                    frame.timestampMs != null -> stringResource(R.string.snapshot_at, frame.timestampMs)
                    else -> stringResource(R.string.snapshot)
                },
                style = MaterialTheme.typography.titleMedium,
            )
            if (!available) {
                Text(stringResource(R.string.source_unavailable), color = MaterialTheme.colorScheme.error)
            } else {
                val ratio = if (frame.width > 0 && frame.height > 0) frame.width.toFloat() / frame.height.toFloat() else 16f / 9f
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio),
                ) {
                    AsyncImage(
                        model = frame.frameUri,
                        contentDescription = stringResource(R.string.saved_frame_description),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                    if (frameWithDetections.detections.isNotEmpty()) {
                        DetectionBoxes(
                            detections = frameWithDetections.detections,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            val detections = frameWithDetections.detections
            if (detections.isEmpty()) {
                Text(stringResource(R.string.no_detections_in_frame))
            } else {
                Text(stringResource(R.string.detections_count, detections.size), style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(detections, key = { it.id }) { detection ->
                        DetectionRow(detection = detection, context = context)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetectionRow(detection: DetectionEntity, context: android.content.Context) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (detection.cropUri != null) {
            val available by produceState(initialValue = true, key1 = detection.cropUri) {
                value = withContext(Dispatchers.IO) {
                    runCatching { MediaProbe.isReadableUri(context, Uri.parse(detection.cropUri)) }.getOrDefault(false)
                }
            }
            if (available) {
                AsyncImage(
                    model = detection.cropUri,
                    contentDescription = stringResource(R.string.turtle_crop_description),
                    modifier = Modifier
                        .size(120.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Text(stringResource(R.string.crop_unavailable), style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(stringResource(R.string.turtle_label, (detection.confidence * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(R.string.box_coordinates, detection.x1, detection.y1, detection.x2, detection.y2),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun DetectionBoxes(detections: List<DetectionEntity>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        detections.forEach { detection ->
            val left = detection.x1.coerceIn(0f, 1f) * size.width
            val top = detection.y1.coerceIn(0f, 1f) * size.height
            val right = detection.x2.coerceIn(0f, 1f) * size.width
            val bottom = detection.y2.coerceIn(0f, 1f) * size.height
            drawRect(
                color = Color.Green,
                topLeft = Offset(left, top),
                size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f),
            )
        }
    }
}
