package mihon.desktop.webview

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.webview.cdp.CdpBrowserSession
import java.util.concurrent.atomic.AtomicBoolean

/** A visible Edge/Chrome window for sign-in or verification, with automatic cookie import. */
class InteractiveBrowser internal constructor(
    val sourceId: Long,
    private val session: CdpBrowserSession,
    private val sync: BrowserCookieSync,
    scope: CoroutineScope,
    private val onClosed: (InteractiveBrowser) -> Unit,
) : AutoCloseable {
    private val released = AtomicBoolean(false)

    /** True once the user closed the browser window (or it crashed). Cookies were synced up to then. */
    val closed: StateFlow<Boolean> get() = session.closed

    private val poller = scope.launch {
        while (isActive && !session.closed.value) {
            delay(SYNC_INTERVAL_MILLIS)
            if (session.closed.value) break
            runCatching { sync.pull(session) }.onFailure {
                DesktopLogger.debug("InteractiveBrowser", "Cookie sync skipped: ${it.message}")
            }
        }
        if (session.closed.value) release()
    }

    /** Copies the browser's current cookies into the app; returns how many cookies the browser had. */
    suspend fun syncCookies(): Int = if (session.closed.value) 0 else sync.pull(session)

    override fun close() {
        poller.cancel()
        session.close()
        release()
    }

    private fun release() {
        if (released.compareAndSet(false, true)) onClosed(this)
    }

    private companion object {
        const val SYNC_INTERVAL_MILLIS = 2_000L
    }
}
