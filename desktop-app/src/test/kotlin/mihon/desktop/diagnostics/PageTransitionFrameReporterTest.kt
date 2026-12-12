package mihon.desktop.diagnostics

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class PageTransitionFrameReporterTest {

    @TempDir
    lateinit var tempDir: Path

    @AfterEach
    fun tearDown() {
        PageTransitionFrameReporter.resetForTests()
    }

    @Test
    fun `first label visit is cold and second is warm`() {
        PageTransitionFrameReporter.classifyVisit("shell:History") shouldBe PageTransitionVisit.Cold
        PageTransitionFrameReporter.classifyVisit("shell:History") shouldBe PageTransitionVisit.Warm
        PageTransitionFrameReporter.classifyVisit("shell:Browse") shouldBe PageTransitionVisit.Cold
    }

    @Test
    fun `append writes one json line per report`() {
        val path = tempDir.resolve("report.jsonl")
        val report = PageTransitionFrameStats.aggregate(
            frameNanos = listOf(0L, 5_000_000L),
            displayHz = 200,
            label = "shell:Updates",
            visit = PageTransitionVisit.Cold,
        )
        PageTransitionFrameReporter.append(report, path)
        PageTransitionFrameReporter.append(report.copy(visit = PageTransitionVisit.Warm), path)
        val lines = Files.readAllLines(path)
        lines.size shouldBe 2
        lines[0].contains("\"label\":\"shell:Updates\"") shouldBe true
        lines[1].contains("\"visit\":\"warm\"") shouldBe true
    }
}
