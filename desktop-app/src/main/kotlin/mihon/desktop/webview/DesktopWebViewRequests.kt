package mihon.desktop.webview

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import mihon.desktop.webview.cdp.CdpBrowserSession
import mihon.extension.ipc.WebViewRequest
import mihon.extension.ipc.WebViewResponse
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl

/** A headless browser page owned by one extension WebView. */
internal class ExtensionBrowser(
    val session: CdpBrowserSession,
    val sync: BrowserCookieSync,
    private val idle: BrowserIdleWatch,
) : AutoCloseable {
    fun touch() = idle.touch()
    fun startIdleWatch() = idle.start()
    override fun close() {
        idle.close()
        session.close()
    }
}

suspend fun DesktopWebViewManager.handleExtensionRequest(request: WebViewRequest): WebViewResponse {
    val key = "${request.extensionId}:${request.sourceId}:${request.sessionId}"
    return try {
        extensionSessions[key]?.touch()
        val value = when (request.action) {
            "open" -> openExtensionPage(key, request)
            "evaluate" -> evaluateExtensionScript(key, request)
            "destroy" -> {
                extensionSessions.remove(key)?.let { browser ->
                    runCatching { browser.sync.pull(browser.session) }
                    browser.close()
                }
                ""
            }
            "cookies", "getCookie" -> cookieRequest(request)
            "setCookie" -> setCookieRequest(request)
            "userAgent" -> network.userAgentFor(request.url.ifBlank { "https://localhost/" })
            else -> error("Unsupported WebView action: ${request.action}")
        }
        WebViewResponse(true, value)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        WebViewResponse(false, error = failure.message ?: "Browser operation failed")
    }
}

private suspend fun DesktopWebViewManager.openExtensionPage(key: String, request: WebViewRequest): String {
    val url = request.url.toHttpUrl()
    require(url.scheme in setOf("http", "https"))
    extensionSessions.remove(key)?.close()
    val session = launch(headless = true)
    val browser = ExtensionBrowser(
        session,
        BrowserCookieSync(cookies, request.extensionId, url.host),
        BrowserIdleWatch(scope, idleTimeoutMillis, key, close = { extensionSessions.remove(key)?.close() }),
    )
    try {
        val declared = request.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
        // A stored agent keeps an existing cf_clearance valid; otherwise the browser's own agent.
        val agent = declared?.takeUnless(network::isStubUserAgent)
            ?: cookies.getUserAgent(url.host)
            ?: session.userAgent()
        session.overrideUserAgent(agent)
        browser.sync.userAgent = agent
        val extra = request.headers.filterKeys { !it.equals("User-Agent", true) && !it.equals("Cookie", true) }
        if (extra.isNotEmpty()) session.setExtraHeaders(extra)
        val declaredCookies = request.headers.entries.filter { it.key.equals("Cookie", true) }
            .flatMap { it.value.split(';') }
            .mapNotNull { Cookie.parse(url, it.trim()) }
        browser.sync.seed(session, declaredCookies)
        session.navigate(request.url, PAGE_LOAD_TIMEOUT_MILLIS)
        browser.sync.pull(session)
        extensionSessions[key] = browser
        browser.startIdleWatch()
        scope.launch {
            session.closed.first { it }
            extensionSessions.remove(key, browser)
            browser.close()
        }
    } catch (failure: Throwable) {
        browser.close()
        throw failure
    }
    return ""
}

private suspend fun DesktopWebViewManager.evaluateExtensionScript(key: String, request: WebViewRequest): String {
    val browser = extensionSessions[key] ?: error("Browser session is not open")
    browser.touch()
    val value = try {
        browser.session.evaluate(request.script, SCRIPT_TIMEOUT_MILLIS)
    } catch (failure: IllegalStateException) {
        // A script that never settles would pin the page; drop it rather than leak the process.
        if (failure.message.orEmpty().contains("timed out")) extensionSessions.remove(key)?.close()
        throw failure
    }
    runCatching { browser.sync.pull(browser.session) }
    return value
}

internal suspend fun DesktopWebViewManager.cookieRequest(request: WebViewRequest): String {
    liveSessions(request).forEach { runCatching { it.sync.pull(it.session) } }
    if (request.url.isBlank()) return ""
    return cookies.loadForRequest(request.extensionId, request.url.toHttpUrl())
        .joinToString("; ") { "${it.name}=${it.value}" }
}

internal suspend fun DesktopWebViewManager.setCookieRequest(request: WebViewRequest): String {
    val url = request.url.toHttpUrl()
    check(network.isDomainAllowed(url.host, request.extensionId)) { "Cookie origin is not allowed" }
    val cookie = Cookie.parse(url, request.value) ?: error("Invalid browser cookie")
    cookies.saveFromResponse(request.extensionId, url, listOf(cookie))
    liveSessions(request).forEach { it.session.setCookies(listOf(cookie)) }
    return ""
}

private fun DesktopWebViewManager.liveSessions(request: WebViewRequest): List<ExtensionBrowser> =
    extensionSessions.filterKeys { it.startsWith("${request.extensionId}:${request.sourceId}:") }.values.toList()

private const val PAGE_LOAD_TIMEOUT_MILLIS = 30_000L
private const val SCRIPT_TIMEOUT_MILLIS = 15_000L
