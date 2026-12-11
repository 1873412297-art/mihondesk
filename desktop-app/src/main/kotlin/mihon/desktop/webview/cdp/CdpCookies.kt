package mihon.desktop.webview.cdp

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Conversions between OkHttp cookies and DevTools Network.CookieParam / Network.Cookie. */
internal object CdpCookies {
    fun toParam(cookie: Cookie): JsonObject = buildJsonObject {
        put("name", cookie.name)
        put("value", cookie.value)
        if (cookie.hostOnly) {
            // A url without a domain makes a host-only cookie, exactly as stored.
            put("url", "${scheme(cookie.secure)}://${cookie.domain}${cookie.path}")
        } else {
            put("domain", ".${cookie.domain}")
        }
        put("path", cookie.path)
        put("secure", cookie.secure)
        put("httpOnly", cookie.httpOnly)
        if (cookie.persistent) put("expires", cookie.expiresAt / MILLIS_PER_SECOND)
    }

    fun fromBrowser(json: JsonObject): Pair<HttpUrl, Cookie>? = runCatching {
        val name = json.text("name")
        val rawDomain = json.text("domain")
        val domain = rawDomain.removePrefix(".")
        if (name.isBlank() || domain.isBlank()) return null
        val secure = json["secure"]?.jsonPrimitive?.booleanOrNull == true
        val builder = Cookie.Builder().name(name).value(json.text("value"))
            .path(json.text("path").ifBlank { "/" })
        if (rawDomain.startsWith('.')) builder.domain(domain) else builder.hostOnlyDomain(domain)
        if (secure) builder.secure()
        if (json["httpOnly"]?.jsonPrimitive?.booleanOrNull == true) builder.httpOnly()
        val session = json["session"]?.jsonPrimitive?.booleanOrNull == true
        val expires = json["expires"]?.jsonPrimitive?.doubleOrNull ?: -1.0
        if (!session && expires > 0) builder.expiresAt((expires * MILLIS_PER_SECOND).toLong())
        "${scheme(secure)}://$domain/".toHttpUrl() to builder.build()
    }.getOrNull()

    private fun scheme(secure: Boolean) = if (secure) "https" else "http"

    private fun JsonObject.text(key: String): String = get(key)?.jsonPrimitive?.contentOrNull.orEmpty()

    private const val MILLIS_PER_SECOND = 1000.0
}

/** Headless Chromium names itself HeadlessChrome, which sites treat as a bot. */
internal fun browserUserAgent(reported: String): String = reported.replace("HeadlessChrome/", "Chrome/")
