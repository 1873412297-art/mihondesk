package mihon.desktop.diagnostics

import mihon.desktop.logging.DesktopLogger
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Appends one JSON line per measured transition and classifies cold vs warm by label.
 */
object PageTransitionFrameReporter {
    private val visitCounts = ConcurrentHashMap<String, AtomicInteger>()
    private val lock = Any()

    fun classifyVisit(label: String): PageTransitionVisit {
        val count = visitCounts.computeIfAbsent(label) { AtomicInteger(0) }.incrementAndGet()
        return if (count == 1) PageTransitionVisit.Cold else PageTransitionVisit.Warm
    }

    fun append(report: PageTransitionFrameReport, path: Path) {
        val line = report.toJsonLine() + System.lineSeparator()
        synchronized(lock) {
            Files.createDirectories(path.toAbsolutePath().parent)
            Files.writeString(
                path,
                line,
                UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.APPEND,
            )
        }
        DesktopLogger.info(
            "PageTransitionProbe",
            report.label + " " + report.visit.name.lowercase() +
                " frames=" + report.frames +
                " p50=" + "%.2f".format(report.p50Ms) +
                " p95=" + "%.2f".format(report.p95Ms) +
                " max=" + "%.2f".format(report.maxMs) +
                " over1.5x=" + report.over1_5x +
                " over2x=" + report.over2x +
                " earlyMax=" + "%.2f".format(report.earlyMaxMs) +
                " lateMax=" + "%.2f".format(report.lateMaxMs) +
                " hz=" + report.displayHz,
        )
    }

    fun resetForTests() {
        visitCounts.clear()
    }
}
