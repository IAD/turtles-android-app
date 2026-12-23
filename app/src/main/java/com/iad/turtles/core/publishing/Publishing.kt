package com.iad.turtles.core.publishing

import com.iad.turtles.core.data.FeatureFlags
import javax.inject.Inject
import javax.inject.Singleton

data class PublishRequest(
    val frameUri: String,
    val cropUri: String? = null,
    val detectionId: Long? = null,
)

sealed interface PublishResult {
    data class Published(val remoteId: String) : PublishResult
    data class Unavailable(val reason: String) : PublishResult
    data class Failed(val message: String) : PublishResult
}

interface FramePublisher {
    suspend fun publish(request: PublishRequest): PublishResult
}

@Singleton
class FacebookPublisherStub @Inject constructor() : FramePublisher {
    override suspend fun publish(request: PublishRequest): PublishResult =
        PublishResult.Unavailable("Facebook publishing is not available yet")
}

@Singleton
class PublishingController @Inject constructor(private val publisher: FramePublisher) {
    suspend fun publish(
        request: PublishRequest,
        facebookPublishingEnabled: Boolean = FeatureFlags.facebookPublishingEnabled,
    ): PublishResult {
        if (!facebookPublishingEnabled) {
            return PublishResult.Unavailable("Facebook publishing is not available yet")
        }
        return publisher.publish(request)
    }
}
