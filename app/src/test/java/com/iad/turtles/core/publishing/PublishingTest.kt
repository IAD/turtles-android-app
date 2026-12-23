package com.iad.turtles.core.publishing

import com.iad.turtles.core.data.FeatureFlags
import com.iad.turtles.core.data.MediaAssetEntity
import com.iad.turtles.core.data.MediaSource
import com.iad.turtles.core.data.MediaType
import com.iad.turtles.core.data.ProcessingState
import com.iad.turtles.core.data.RoomLibraryRepository
import com.iad.turtles.core.data.SavedFrameEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublishingTest {
    @Test
    fun stubReturnsUnavailable() = runTest {
        val result = FacebookPublisherStub().publish(PublishRequest("content://frame"))
        assertTrue(result is PublishResult.Unavailable)
        assertTrue((result as PublishResult.Unavailable).reason.contains("not available", ignoreCase = true))
    }

    @Test
    fun controllerDoesNotCallPublisherWhenFlagIsOff() = runTest {
        var calls = 0
        val publisher = object : FramePublisher {
            override suspend fun publish(request: PublishRequest): PublishResult {
                calls += 1
                return PublishResult.Published("remote")
            }
        }
        val controller = PublishingController(publisher)
        assertFalse(FeatureFlags.facebookPublishingEnabled)
        val result = controller.publish(PublishRequest("content://frame"))
        assertTrue(result is PublishResult.Unavailable)
        assertEquals(0, calls)
    }

    @Test
    fun controllerDelegatesWhenFlagIsOn() = runTest {
        var calls = 0
        val publisher = object : FramePublisher {
            override suspend fun publish(request: PublishRequest): PublishResult {
                calls += 1
                return PublishResult.Published("remote")
            }
        }
        val controller = PublishingController(publisher)
        val result = controller.publish(PublishRequest("content://frame"), facebookPublishingEnabled = true)
        assertEquals(PublishResult.Published("remote"), result)
        assertEquals(1, calls)
    }

    @Test
    fun galleryOriginalIsNotOwnedButOtherFilesAre() {
        val galleryPhoto = MediaAssetEntity(
            id = 1,
            type = MediaType.PHOTO,
            source = MediaSource.GALLERY_IMPORT,
            sourceUri = "content://gallery/1",
            url = null,
            storageUri = null,
            width = 100,
            height = 100,
            durationMs = null,
            processingState = ProcessingState.DONE,
            createdAt = 0,
            error = null,
        )
        val originalFrame = SavedFrameEntity(
            id = 1,
            assetId = 1,
            frameUri = "content://gallery/1",
            timestampMs = null,
            width = 100,
            height = 100,
            isOriginal = true,
            createdAt = 0,
        )
        val videoFrame = originalFrame.copy(isOriginal = false, frameUri = "content://app/frame")
        assertFalse(RoomLibraryRepository.frameOwnedByApp(galleryPhoto, originalFrame))
        assertTrue(RoomLibraryRepository.frameOwnedByApp(galleryPhoto, videoFrame))
        val urlPhoto = galleryPhoto.copy(source = MediaSource.URL_IMPORT)
        assertTrue(RoomLibraryRepository.frameOwnedByApp(urlPhoto, originalFrame))
        val galleryVideo = galleryPhoto.copy(type = MediaType.VIDEO)
        assertTrue(RoomLibraryRepository.frameOwnedByApp(galleryVideo, videoFrame))
    }
}
