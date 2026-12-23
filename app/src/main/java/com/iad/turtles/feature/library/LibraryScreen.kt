package com.iad.turtles.feature.library

import android.net.Uri
import java.text.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.iad.turtles.R
import com.iad.turtles.core.data.AssetWithFrames
import com.iad.turtles.core.data.MediaSource
import com.iad.turtles.core.data.MediaType
import java.util.Date

@Composable
fun LibraryScreen(
    onOpenAsset: (Long) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val assets by viewModel.assets.collectAsStateWithLifecycle()
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            stringResource(R.string.library),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(16.dp),
        )
        if (assets.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.library_empty))
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(assets, key = { it.asset.id }) { item ->
                    AssetCard(item = item, onClick = { onOpenAsset(item.asset.id) })
                }
            }
        }
    }
}

@Composable
private fun AssetCard(item: AssetWithFrames, onClick: () -> Unit) {
    val asset = item.asset
    val thumbnail = item.frames.firstOrNull()?.frameUri ?: asset.storageUri ?: asset.sourceUri ?: asset.url
    val context = LocalContext.current
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(asset.createdAt))
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (thumbnail != null) {
                    AsyncImage(
                        model = thumbnail,
                        contentDescription = stringResource(R.string.result_preview),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Text(stringResource(if (asset.type == MediaType.VIDEO) R.string.video else R.string.photo))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(sourceLabel(asset.source, asset.type), style = MaterialTheme.typography.titleMedium)
                Text(date, style = MaterialTheme.typography.bodySmall)
                val frames = item.frames.size
                Text(
                    if (frames == 0) stringResource(R.string.no_saved_frames) else stringResource(R.string.frames_count, frames),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (asset.processingState != com.iad.turtles.core.data.ProcessingState.DONE) {
                    Text(asset.processingState.name.lowercase(), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun sourceLabel(source: MediaSource, type: MediaType): String {
    val res = when (source) {
        MediaSource.CAMERA_PHOTO -> R.string.source_camera_photo
        MediaSource.CAMERA_VIDEO -> R.string.source_camera_video
        MediaSource.GALLERY_IMPORT -> if (type == MediaType.VIDEO) R.string.source_gallery_video else R.string.source_gallery_photo
        MediaSource.URL_IMPORT -> if (type == MediaType.VIDEO) R.string.source_url_video else R.string.source_url_photo
    }
    return stringResource(res)
}

fun uriAvailabilityKey(uri: String): Uri = Uri.parse(uri)
