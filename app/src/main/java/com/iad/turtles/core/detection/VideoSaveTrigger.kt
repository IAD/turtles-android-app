package com.iad.turtles.core.detection

/**
 * Pure state machine deciding when a live video analysis frame should be saved.
 *
 * A save fires after [confirmations] consecutive analyses with a detection. After a save the
 * trigger enters a cooldown of [cooldownMs], and re-arms only after detections have been absent
 * for [rearmMs] (and both conditions are satisfied).
 */
class VideoSaveTrigger(
    private val confirmations: Int = 2,
    private val cooldownMs: Long = 2_000L,
    private val rearmMs: Long = 1_500L,
) {
    private var armed = true
    private var consecutiveDetections = 0
    private var cooldownUntilMs = 0L
    private var lastDetectionAtMs = Long.MIN_VALUE
    private var noDetectionSinceMs: Long? = null

    val isArmed: Boolean get() = armed

    fun reset() {
        armed = true
        consecutiveDetections = 0
        cooldownUntilMs = 0L
        lastDetectionAtMs = Long.MIN_VALUE
        noDetectionSinceMs = null
    }

    fun onAnalysis(timestampMs: Long, hasDetection: Boolean): Boolean {
        if (armed) {
            if (hasDetection) {
                consecutiveDetections += 1
                lastDetectionAtMs = timestampMs
                noDetectionSinceMs = null
                if (consecutiveDetections >= confirmations.coerceAtLeast(1)) {
                    consecutiveDetections = 0
                    armed = false
                    cooldownUntilMs = timestampMs + cooldownMs.coerceAtLeast(0L)
                    noDetectionSinceMs = null
                    return true
                }
            } else {
                consecutiveDetections = 0
                if (noDetectionSinceMs == null) noDetectionSinceMs = timestampMs
            }
            return false
        }

        if (hasDetection) {
            consecutiveDetections = 0
            lastDetectionAtMs = timestampMs
            noDetectionSinceMs = null
            return false
        }

        if (noDetectionSinceMs == null) noDetectionSinceMs = timestampMs
        val quietSince = noDetectionSinceMs ?: timestampMs
        val cooledDown = timestampMs >= cooldownUntilMs
        val quietLongEnough = timestampMs - quietSince >= rearmMs.coerceAtLeast(0L)
        val quietAfterDetection = lastDetectionAtMs == Long.MIN_VALUE || quietSince >= lastDetectionAtMs
        if (cooledDown && quietLongEnough && quietAfterDetection) {
            armed = true
            consecutiveDetections = 0
            noDetectionSinceMs = null
        }
        return false
    }
}
