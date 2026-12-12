package mihon.desktop.diagnostics

import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Opt-in page-transition frame probe. Disabled unless [REPORT_ENV] names an output path.
 * When disabled, probe composables return immediately and do not observe frames.
 */
object PageTransitionProbeConfig {
    const val REPORT_ENV = "MIHON_PAGE_TRANSITION_REPORT"
    const val CYCLE_ENV = "MIHON_PAGE_TRANSITION_CYCLE"
    const val EXIT_ENV = "MIHON_PAGE_TRANSITION_EXIT"
    const val SAMPLE_MS_ENV = "MIHON_PAGE_TRANSITION_SAMPLE_MS"
    const val WARMUP_MS_ENV = "MIHON_PAGE_TRANSITION_WARMUP_MS"

    const val DEFAULT_SAMPLE_MS = 600L
    const val DEFAULT_WARMUP_MS = 4_000L

    private val recordingGate = AtomicBoolean(false)

    fun reportPath(env: Map<String, String> = System.getenv()): Path? {
        val raw = env[REPORT_ENV]?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return Path.of(raw)
    }

    fun isEnabled(env: Map<String, String> = System.getenv()): Boolean = reportPath(env) != null

    fun cycleEnabled(env: Map<String, String> = System.getenv()): Boolean =
        isEnabled(env) && env[CYCLE_ENV] == "1"

    fun exitWhenDone(env: Map<String, String> = System.getenv()): Boolean =
        env[EXIT_ENV] == "1"

    fun sampleMs(env: Map<String, String> = System.getenv()): Long =
        env[SAMPLE_MS_ENV]?.toLongOrNull()?.takeIf { it in 100L..5_000L } ?: DEFAULT_SAMPLE_MS

    fun warmupMs(env: Map<String, String> = System.getenv()): Long =
        env[WARMUP_MS_ENV]?.toLongOrNull()?.takeIf { it in 0L..60_000L } ?: DEFAULT_WARMUP_MS

    /** When a cycle is active, recording stays off until [armRecording] after warmup. */
    fun shouldRecord(env: Map<String, String> = System.getenv()): Boolean {
        if (!isEnabled(env)) return false
        return if (cycleEnabled(env)) recordingGate.get() else true
    }

    fun armRecording() {
        recordingGate.set(true)
    }

    fun resetRecordingForTests() {
        recordingGate.set(false)
    }
}
