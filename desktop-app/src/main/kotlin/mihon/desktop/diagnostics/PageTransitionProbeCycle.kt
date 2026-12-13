package mihon.desktop.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.ui.warmup.StartupWarmupSignal
import kotlin.system.exitProcess

/**
 * Debug-only navigator that walks shell destinations twice (cold then warm) and optionally
 * opens the first library manga as a full-page detail. Enabled only with
 * [PageTransitionProbeConfig.CYCLE_ENV]=1 together with a report path.
 */
@Composable
fun PageTransitionProbeCycle(
    onNavigate: (DesktopDestination) -> Unit,
    firstLibraryMangaId: () -> Long?,
    onOpenManga: (Long) -> Unit,
    onBackFromDetail: () -> Unit,
) {
    if (!PageTransitionProbeConfig.cycleEnabled()) return
    val sampleMs = PageTransitionProbeConfig.sampleMs()
    val warmupMs = PageTransitionProbeConfig.warmupMs()
    val settleMs = sampleMs + 250L
    val currentFirstId by rememberUpdatedState(firstLibraryMangaId)
    val currentOpenManga by rememberUpdatedState(onOpenManga)
    val currentBack by rememberUpdatedState(onBackFromDetail)
    val currentNavigate by rememberUpdatedState(onNavigate)
    LaunchedEffect(Unit) {
        DesktopLogger.info("PageTransitionProbe", "cycle warmup " + warmupMs + " ms")
        delay(warmupMs)
        // Let the post-startup page warmup finish so cold visits measure warmed pages, not the warmup.
        withTimeoutOrNull(STARTUP_WARMUP_WAIT_MS) { StartupWarmupSignal.done.first { it } }
        // Leave the default Library landing page first so the cold Library entry is a real transition.
        currentNavigate(DesktopDestination.History)
        delay(settleMs)
        PageTransitionProbeConfig.armRecording()
        val destinations = listOf(
            DesktopDestination.Library,
            DesktopDestination.History,
            DesktopDestination.Updates,
            DesktopDestination.Browse,
            DesktopDestination.Downloads,
            DesktopDestination.Stats,
            DesktopDestination.Settings,
        )
        DesktopLogger.info("PageTransitionProbe", "cycle cold pass")
        for (destination in destinations) {
            currentNavigate(destination)
            delay(settleMs)
        }
        DesktopLogger.info("PageTransitionProbe", "cycle warm pass")
        for (destination in destinations) {
            currentNavigate(destination)
            delay(settleMs)
        }
        currentNavigate(DesktopDestination.Library)
        delay(settleMs)
        var mangaId = currentFirstId()
        var waited = 0
        while (mangaId == null && waited < 10_000) {
            delay(250)
            waited += 250
            mangaId = currentFirstId()
        }
        if (mangaId != null) {
            DesktopLogger.info("PageTransitionProbe", "cycle library detail " + mangaId)
            currentOpenManga(mangaId)
            delay(settleMs)
            currentBack()
            delay(settleMs)
        } else {
            DesktopLogger.warn("PageTransitionProbe", "cycle skipped library detail; library empty")
        }
        DesktopLogger.info("PageTransitionProbe", "cycle complete")
        if (PageTransitionProbeConfig.exitWhenDone()) {
            exitProcess(0)
        }
    }
}

private const val STARTUP_WARMUP_WAIT_MS = 10_000L
