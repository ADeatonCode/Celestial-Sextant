package com.example.diagnostics

import kotlin.math.sqrt

/**
 * Running mean / min / max / sample standard deviation for one downsampled window.
 */
class WindowStats {
    var count: Int = 0
        private set
    var min: Double = Double.POSITIVE_INFINITY
        private set
    var max: Double = Double.NEGATIVE_INFINITY
        private set
    private var sum: Double = 0.0
    private var sumSq: Double = 0.0

    fun add(value: Double) {
        if (!value.isFinite()) return
        count += 1
        sum += value
        sumSq += value * value
        if (value < min) min = value
        if (value > max) max = value
    }

    val mean: Double
        get() = if (count == 0) 0.0 else sum / count.toDouble()

    val std: Double
        get() {
            if (count < 2) return 0.0
            val m = mean
            val variance = (sumSq / count.toDouble()) - (m * m)
            return sqrt(variance.coerceAtLeast(0.0) * count.toDouble() / (count - 1).toDouble())
        }

    fun snapshot(): Map<String, Any?> {
        if (count == 0) {
            return mapOf("n" to 0, "mean" to null, "min" to null, "max" to null, "std" to null)
        }
        return mapOf(
            "n" to count,
            "mean" to mean,
            "min" to min,
            "max" to max,
            "std" to std
        )
    }

    fun reset() {
        count = 0
        min = Double.POSITIVE_INFINITY
        max = Double.NEGATIVE_INFINITY
        sum = 0.0
        sumSq = 0.0
    }
}
