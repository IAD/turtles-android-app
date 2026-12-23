package com.iad.turtles.core.detection

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterboxTransformTest {
    @Test
    fun landscapeImageIsPaddedVertically() {
        val transform = LetterboxTransform.create(1280, 640, 640)
        assertEquals(640, transform.resizedWidth)
        assertEquals(320, transform.resizedHeight)
        assertEquals(0, transform.padX)
        assertEquals(160, transform.padY)
        assertEquals(0.5f, transform.scaleX, 1e-6f)
        assertEquals(0.5f, transform.scaleY, 1e-6f)
    }

    @Test
    fun portraitImageIsPaddedHorizontally() {
        val transform = LetterboxTransform.create(640, 1280, 640)
        assertEquals(320, transform.resizedWidth)
        assertEquals(640, transform.resizedHeight)
        assertEquals(160, transform.padX)
        assertEquals(0, transform.padY)
    }

    @Test
    fun squareImageIsNotPadded() {
        val transform = LetterboxTransform.create(640, 640, 640)
        assertEquals(640, transform.resizedWidth)
        assertEquals(640, transform.resizedHeight)
        assertEquals(0, transform.padX)
        assertEquals(0, transform.padY)
    }

    @Test
    fun mapsLetterboxBoxBackToOriginalPixels() {
        val transform = LetterboxTransform.create(1280, 640, 640)
        val mapped = transform.mapToOriginal(288f, 288f, 352f, 352f)
        assertEquals(576f, mapped[0], 1e-3f)
        assertEquals(256f, mapped[1], 1e-3f)
        assertEquals(704f, mapped[2], 1e-3f)
        assertEquals(384f, mapped[3], 1e-3f)
    }

    @Test
    fun mappingClipsToOriginalBounds() {
        val transform = LetterboxTransform.create(100, 50, 640)
        val mapped = transform.mapToOriginal(-100f, -100f, 2000f, 2000f)
        assertEquals(0f, mapped[0], 0f)
        assertEquals(0f, mapped[1], 0f)
        assertEquals(100f, mapped[2], 0f)
        assertEquals(50f, mapped[3], 0f)
    }
}

class YoloPreprocessorTest {
    @Test
    fun convertsArgbToNchwRgbAndNormalizes() {
        val pixels = intArrayOf(
            0xFFFF0000.toInt(),
            0xFF00FF00.toInt(),
            0xFF0000FF.toInt(),
            0xFF727272.toInt(),
        )
        val tensor = YoloPreprocessor.argbPixelsToNchw(pixels, 2)
        assertEquals(12, tensor.size)
        // Red pixel: index 0 -> R=1, G=0, B=0.
        assertEquals(1f, tensor[0], 1e-6f)
        assertEquals(0f, tensor[4], 1e-6f)
        assertEquals(0f, tensor[8], 1e-6f)
        // Green pixel: index 1 -> R=0, G=1, B=0.
        assertEquals(0f, tensor[1], 1e-6f)
        assertEquals(1f, tensor[5], 1e-6f)
        assertEquals(0f, tensor[9], 1e-6f)
        // Blue pixel: index 2 -> B=1.
        assertEquals(1f, tensor[10], 1e-6f)
        // Padding color 114/255.
        val pad = 114f / 255f
        assertTrue(abs(tensor[3] - pad) < 1e-5f)
        assertTrue(abs(tensor[7] - pad) < 1e-5f)
        assertTrue(abs(tensor[11] - pad) < 1e-5f)
    }
}

class YoloPostprocessorTest {
    private fun squareTransform() = LetterboxTransform.create(640, 640, 640)

    private fun rawPredictions(boxes: List<FloatArray>): Pair<FloatArray, LongArray> {
        val anchors = 8400
        val data = FloatArray(5 * anchors)
        boxes.forEachIndexed { i, (cx, cy, w, h, score) ->
            data[i] = cx
            data[anchors + i] = cy
            data[2 * anchors + i] = w
            data[3 * anchors + i] = h
            data[4 * anchors + i] = score
        }
        return data to longArrayOf(1, 5, anchors.toLong())
    }

    @Test
    fun filtersByConfidenceAndAppliesNms() {
        val (data, shape) = rawPredictions(
            listOf(
                floatArrayOf(100f, 100f, 50f, 50f, 0.95f),
                floatArrayOf(102f, 102f, 50f, 50f, 0.90f),
                floatArrayOf(300f, 300f, 40f, 40f, 0.80f),
                floatArrayOf(500f, 500f, 20f, 20f, 0.10f),
            ),
        )
        val detections = YoloPostprocessor.postprocess(data, shape, squareTransform(), 0.5f, 0.7f, 300)
        assertEquals(2, detections.size)
        assertEquals(0.95f, detections[0].confidence, 1e-5f)
        assertEquals(75f / 640f, detections[0].box.x1, 1e-4f)
        assertEquals(125f / 640f, detections[0].box.x2, 1e-4f)
        assertEquals(0.80f, detections[1].confidence, 1e-5f)
    }

    @Test
    fun supportsTransposedOutputLayout() {
        val anchors = 8400
        val data = FloatArray(anchors * 5)
        fun put(anchor: Int, channel: Int, value: Float) {
            data[anchor * 5 + channel] = value
        }
        put(0, 0, 320f)
        put(0, 1, 320f)
        put(0, 2, 64f)
        put(0, 3, 64f)
        put(0, 4, 0.9f)
        val detections = YoloPostprocessor.postprocess(data, longArrayOf(1, anchors.toLong(), 5), squareTransform(), 0.5f, 0.7f, 300)
        assertEquals(1, detections.size)
        assertEquals((320f - 32f) / 640f, detections[0].box.x1, 1e-4f)
    }

    @Test
    fun mapsLetterboxCoordinatesBackToOriginalFrame() {
        val (data, shape) = rawPredictions(listOf(floatArrayOf(320f, 320f, 64f, 64f, 0.9f)))
        val transform = LetterboxTransform.create(1280, 640, 640)
        val detections = YoloPostprocessor.postprocess(data, shape, transform, 0.5f, 0.7f, 300)
        assertEquals(1, detections.size)
        assertEquals(576f / 1280f, detections[0].box.x1, 1e-4f)
        assertEquals(704f / 1280f, detections[0].box.x2, 1e-4f)
        assertEquals(256f / 640f, detections[0].box.y1, 1e-4f)
        assertEquals(384f / 640f, detections[0].box.y2, 1e-4f)
    }

    @Test
    fun keepsDetectionExactlyAtThresholdAndDropsLowerScores() {
        val (data, shape) = rawPredictions(
            listOf(
                floatArrayOf(100f, 100f, 40f, 40f, 0.80f),
                floatArrayOf(300f, 300f, 40f, 40f, 0.799f),
            ),
        )
        val detections = YoloPostprocessor.postprocess(data, shape, squareTransform(), 0.80f, 0.7f, 300)
        assertEquals(1, detections.size)
        assertEquals(0.80f, detections[0].confidence, 1e-6f)
    }

    @Test
    fun respectsMaxDetections() {
        val (data, shape) = rawPredictions(
            listOf(
                floatArrayOf(50f, 50f, 20f, 20f, 0.9f),
                floatArrayOf(150f, 150f, 20f, 20f, 0.8f),
                floatArrayOf(250f, 250f, 20f, 20f, 0.7f),
            ),
        )
        val detections = YoloPostprocessor.postprocess(data, shape, squareTransform(), 0.5f, 0.7f, 2)
        assertEquals(2, detections.size)
        assertEquals(0.9f, detections[0].confidence, 1e-5f)
        assertEquals(0.8f, detections[1].confidence, 1e-5f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedShape() {
        YoloPostprocessor.postprocess(FloatArray(10), longArrayOf(1, 10), squareTransform(), 0.5f, 0.7f, 300)
    }

    @Test
    fun nmsIsClassAware() {
        val a = BoxCandidate(0.9f, 0, 0f, 0f, 10f, 10f)
        val b = BoxCandidate(0.8f, 1, 0f, 0f, 10f, 10f)
        val c = BoxCandidate(0.7f, 0, 1f, 1f, 10f, 10f)
        val kept = BoxNms.suppress(listOf(a, b, c), 0.7f, 10)
        assertEquals(2, kept.size)
        assertTrue(kept.contains(a))
        assertTrue(kept.contains(b))
        assertFalse(kept.contains(c))
    }
}

class VideoSaveTriggerTest {
    @Test
    fun requiresConfiguredNumberOfConsecutiveDetections() {
        val trigger = VideoSaveTrigger(confirmations = 2, cooldownMs = 2000, rearmMs = 1500)
        assertFalse(trigger.onAnalysis(0, hasDetection = true))
        assertTrue(trigger.onAnalysis(250, hasDetection = true))
        assertFalse(trigger.isArmed)
    }

    @Test
    fun enforcesCooldownAndRearmQuietPeriod() {
        val trigger = VideoSaveTrigger(confirmations = 2, cooldownMs = 2000, rearmMs = 1500)
        assertFalse(trigger.onAnalysis(0, true))
        assertTrue(trigger.onAnalysis(250, true))
        // Still detecting during cooldown must not trigger or re-arm.
        assertFalse(trigger.onAnalysis(500, true))
        assertFalse(trigger.onAnalysis(3000, true))
        // Quiet period after the last detection re-arms after both cooldown and rearm.
        assertFalse(trigger.onAnalysis(3250, false))
        assertFalse(trigger.onAnalysis(4500, false))
        assertTrue(trigger.onAnalysis(4750, false) || trigger.isArmed)
        assertTrue(trigger.isArmed)
        // After re-arming, two consecutive detections save again.
        assertFalse(trigger.onAnalysis(5000, true))
        assertTrue(trigger.onAnalysis(5250, true))
    }

    @Test
    fun resetAllowsImmediateSave() {
        val trigger = VideoSaveTrigger(confirmations = 1, cooldownMs = 5000, rearmMs = 5000)
        assertTrue(trigger.onAnalysis(0, true))
        assertFalse(trigger.onAnalysis(100, true))
        trigger.reset()
        assertTrue(trigger.isArmed)
        assertTrue(trigger.onAnalysis(200, true))
    }
}

class OfflineVideoSelectorTest {
    private val detection = Detection(0.8f, NormalizedBox(0.1f, 0.1f, 0.2f, 0.2f))

    @Test
    fun keepsHighestConfidenceFramePerSegment() {
        val selector = OfflineVideoSelector(gapMs = 2000)
        val first = VideoFrameObservation(0, listOf(detection.copy(confidence = 0.6f)))
        assertTrue(selector.onFrame(first) is OfflineVideoSelector.Action.Candidate)
        val better = VideoFrameObservation(1000, listOf(detection.copy(confidence = 0.95f)))
        assertTrue(selector.onFrame(better) is OfflineVideoSelector.Action.Candidate)
        val worse = VideoFrameObservation(1500, listOf(detection.copy(confidence = 0.7f)))
        assertEquals(OfflineVideoSelector.Action.None, selector.onFrame(worse))
        val gap = VideoFrameObservation(3500, emptyList())
        val save = selector.onFrame(gap)
        assertTrue(save is OfflineVideoSelector.Action.Save)
        assertEquals(better, (save as OfflineVideoSelector.Action.Save).observation)
        assertEquals(null, selector.finish())
    }

    @Test
    fun startsNewSegmentAfterDetectionGap() {
        val selector = OfflineVideoSelector(gapMs = 2000)
        val first = VideoFrameObservation(0, listOf(detection))
        selector.onFrame(first)
        val second = VideoFrameObservation(5000, listOf(detection.copy(confidence = 0.9f)))
        val action = selector.onFrame(second)
        assertTrue(action is OfflineVideoSelector.Action.SaveAndCandidate)
        assertEquals(first, (action as OfflineVideoSelector.Action.SaveAndCandidate).saved)
        assertEquals(second, selector.finish())
    }

    @Test
    fun finishFlushesActiveSegment() {
        val selector = OfflineVideoSelector(gapMs = 2000)
        val obs = VideoFrameObservation(1000, listOf(detection))
        selector.onFrame(obs)
        assertEquals(obs, selector.finish())
        assertEquals(null, selector.finish())
    }
}
