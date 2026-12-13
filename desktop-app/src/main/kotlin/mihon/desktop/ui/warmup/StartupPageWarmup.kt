package mihon.desktop.ui.warmup

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Whether the shell may run its post-startup idle warmup. Off by default (tests, previews); the app
 * window turns it on once the startup splash is gone so the warmup never competes with it.
 */
val LocalStartupWarmupEnabled = compositionLocalOf { false }

/** One step of the post-startup warmup, run in order with a short pause between steps. */
sealed interface StartupWarmupStep<out K> {
    /** Mounts the tiny [NativeDrawWarmup] overlay for a couple of frames, then removes it. */
    data object NativeDraw : StartupWarmupStep<Nothing>

    /** Mounts a synthetic manga detail page (loading, then loaded) under the shell for a few frames. */
    data object DetailPage : StartupWarmupStep<Nothing>

    /** Pre-mounts the kept-alive page [key] off screen; [awaitReady] first (bounded by a timeout). */
    class Page<K>(val key: K, val awaitReady: suspend () -> Unit = {}) : StartupWarmupStep<K>
}

/** Timings of [StartupPageWarmupState.run]. */
data class StartupWarmupTimings(
    val settleFrames: Int = 3,
    val settleMs: Long = 600L,
    val pauseMs: Long = 200L,
    val readyTimeoutMs: Long = 1_500L,
    val stepTimeoutMs: Long = 3_000L,
)

/**
 * Drives the staged idle warmup: which page [warmKey] the keep-alive host should pre-mount and
 * whether the native draw overlay is shown. Each step waits for the host's callback
 * ([onWarmed] / [onNativeWarmed]) and gives up after [StartupWarmupTimings.stepTimeoutMs].
 */
@Stable
class StartupPageWarmupState<K : Any> {
    var warmKey by mutableStateOf<K?>(null)
        private set
    var nativeWarmupVisible by mutableStateOf(false)
        private set
    var detailWarmupVisible by mutableStateOf(false)
        private set

    private var pending: CompletableDeferred<Unit>? = null

    fun onWarmed(key: K) {
        if (key == warmKey) pending?.complete(Unit)
    }

    fun onNativeWarmed() {
        if (nativeWarmupVisible) pending?.complete(Unit)
    }

    fun onDetailWarmed() {
        if (detailWarmupVisible) pending?.complete(Unit)
    }

    suspend fun run(steps: List<StartupWarmupStep<K>>, timings: StartupWarmupTimings = StartupWarmupTimings()) {
        try {
            repeat(timings.settleFrames) { withFrameNanos { } }
            delay(timings.settleMs)
            steps.forEachIndexed { index, step ->
                if (index > 0) delay(timings.pauseMs)
                runStep(step, timings)
            }
        } finally {
            warmKey = null
            nativeWarmupVisible = false
            detailWarmupVisible = false
            pending = null
        }
    }

    private suspend fun runStep(step: StartupWarmupStep<K>, timings: StartupWarmupTimings) {
        val done = CompletableDeferred<Unit>()
        when (step) {
            StartupWarmupStep.NativeDraw -> {
                pending = done
                nativeWarmupVisible = true
                withTimeoutOrNull(timings.stepTimeoutMs) { done.await() }
                nativeWarmupVisible = false
            }
            StartupWarmupStep.DetailPage -> {
                pending = done
                detailWarmupVisible = true
                withTimeoutOrNull(timings.stepTimeoutMs) { done.await() }
                detailWarmupVisible = false
            }
            is StartupWarmupStep.Page -> {
                withTimeoutOrNull(timings.readyTimeoutMs) { step.awaitReady() }
                pending = done
                warmKey = step.key
                withTimeoutOrNull(timings.stepTimeoutMs) { done.await() }
                warmKey = null
            }
        }
        pending = null
    }
}

/**
 * Process-wide warmup status: the warmup runs once per process, and the page-transition probe cycle
 * waits for [done] so its cold visits measure the warmed pages, not the warmup itself.
 */
object StartupWarmupSignal {
    const val DISABLE_ENV = "MIHON_STARTUP_WARMUP"

    private val started = AtomicBoolean(false)
    private val _done = MutableStateFlow(false)
    val done: StateFlow<Boolean> = _done.asStateFlow()

    /** Off only with [DISABLE_ENV]=0 (A/B probing). */
    fun isEnabled(env: Map<String, String> = System.getenv()): Boolean = env[DISABLE_ENV] != "0"

    /** True for the first caller only. */
    fun tryStart(): Boolean = started.compareAndSet(false, true)

    fun markDone() {
        _done.value = true
    }

    internal fun resetForTests() {
        started.set(false)
        _done.value = false
    }
}
