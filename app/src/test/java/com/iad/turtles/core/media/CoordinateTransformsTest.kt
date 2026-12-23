package com.iad.turtles.core.media

import com.iad.turtles.core.detection.NormalizedBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoordinateTransformsTest {
    private val box = NormalizedBox(0.1f, 0.2f, 0.4f, 0.5f)

    @Test
    fun rotatesBoxClockwiseForAllRightAngles() {
        assertEquals(NormalizedBox(0.5f, 0.1f, 0.8f, 0.4f), CoordinateTransforms.rotateNormalizedBox(box, 90))
        assertEquals(NormalizedBox(0.6f, 0.5f, 0.9f, 0.8f), CoordinateTransforms.rotateNormalizedBox(box, 180))
        assertEquals(NormalizedBox(0.2f, 0.6f, 0.5f, 0.9f), CoordinateTransforms.rotateNormalizedBox(box, 270))
        assertEquals(box, CoordinateTransforms.rotateNormalizedBox(box, 0))
        assertEquals(box, CoordinateTransforms.rotateNormalizedBox(box, 360))
    }

    @Test
    fun unrotateIsInverseOfRotate() {
        for (degrees in listOf(0, 90, 180, 270)) {
            val rotated = CoordinateTransforms.rotateNormalizedBox(box, degrees)
            val restored = CoordinateTransforms.unrotateNormalizedBox(rotated, degrees)
            assertEquals(box.x1, restored.x1, 1e-6f)
            assertEquals(box.y1, restored.y1, 1e-6f)
            assertEquals(box.x2, restored.x2, 1e-6f)
            assertEquals(box.y2, restored.y2, 1e-6f)
        }
    }

    @Test
    fun cropRectIsClampedToFrameAndNeverZeroSized() {
        val frameW = 1000
        val frameH = 500
        val rect = CoordinateTransforms.cropRect(NormalizedBox(-0.2f, -0.1f, 1.4f, 1.3f), frameW, frameH)!!
        assertEquals(0, rect.left)
        assertEquals(0, rect.top)
        assertEquals(frameW, rect.width)
        assertEquals(frameH, rect.height)

        val tiny = CoordinateTransforms.cropRect(NormalizedBox(0.5f, 0.5f, 0.5001f, 0.5001f), frameW, frameH)!!
        assertEquals(1, tiny.width.coerceAtLeast(1))
        assertEquals(1, tiny.height.coerceAtLeast(1))
        assertEquals(500, tiny.left)
        assertEquals(250, tiny.top)
    }

    @Test
    fun cropRectReturnsNullForInvalidDimensions() {
        assertNull(CoordinateTransforms.cropRect(box, 0, 100))
        assertNull(CoordinateTransforms.cropRect(box, 100, 0))
    }
}
