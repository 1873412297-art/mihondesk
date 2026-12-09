package mihon.desktop.extension

import kotlinx.coroutines.suspendCancellableCoroutine
import mihon.extension.ipc.BrokerHttpRequest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun mergeBrokerHeaders(request: BrokerHttpRequest): MutableMap<String, List<String>> {
    val headers = linkedMapOf<String, List<String>>()
    request.headers.forEach { (key, value) -> headers[key] = listOf(value) }
    request.headerValues.forEach { (key, values) ->
        headers.keys.removeAll { it.equals(key, true) }
        headers[key] = values
    }
    return headers
}

internal fun stripCrossOriginHeaders(headers: MutableMap<String, List<String>>) {
    headers.keys.removeAll {
        it.equals("Authorization", true) || it.equals("Cookie", true) || it.equals("Host", true)
    }
}

internal fun stripBodyHeaders(headers: MutableMap<String, List<String>>) {
    headers.keys.removeAll {
        it.equals("Content-Type", true) || it.equals("Content-Length", true) ||
            it.equals("Transfer-Encoding", true)
    }
}

internal fun buildBrokerOkHttpRequest(
    url: HttpUrl,
    method: String,
    bytes: ByteArray?,
    headers: Map<String, List<String>>,
    identity: String,
    cookieStore: DesktopCookieStore?,
    memoryCookies: ConcurrentHashMap<String, List<Cookie>>,
    userAgentFor: (String) -> String,
    isStubUserAgent: (String?) -> Boolean,
): Request {
    val builder = Request.Builder().url(url)
    headers.forEach { (key, values) -> values.forEach { builder.addHeader(key, it) } }
    val stored = cookieStore?.loadForRequest(identity, url)
        ?: memoryCookies[identity].orEmpty().filter {
            it.expiresAt > System.currentTimeMillis() && it.matches(url)
        }
    // Cloudflare binds cf_clearance to the browser that solved the challenge, so a verified
    // session must be replayed with the WebView's User-Agent even if the extension sets its own.
    // A bare "Mozilla/5.0" is the same problem from the other side: chapter pages answer 403
    // (cf-mitigated: challenge) unless the agent names a real browser.
    val verified = stored.any { it.name == "cf_clearance" }
    val declaredAgent = headers.entries
        .firstOrNull { it.key.equals("User-Agent", true) }
        ?.value
        ?.firstOrNull { it.isNotBlank() }
    if (verified || isStubUserAgent(declaredAgent)) {
        builder.header("User-Agent", userAgentFor(url.toString()))
    }
    val ownCookie = headers.entries.filter { it.key.equals("Cookie", true) }
        .flatMap { it.value }.joinToString("; ").takeIf { it.isNotBlank() }
    val ownNames = ownCookie.orEmpty().split(';').map { it.substringBefore('=').trim() }.toSet()
    // Extension cookies win on name clashes; session cookies (e.g. cf_clearance) are appended.
    val selected = stored.filter { it.name !in ownNames }.joinToString("; ") { "${it.name}=${it.value}" }
    // User-entered cookies have no Secure metadata and are restricted to HTTPS.
    val manual = if (url.isHttps && ownCookie == null) cookieStore?.getCookieHeader(url.host) else null
    val value = listOfNotNull(ownCookie, selected.takeIf { it.isNotBlank() }, manual).joinToString("; ")
    if (value.isNotBlank()) builder.header("Cookie", value)
    val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.firstOrNull()
    val body = when (method) {
        "GET", "HEAD" -> null
        "POST", "PUT", "PATCH" -> (bytes ?: ByteArray(0)).toRequestBody(contentType?.toMediaTypeOrNull())
        else -> bytes?.toRequestBody(contentType?.toMediaTypeOrNull())
    }
    return builder.method(method, body).build()
}

internal suspend fun awaitBrokerHttpResponse(
    client: OkHttpClient,
    request: Request,
    identity: String,
    cookieStore: DesktopCookieStore?,
    memoryCookies: ConcurrentHashMap<String, List<Cookie>>,
    maxResponseBytes: Int,
): DesktopNetworkResponse = suspendCancellableCoroutine { continuation ->
    val call = client.newCall(request)
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, error: IOException) {
            if (continuation.isActive) continuation.resumeWithException(error)
        }

        override fun onResponse(call: Call, response: Response) {
            try {
                val result = response.use {
                    saveResponseCookies(it, identity, cookieStore, memoryCookies)
                    val content = it.body.byteStream().use { stream -> stream.readNBytes(maxResponseBytes + 1) }
                    if (content.size > maxResponseBytes) throw IOException("HTTP response exceeds 64 MiB")
                    DesktopNetworkResponse(it.code, it.headers.toMultimap(), content, it.request.url.toString())
                }
                if (continuation.isActive) continuation.resume(result)
            } catch (failure: Exception) {
                if (continuation.isActive) continuation.resumeWithException(failure)
            }
        }
    })
}

private fun saveResponseCookies(
    response: Response,
    identity: String,
    cookieStore: DesktopCookieStore?,
    memoryCookies: ConcurrentHashMap<String, List<Cookie>>,
) {
    val parsed = Cookie.parseAll(response.request.url, response.headers)
    if (cookieStore != null) {
        cookieStore.saveFromResponse(identity, response.request.url, parsed)
    } else {
        memoryCookies.compute(identity) { _, old ->
            old.orEmpty().filter { cookie ->
                cookie.expiresAt > System.currentTimeMillis() && parsed.none { fresh ->
                    fresh.name == cookie.name && fresh.domain == cookie.domain &&
                        fresh.path == cookie.path
                }
            } + parsed.filter { cookie -> cookie.expiresAt > System.currentTimeMillis() }
        }
    }
}
