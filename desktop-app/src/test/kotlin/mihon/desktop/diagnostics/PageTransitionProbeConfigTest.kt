package mihon.desktop.diagnostics

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.nio.file.Path

class PageTransitionProbeConfigTest {

    @AfterEach
    fun tearDown() {
        PageTransitionProbeConfig.resetRecordingForTests()
    }

    @Test
    fun `disabled when report env is missing`() {
        val env = emptyMap<String, String>()
        PageTransitionProbeConfig.isEnabled(env) shouldBe false
        PageTransitionProbeConfig.cycleEnabled(env) shouldBe false
        PageTransitionProbeConfig.shouldRecord(env) shouldBe false
        PageTransitionProbeConfig.reportPath(env) shouldBe null
    }

    @Test
    fun `enabled report path arms manual recording without cycle`() {
        val env = mapOf(PageTransitionProbeConfig.REPORT_ENV to "C:/tmp/report.jsonl")
        PageTransitionProbeConfig.isEnabled(env) shouldBe true
        PageTransitionProbeConfig.reportPath(env) shouldBe Path.of("C:/tmp/report.jsonl")
        PageTransitionProbeConfig.cycleEnabled(env) shouldBe false
        PageTransitionProbeConfig.shouldRecord(env) shouldBe true
    }

    @Test
    fun `cycle mode withholds recording until armed`() {
        val env = mapOf(
            PageTransitionProbeConfig.REPORT_ENV to "C:/tmp/report.jsonl",
            PageTransitionProbeConfig.CYCLE_ENV to "1",
        )
        PageTransitionProbeConfig.cycleEnabled(env) shouldBe true
        PageTransitionProbeConfig.shouldRecord(env) shouldBe false
        PageTransitionProbeConfig.armRecording()
        PageTransitionProbeConfig.shouldRecord(env) shouldBe true
    }

    @Test
    fun `sample and warmup fall back to defaults and clamp`() {
        PageTransitionProbeConfig.sampleMs(emptyMap()) shouldBe PageTransitionProbeConfig.DEFAULT_SAMPLE_MS
        PageTransitionProbeConfig.warmupMs(emptyMap()) shouldBe PageTransitionProbeConfig.DEFAULT_WARMUP_MS
        PageTransitionProbeConfig.sampleMs(mapOf(PageTransitionProbeConfig.SAMPLE_MS_ENV to "50")) shouldBe
            PageTransitionProbeConfig.DEFAULT_SAMPLE_MS
        PageTransitionProbeConfig.sampleMs(mapOf(PageTransitionProbeConfig.SAMPLE_MS_ENV to "900")) shouldBe 900L
        PageTransitionProbeConfig.exitWhenDone(mapOf(PageTransitionProbeConfig.EXIT_ENV to "1")) shouldBe true
    }
}
