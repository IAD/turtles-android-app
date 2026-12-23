package com.iad.turtles.core.detection

import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay

/**
 * Coordinates CPU priority between live camera detection and background imports.
 * Background inference waits while the camera screen is active; the detector itself serializes calls.
 */
@Singleton
class InferenceGate @Inject constructor() {
    private val cameraActive = AtomicBoolean(false)

    fun setCameraActive(active: Boolean) {
        cameraActive.set(active)
    }

    fun isCameraActive(): Boolean = cameraActive.get()

    suspend fun <T> runBackground(block: suspend () -> T): T {
        while (cameraActive.get()) {
            delay(100)
        }
        return block()
    }
}
