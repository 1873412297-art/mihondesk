package mihon.desktop.diagnostics

import io.kotest.matchers.doubles.shouldBeExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class PageTransitionFrameStatsTest {

    @Test
    fun `aggregates intervals with percentiles and vsync overrun counts`() {
        // 5 ms cadence. Early spike (12 ms) in the first 100 ms; late spike (18 ms) after it.
        val start = 1_000_000_000L
        val deltasMs = buildList {
            addAll(listOf(5.0, 5.0, 5.0, 12.0))
            repeat(20) { add(5.0) } // advances past the 100 ms early window
            add(18.0)
            add(5.0)
        }
        var t = start
        val frames = mutableListOf(start)
        for (d in deltasMs) {
            t += (d * 1_000_000).toLong()
            frames += t
        }

        val report = PageTransitionFrameStats.aggregate(
            frameNanos = frames,
            displayHz = 200,
            label = "shell:History",
            sampleWindowMs = 600,
            earlyWindowMs = 100,
            visit = PageTransitionVisit.Cold,
        )

        report.label shouldBe "shell:History"
        report.frames shouldBe frames.size
        report.intervals shouldBe deltasMs.size
        report.displayHz shouldBe 200
        report.vsyncMs shouldBeExactly 5.0
        report.p50Ms shouldBeExactly 5.0
        report.maxMs shouldBeExactly 18.0
        report.over1_5x shouldBe 2
        report.over2x shouldBe 2
        report.earlyMaxMs shouldBeExactly 12.0
        report.lateMaxMs shouldBeExactly 18.0
        report.sampleWindowMs shouldBe 600
        report.visit shouldBe PageTransitionVisit.Cold
        report.p95Ms shouldBeExactly 12.0
    }

    @Test
    fun `empty samples yield zeroed report without crashing`() {
        val report = PageTransitionFrameStats.aggregate(
            frameNanos = emptyList(),
            displayHz = 60,
            label = "shell:Library",
        )
        report.frames shouldBe 0
        report.intervals shouldBe 0
        report.p50Ms shouldBeExactly 0.0
        report.p95Ms shouldBeExactly 0.0
        report.maxMs shouldBeExactly 0.0
        report.over1_5x shouldBe 0
        report.over2x shouldBe 0
        report.vsyncMs shouldBeExactly 1000.0 / 60.0
    }

    @Test
    fun `falls back to 60 Hz when display reports zero refresh rate`() {
        val report = PageTransitionFrameStats.aggregate(
            frameNanos = listOf(0L, 16_000_000L),
            displayHz = 0,
            label = "x",
        )
        report.displayHz shouldBe 60
        report.vsyncMs shouldBeExactly 1000.0 / 60.0
    }

    @Test
    fun `json line includes the core metrics`() {
        val report = PageTransitionFrameStats.aggregate(
            frameNanos = listOf(0L, 5_000_000L, 10_000_000L),
            displayHz = 200,
            label = "shell:Browse",
            visit = PageTransitionVisit.Warm,
        )
        val json = report.toJsonLine()
        json shouldContain "\"label\":\"shell:Browse\""
        json shouldContain "\"visit\":\"warm\""
        json shouldContain "\"intervals\":2"
    }
}
