package mihon.desktop.webview

import kotlinx.serialization.json.JsonObject
import mihon.desktop.extension.DesktopCookieStore
import mihon.desktop.webview.cdp.CdpBrowserSession
import mihon.desktop.webview.cdp.CdpCookies
import okhttp3.Cookie

/**
 * Moves cookies between the app store and one browser profile.
 *
 * Cloudflare binds cf_clearance to the User-Agent that solved the challenge. When the browser hands
 * back a clearance, its UA becomes the one the app sends for that domain, replacing any older UA,
 * otherwise source requests would replay the new cookie with a stale agent and stay blocked.
 */
internal class BrowserCookieSync(
    private val store: DesktopCookieStore,
    private val extensionId: String,
    private val pageHost: String,
) {
    @Volatile var userAgent: String? = null
    private var lastFingerprint: Int? = null

    suspend fun seed(session: CdpBrowserSession, extra: List<Cookie> = emptyList()) {
        session.setCookies(store.loadAll(extensionId) + extra)
    }

    suspend fun pull(session: CdpBrowserSession): Int {
        val raw = session.cookies()
        import(raw)
        return raw.size
    }

    /** Saves browser cookies; returns the number saved, or 0 when nothing changed since last time. */
    @Synchronized
    fun import(raw: List<JsonObject>): Int {
        val converted = raw.mapNotNull(CdpCookies::fromBrowser)
        val fingerprint = converted.map { it.second.toString() }.sorted().hashCode()
        if (fingerprint == lastFingerprint) return 0
        lastFingerprint = fingerprint
        converted.groupBy({ it.first }, { it.second }).forEach { (url, cookies) ->
            store.saveFromResponse(extensionId, url, cookies)
        }
        userAgent?.let { agent ->
            converted.map { it.second }.filter { it.name == CLEARANCE }.forEach {
                store.rememberVerifiedUserAgent(it.domain, agent)
            }
            store.noteBrowserUserAgent(pageHost, agent)
        }
        return converted.size
    }

    private companion object {
        const val CLEARANCE = "cf_clearance"
    }
}
