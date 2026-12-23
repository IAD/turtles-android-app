package com.iad.turtles.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.iad.turtles.core.data.AssetWithFrames
import com.iad.turtles.core.data.DetectionEntity
import com.iad.turtles.core.data.FrameWithDetections
import com.iad.turtles.core.data.LibraryRepository
import com.iad.turtles.core.data.MediaAssetEntity
import com.iad.turtles.core.data.MediaSource
import com.iad.turtles.core.data.MediaType
import com.iad.turtles.core.data.ProcessingState
import com.iad.turtles.core.data.SavedFrameEntity
import com.iad.turtles.core.publishing.FramePublisher
import com.iad.turtles.core.publishing.PublishResult
import com.iad.turtles.core.publishing.PublishingController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryDetailViewModelTest {
    private val asset = MediaAssetEntity(
        id = 7,
        type = MediaType.PHOTO,
        source = MediaSource.GALLERY_IMPORT,
        sourceUri = "content://gallery/photo",
        url = null,
        storageUri = null,
        width = 100,
        height = 50,
        durationMs = null,
        processingState = ProcessingState.DONE,
        createdAt = 123,
        error = null,
    )
    private val frame = SavedFrameEntity(
        id = 1,
        assetId = 7,
        frameUri = "content://gallery/photo",
        timestampMs = null,
        width = 100,
        height = 50,
        isOriginal = true,
        createdAt = 123,
    )
    private val detection = DetectionEntity(
        id = 2,
        savedFrameId = 1,
        confidence = 0.9f,
        x1 = 0.1f,
        y1 = 0.1f,
        x2 = 0.4f,
        y2 = 0.5f,
        cropUri = "content://app/crop",
    )

    @Test
    fun exposesAssetAndDeletesWithCallback() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repository = FakeRepository(asset, listOf(FrameWithDetections(frame, listOf(detection))))
            val viewModel = LibraryDetailViewModel(
                SavedStateHandle(mapOf("assetId" to 7L)),
                repository,
                PublishingController(FacebookStubCounting()),
            )
            val store = ViewModelStore().apply { put("vm", viewModel) }
            val collector = backgroundScope.launch { viewModel.uiState.collect { } }
            advanceUntilIdle()
            val state = viewModel.uiState.value
            assertFalse(state.loading)
            assertEquals(7L, state.asset?.id)
            assertEquals(1, state.frames.size)
            assertEquals(1, state.frames.first().detections.size)

            var deleted = false
            viewModel.delete { deleted = true }
            advanceUntilIdle()
            assertTrue(deleted)
            assertEquals(7L, repository.deletedId)
            collector.cancel()
            store.clear()
            advanceUntilIdle()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun publishWhileFlagOffShowsUnavailableWithoutCallingPublisher() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val publisher = FacebookStubCounting()
            val repository = FakeRepository(asset, listOf(FrameWithDetections(frame, listOf(detection))))
            val viewModel = LibraryDetailViewModel(
                SavedStateHandle(mapOf("assetId" to 7L)),
                repository,
                PublishingController(publisher),
            )
            val store = ViewModelStore().apply { put("vm", viewModel) }
            val collector = backgroundScope.launch { viewModel.uiState.collect { } }
            viewModel.publish(frame, detection)
            advanceUntilIdle()
            assertEquals(0, publisher.calls)
            assertTrue(viewModel.uiState.value.publishMessage?.contains("not available", ignoreCase = true) == true)
            collector.cancel()
            store.clear()
            advanceUntilIdle()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class FacebookStubCounting : FramePublisher {
        var calls = 0
        override suspend fun publish(request: com.iad.turtles.core.publishing.PublishRequest): PublishResult {
            calls += 1
            return PublishResult.Published("remote")
        }
    }

    private class FakeRepository(
        private val asset: MediaAssetEntity,
        private val frames: List<FrameWithDetections>,
    ) : LibraryRepository {
        var deletedId: Long? = null
        private val assetsFlow = MutableStateFlow(listOf(AssetWithFrames(asset, frames.map { it.frame })))
        override fun observeAssets(): Flow<List<AssetWithFrames>> = assetsFlow
        override fun observeAsset(assetId: Long): Flow<MediaAssetEntity?> = flowOf(asset.takeIf { it.id == assetId })
        override fun observeFramesWithDetections(assetId: Long): Flow<List<FrameWithDetections>> = flowOf(frames)
        override suspend fun getAsset(assetId: Long): MediaAssetEntity? = asset.takeIf { it.id == assetId }
        override suspend fun insertAsset(asset: MediaAssetEntity): Long = asset.id
        override suspend fun updateAsset(asset: MediaAssetEntity) = Unit
        override suspend fun setAssetState(assetId: Long, state: ProcessingState, error: String?) = Unit
        override suspend fun updateAssetMedia(assetId: Long, storageUri: String?, width: Int, height: Int, durationMs: Long?) = Unit
        override suspend fun addFrameWithDetections(frame: SavedFrameEntity, detections: List<DetectionEntity>): Long = 1
        override suspend fun deleteAsset(assetId: Long) {
            deletedId = assetId
        }
        override suspend fun deleteAssetRecord(assetId: Long) = Unit
    }
}
