package com.iad.turtles

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iad.turtles.core.data.AppSettings
import com.iad.turtles.core.detection.NormalizedBox
import com.iad.turtles.core.detection.OnnxTurtleDetector
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GoldenDetectorTest {
    @Test
    fun detectsReferenceTurtlePhoto() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetContext = instrumentation.targetContext
        val testContext = instrumentation.context
        val bitmap = testContext.assets.open("yak-4.jpg").use { BitmapFactory.decodeStream(it) }
        assertNotNull("Reference image should decode", bitmap)
        val detector = OnnxTurtleDetector(targetContext.assets)
        try {
            val detections = detector.detect(bitmap, AppSettings())
            println("GOLDEN detections=$detections")
            assertTrue("Expected at least one turtle detection", detections.isNotEmpty())
            val best = detections.maxByOrNull { it.confidence }!!
            assertTrue("Confidence should be above 0.85, was ${best.confidence}", best.confidence > 0.85f)

            // Reference output produced by the model repository's Rust pipeline.
            val expected = NormalizedBox(
                x1 = 1219.6686f / 2048f,
                y1 = 435.91016f / 1536f,
                x2 = 1474.4814f / 2048f,
                y2 = 651.41516f / 1536f,
            )
            val iou = iou(best.box, expected)
            assertTrue("Box IoU against reference should be >= 0.95, was $iou (actual=${best.box}, expected=$expected)", iou >= 0.95f)
            assertTrue(
                "Confidence delta should be <= 0.05, was ${abs(best.confidence - 0.9177438f)}",
                abs(best.confidence - 0.9177438f) <= 0.05f,
            )
            assertTrue(best.box.isValid())

            // Warm inference timing for documentation/performance tracking.
            val start = System.nanoTime()
            val secondRun = detector.detect(bitmap, AppSettings())
            val elapsedMs = (System.nanoTime() - start) / 1_000_000
            println("MEASURE warm_inference_ms=$elapsedMs detections=${secondRun.size}")
            assertTrue(secondRun.isNotEmpty())
        } finally {
            detector.close()
        }
    }

    private fun iou(a: NormalizedBox, b: NormalizedBox): Float {
        val ix1 = maxOf(a.x1, b.x1)
        val iy1 = maxOf(a.y1, b.y1)
        val ix2 = minOf(a.x2, b.x2)
        val iy2 = minOf(a.y2, b.y2)
        val iw = maxOf(0f, ix2 - ix1)
        val ih = maxOf(0f, iy2 - iy1)
        val inter = iw * ih
        val union = a.width * a.height + b.width * b.height - inter
        return if (union <= 0f) 0f else inter / union
    }
}
