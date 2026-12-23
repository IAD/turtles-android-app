package com.iad.turtles.core.detection

import kotlinx.coroutines.flow.Flow

data class VideoFrameObservation(
    val timestampMs: Long,
    val detections: List<Detection>,
) {
    val bestConfidence: Float get() = detections.maxOfOrNull { it.confidence } ?: -1f
}

/**
 * Pure selector for offline video processing. Groups consecutive detected frames into appearance
 * segments and keeps the frame with the highest confidence per segment. A segment ends when no
 * detection has been seen for [gapMs].
 */
class OfflineVideoSelector(private val gapMs: Long = 2_000L) {
    sealed interface Action {
        data object None : Action
        data class Candidate(val observation: VideoFrameObservation) : Action
        data class Save(val observation: VideoFrameObservation) : Action
        data class SaveAndCandidate(val saved: VideoFrameObservation, val candidate: VideoFrameObservation) : Action
    }

    private var active: VideoFrameObservation? = null
    private var activeConfidence = -1f
    private var lastDetectionAtMs = Long.MIN_VALUE

    val activeObservation: VideoFrameObservation? get() = active

    fun onFrame(observation: VideoFrameObservation): Action {
        if (observation.detections.isNotEmpty()) {
            val previous = active
            val gapBefore = previous != null && lastDetectionAtMs != Long.MIN_VALUE &&
                observation.timestampMs - lastDetectionAtMs >= gapMs
            val confidence = observation.bestConfidence
            lastDetectionAtMs = observation.timestampMs
            if (previous == null) {
                active = observation
                activeConfidence = confidence
                return Action.Candidate(observation)
            }
            if (gapBefore) {
                active = observation
                activeConfidence = confidence
                return Action.SaveAndCandidate(previous, observation)
            }
            if (confidence > activeConfidence) {
                active = observation
                activeConfidence = confidence
                return Action.Candidate(observation)
            }
            return Action.None
        }

        val current = active
        if (current != null && lastDetectionAtMs != Long.MIN_VALUE && observation.timestampMs - lastDetectionAtMs >= gapMs) {
            active = null
            activeConfidence = -1f
            return Action.Save(current)
        }
        return Action.None
    }

    /**
     * Flushes the last active segment at the end of the video.
     */
    fun finish(): VideoFrameObservation? {
        val current = active
        active = null
        activeConfidence = -1f
        return current
    }
}
