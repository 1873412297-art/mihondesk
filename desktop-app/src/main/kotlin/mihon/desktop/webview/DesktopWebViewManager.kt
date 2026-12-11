package mihon.desktop.webview

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mihon.desktop.extension.DesktopCookieStore
import mihon.desktop.extension.DesktopNetworkHelper
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.platform.DesktopBrowserHelper
import mihon.desktop.webview.cdp.CdpBrowser
import mihon.desktop.webview.cdp.CdpBrowserLocator
import mihon.desktop.webview.cdp.CdpBrowserSession
import mihon.desktop.webview.cdp.cdpLaunchCommand
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** No Edge/Chrome was found, so pages can only open in the default browser without cookie sync. */
class BrowserUnavailableException(message: String) : IllegalStateException(message)

/**
 * Web pages for sources run in the user's installed Microsoft Edge or Google Chrome, driven over
 * the DevTools protocol on 127.0.0.1. Every session gets a throwaway profile under [cacheDirectory],
 * so the user's own browser profile is never read or changed; cookies move between that profile
 * and the app's [cookies] store explicitly. No browser process exists until a page is opened.
 */
class DesktopWebViewManager internal constructor(
    internal val cacheDirectory: Path,
    internal val network: DesktopNetworkHelper,
    internal val cookies: DesktopCookieStore,
    internal val idleTimeoutMillis: Long = 120_000,
    private val locateBrowser: () -> CdpBrowser? = { CdpBrowserLocator().locate() },
    internal val openExternalBrowser: (String) -> Boolean = DesktopBrowserHelper::openInBrowser,
    private val startSession: suspend (List<String>, Path, Boolean) -> CdpBrowserSession = CdpBrowserSession::start,
) : AutoCloseable {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val extensionSessions = ConcurrentHashMap<String, ExtensionBrowser>()
    private val interactiveSessions = ConcurrentHashMap.newKeySet<InteractiveBrowser>()
    val activeSessionCount: Int get() = extensionSessions.size + interactiveSessions.size

    init {
        scope.launch { removeStaleProfiles() }
    }

    internal suspend fun launch(headless: Boolean): CdpBrowserSession {
        val browser = locateBrowser() ?: throw BrowserUnavailableException(
            "Microsoft Edge or Google Chrome is required for source web pages; install one, " +
                "or set ${CdpBrowserLocator.OVERRIDE_ENV} to a Chromium-based browser.",
        )
        val profile = cacheDirectory.resolve("$PROFILE_PREFIX${UUID.randomUUID()}")
        val arguments = BrowserNetworkArguments.forPolicy(network.currentPolicy())
        DesktopLogger.info("DesktopWebViewManager", "Starting ${browser.kind} (headless=$headless)")
        return startSession(cdpLaunchCommand(browser.executable, profile, headless, arguments), profile, headless)
    }

    /**
     * Opens [url] in a visible browser window seeded with this source's cookies. Cookies are copied
     * back every few seconds and on [InteractiveBrowser.syncCookies], so a Cloudflare clearance or a
     * login survives the user simply closing the window.
     * @throws BrowserUnavailableException when no Edge/Chrome is installed; callers fall back to
     * [openExternalBrowser].
     */
    suspend fun openInteractive(sourceId: Long, extensionId: String, url: String): InteractiveBrowser {
        val host = url.toHttpUrl().also { require(it.scheme in setOf("http", "https")) }.host
        require(extensionId.isNotBlank())
        val session = launch(headless = false)
        try {
            val sync = BrowserCookieSync(cookies, extensionId, host)
            sync.seed(session)
            sync.userAgent = session.userAgent()
            session.startNavigation(url)
            val browser = InteractiveBrowser(sourceId, session, sync, scope) { interactiveSessions.remove(it) }
            interactiveSessions += browser
            return browser
        } catch (failure: Throwable) {
            session.close()
            throw failure
        }
    }

    /** Opens [url] in the default browser: no cookie sync, the user imports cookies manually. */
    internal fun openExternal(url: String) {
        require(url.toHttpUrl().scheme in setOf("http", "https"))
        check(openExternalBrowser(url)) { "Unable to open the system browser for $url" }
    }

    private fun removeStaleProfiles() {
        // A crash or power loss can leave a profile behind; no session of this run is using it yet.
        val entries = runCatching { Files.list(cacheDirectory).use { it.toList() } }.getOrNull().orEmpty()
        entries.filter { it.fileName.toString().startsWith(PROFILE_PREFIX) && Files.isDirectory(it) }.forEach { dir ->
            runCatching {
                Files.walk(dir).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
            }
        }
    }

    override fun close() {
        extensionSessions.values.toList().forEach { it.close() }
        extensionSessions.clear()
        interactiveSessions.toList().forEach { it.close() }
        scope.cancel()
    }

    private companion object {
        const val PROFILE_PREFIX = "cdp-"
    }
}
