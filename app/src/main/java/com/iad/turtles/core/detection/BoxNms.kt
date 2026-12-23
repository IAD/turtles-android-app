package com.iad.turtles.core.detection

/**
 * Candidate box in any consistent coordinate space.
 */
data class BoxCandidate(
    val confidence: Float,
    val classId: Int,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
)

object BoxNms {
    fun intersectionOverUnion(a: BoxCandidate, b: BoxCandidate): Float {
        val ix1 = maxOf(a.x1, b.x1)
        val iy1 = maxOf(a.y1, b.y1)
        val ix2 = minOf(a.x2, b.x2)
        val iy2 = minOf(a.y2, b.y2)
        val iw = maxOf(0f, ix2 - ix1)
        val ih = maxOf(0f, iy2 - iy1)
        val intersection = iw * ih
        val areaA = maxOf(0f, a.x2 - a.x1) * maxOf(0f, a.y2 - a.y1)
        val areaB = maxOf(0f, b.x2 - b.x1) * maxOf(0f, b.y2 - b.y1)
        val union = areaA + areaB - intersection
        return if (union <= 0f) 0f else intersection / union
    }

    /**
     * Class-aware greedy NMS. Input may be in any order; output is sorted by descending confidence.
     */
    fun suppress(
        candidates: List<BoxCandidate>,
        iouThreshold: Float,
        maxDetections: Int,
    ): List<BoxCandidate> {
        val sorted = candidates.sortedByDescending { it.confidence }
        val kept = ArrayList<BoxCandidate>(minOf(sorted.size, maxDetections))
        for (candidate in sorted) {
            if (kept.size >= maxDetections) break
            val suppressed = kept.any { existing ->
                existing.classId == candidate.classId &&
                    intersectionOverUnion(candidate, existing) > iouThreshold
            }
            if (!suppressed) kept.add(candidate)
        }
        return kept
    }
}
