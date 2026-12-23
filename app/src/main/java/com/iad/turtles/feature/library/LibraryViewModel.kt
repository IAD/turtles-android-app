package com.iad.turtles.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iad.turtles.core.data.AssetWithFrames
import com.iad.turtles.core.data.DetectionEntity
import com.iad.turtles.core.data.FrameWithDetections
import com.iad.turtles.core.data.LibraryRepository
import com.iad.turtles.core.data.MediaAssetEntity
import com.iad.turtles.core.data.SavedFrameEntity
import com.iad.turtles.core.publishing.PublishRequest
import com.iad.turtles.core.publishing.PublishResult
import com.iad.turtles.core.publishing.PublishingController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
) : ViewModel() {
    val assets: StateFlow<List<AssetWithFrames>> = libraryRepository.observeAssets()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun deleteAsset(asset: MediaAssetEntity) {
        viewModelScope.launch { libraryRepository.deleteAsset(asset.id) }
    }
}

data class LibraryDetailUiState(
    val asset: MediaAssetEntity? = null,
    val frames: List<FrameWithDetections> = emptyList(),
    val loading: Boolean = true,
    val publishMessage: String? = null,
)

@HiltViewModel
class LibraryDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val libraryRepository: LibraryRepository,
    private val publishingController: PublishingController,
) : ViewModel() {
    val assetId: Long = when (val raw = savedStateHandle.get<Any>("assetId")) {
        is Long -> raw
        is String -> raw.toLongOrNull() ?: -1L
        else -> -1L
    }

    private val publishMessage = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    val uiState: StateFlow<LibraryDetailUiState> = combine(
        libraryRepository.observeAsset(assetId),
        libraryRepository.observeFramesWithDetections(assetId),
        publishMessage,
    ) { asset, frames, message ->
        LibraryDetailUiState(
            asset = asset,
            frames = frames,
            loading = false,
            publishMessage = message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryDetailUiState())

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            libraryRepository.deleteAsset(assetId)
            onDeleted()
        }
    }

    fun publish(frame: SavedFrameEntity, detection: DetectionEntity?) {
        viewModelScope.launch {
            val result = publishingController.publish(
                PublishRequest(
                    frameUri = frame.frameUri,
                    cropUri = detection?.cropUri,
                    detectionId = detection?.id,
                ),
            )
            publishMessage.value = when (result) {
                is PublishResult.Published -> "Published"
                is PublishResult.Unavailable -> result.reason
                is PublishResult.Failed -> result.message
            }
        }
    }
}
