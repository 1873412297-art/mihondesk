package mihon.desktop.diagnostics

import kotlin.math.max

enum class PageTransitionVisit {
    Cold,
    Warm,
    Unknown,
}

data class PageTransitionFrameReport(
    val label: String,
    val frames: Int,
    val intervals: Int,
    val displayHz: Int,
    val vsyncMs: Double,
    val p50Ms: Double,
    val p95Ms: Double,
    val maxMs: Double,
    val over1_5x: Int,
    val over2x: Int,
    val earlyMaxMs: Double,
    val lateMaxMs: Double,
    val sampleWindowMs: Long,
    val visit: PageTransitionVisit = PageTransitionVisit.Unknown,
) {
    fun toJsonLine(): String = buildString {
        append('{')
        append("\"label\":\"").append(label).append("\",")
        append("\"visit\":\"").append(visit.name.lowercase()).append("\",")
        append("\"frames\":").append(frames).append(',')
        append("\"intervals\":").append(intervals).append(',')
        append("\"displayHz\":").append(displayHz).append(',')
        append("\"vsyncMs\":").append(vsyncMs).append(',')
        append("\"p50Ms\":").append(p50Ms).append(',')
        append("\"p95Ms\":").append(p95Ms).append(',')
        append("\"maxMs\":").append(maxMs).append(',')
        append("\"over1_5x\":").append(over1_5x).append(',')
        append("\"over2x\":").append(over2x).append(',')
        append("\"earlyMaxMs\":").append(earlyMaxMs).append(',')
        append("\"lateMaxMs\":").append(lateMaxMs).append(',')
        append("\"sampleWindowMs\":").append(sampleWindowMs)
        append('}')
    }
}

object PageTransitionFrameStats {
    fun aggregate(
        frameNanos: List<Long>,
        displayHz: Int,
        label: String,
        sampleWindowMs: Long = 600,
        earlyWindowMs: Long = 100,
        visit: PageTransitionVisit = PageTransitionVisit.Unknown,
    ): PageTransitionFrameReport {
        val hz = if (displayHz > 0) displayHz else 60
        val vsyncMs = 1000.0 / hz
        if (frameNanos.size < 2) {
            return PageTransitionFrameReport(
                label = label,
                frames = frameNanos.size,
                intervals = 0,
                displayHz = hz,
                vsyncMs = vsyncMs,
                p50Ms = 0.0,
                p95Ms = 0.0,
                maxMs = 0.0,
                over1_5x = 0,
                over2x = 0,
                earlyMaxMs = 0.0,
                lateMaxMs = 0.0,
                sampleWindowMs = sampleWindowMs,
                visit = visit,
            )
        }
        val start = frameNanos.first()
        val intervals = ArrayList<Double>(frameNanos.size - 1)
        var earlyMax = 0.0
        var lateMax = 0.0
        for (i in 0 until frameNanos.lastIndex) {
            val ms = (frameNanos[i + 1] - frameNanos[i]) / 1_000_000.0
            intervals += ms
            val offsetMs = (frameNanos[i] - start) / 1_000_000.0
            if (offsetMs < earlyWindowMs) {
                earlyMax = max(earlyMax, ms)
            } else {
                lateMax = max(lateMax, ms)
            }
        }
        val sorted = intervals.sorted()
        val p50 = percentile(sorted, 0.50)
        val p95 = percentile(sorted, 0.95)
        val threshold15 = vsyncMs * 1.5
        val threshold2 = vsyncMs * 2.0
        return PageTransitionFrameReport(
            label = label,
            frames = frameNanos.size,
            intervals = intervals.size,
            displayHz = hz,
            vsyncMs = vsyncMs,
            p50Ms = p50,
            p95Ms = p95,
            maxMs = sorted.last(),
            over1_5x = intervals.count { it > threshold15 },
            over2x = intervals.count { it > threshold2 },
            earlyMaxMs = earlyMax,
            lateMaxMs = lateMax,
            sampleWindowMs = sampleWindowMs,
            visit = visit,
        )
    }

    private fun percentile(sorted: List<Double>, fraction: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val index = (sorted.size * fraction).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[index]
    }
}
