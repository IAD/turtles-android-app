package com.iad.turtles.core.detection

/**
 * Decodes a raw YOLO11 output tensor `[1, 4 + classes, anchors]` or its transposed variant,
 * filters by confidence, applies class-aware NMS and returns normalized boxes in the original frame.
 */
object YoloPostprocessor {
    fun postprocess(
        data: FloatArray,
        shape: LongArray,
        transform: LetterboxTransform,
        confidenceThreshold: Float,
        iouThreshold: Float,
        maxDetections: Int,
    ): List<Detection> {
        if (shape.size != 3) {
            throw IllegalArgumentException("Expected 3D output [batch, channels, anchors], got ${shape.contentToString()}")
        }
        if (shape.any { it <= 0 }) {
            throw IllegalArgumentException("Dynamic output shape is not supported: ${shape.contentToString()}")
        }
        val batch = shape[0].toInt()
        val dim1 = shape[1].toInt()
        val dim2 = shape[2].toInt()
        if (batch < 1) error("Empty batch")
        val expected = batch.toLong() * dim1 * dim2
        if (data.size.toLong() != expected) {
            throw IllegalArgumentException("Shape ${shape.contentToString()} implies $expected values, got ${data.size}")
        }

        val transposed: Boolean
        val channels: Int
        val anchors: Int
        if (dim1 <= 4 + 1024 && dim2 > dim1) {
            channels = dim1
            anchors = dim2
            transposed = false
        } else if (dim2 <= 4 + 1024 && dim1 > dim2) {
            channels = dim2
            anchors = dim1
            transposed = true
        } else {
            throw IllegalArgumentException("Unrecognized YOLO output shape ${shape.contentToString()}")
        }
        if (channels <= 4) {
            throw IllegalArgumentException("Output has no class channels: ${shape.contentToString()}")
        }
        val numClasses = channels - 4
        fun value(channel: Int, anchor: Int): Float =
            if (transposed) data[anchor * channels + channel] else data[channel * anchors + anchor]

        val candidates = ArrayList<BoxCandidate>()
        for (anchor in 0 until anchors) {
            var bestScore = Float.NEGATIVE_INFINITY
            var bestClass = 0
            for (c in 0 until numClasses) {
                val score = value(4 + c, anchor)
                if (score > bestScore) {
                    bestScore = score
                    bestClass = c
                }
            }
            if (bestScore.isNaN() || bestScore <= confidenceThreshold) continue
            val cx = value(0, anchor)
            val cy = value(1, anchor)
            val w = value(2, anchor)
            val h = value(3, anchor)
            candidates.add(
                BoxCandidate(
                    confidence = bestScore,
                    classId = bestClass,
                    x1 = cx - w / 2f,
                    y1 = cy - h / 2f,
                    x2 = cx + w / 2f,
                    y2 = cy + h / 2f,
                ),
            )
        }

        val kept = BoxNms.suppress(candidates, iouThreshold, maxDetections)
        val origW = transform.originalWidth.toFloat()
        val origH = transform.originalHeight.toFloat()
        return kept.mapNotNull { c ->
            val mapped = transform.mapToOriginal(c.x1, c.y1, c.x2, c.y2)
            val box = NormalizedBox(
                x1 = mapped[0] / origW,
                y1 = mapped[1] / origH,
                x2 = mapped[2] / origW,
                y2 = mapped[3] / origH,
            ).clamped()
            if (box.isValid()) Detection(confidence = c.confidence, box = box) else null
        }
    }
}
