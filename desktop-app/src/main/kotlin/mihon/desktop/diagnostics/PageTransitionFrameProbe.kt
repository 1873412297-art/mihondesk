package mihon.desktop.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import java.awt.GraphicsEnvironment

/**
 * Samples real display frame timestamps for [sampleMs] after [transitionKey] changes.
 * No-op when [PageTransitionProbeConfig] is disabled, so production animations are untouched.
 */
@Composable
fun PageTransitionFrameProbe(
    transitionKey: Any?,
    label: String,
) {
    if (!PageTransitionProbeConfig.isEnabled()) return
    PageTransitionFrameProbeActive(transitionKey, label)
}

@Composable
private fun PageTransitionFrameProbeActive(
    transitionKey: Any?,
    label: String,
) {
    val sampleMs = PageTransitionProbeConfig.sampleMs()
    val reportPath = PageTransitionProbeConfig.reportPath() ?: return
    LaunchedEffect(transitionKey) {
        if (!PageTransitionProbeConfig.shouldRecord()) return@LaunchedEffect
        val frames = ArrayList<Long>(sampleMs.toInt() + 16)
        val start = withFrameNanos { it }
        frames += start
        val deadline = start + sampleMs * 1_000_000L
        while (true) {
            val frame = withFrameNanos { it }
            frames += frame
            if (frame >= deadline) break
        }
        val visit = PageTransitionFrameReporter.classifyVisit(label)
        val report = PageTransitionFrameStats.aggregate(
            frameNanos = frames,
            displayHz = currentDisplayHz(),
            label = label,
            sampleWindowMs = sampleMs,
            visit = visit,
        )
        PageTransitionFrameReporter.append(report, reportPath)
    }
}

internal fun currentDisplayHz(): Int {
    val rate = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment()
            .defaultScreenDevice
            .displayMode
            .refreshRate
    }.getOrDefault(0)
    return if (rate > 0) rate else 60
}
