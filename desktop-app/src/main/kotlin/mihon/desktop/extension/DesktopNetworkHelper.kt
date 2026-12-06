package mihon.desktop.extension

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import mihon.extension.ipc.BrokerHttpRequest
import mihon.extension.ipc.BrokerHttpResponse
import mihon.extension.ipc.NetworkFailureKind
import mihon.extension.network.TlsFallback
import mihon.extension.network.withTlsFallback
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class SourceHttpException(
    val code: Int,
    val retryAfterMillis: Long? = null,
    val kind: NetworkFailureKind? = null,
) : IOException("HTTP $code${kind?.let { " · $it" }.orEmpty()}")

class DesktopNetworkHelper(
    client: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(
            okhttp3.Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 8
            },
        )
        .connectionPool(okhttp3.ConnectionPool(12, 5, TimeUnit.MINUTES))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val defaultUserAgent: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/128.0.0.0 Safari/537.36 MihonW/1.0",
    private val cookieStore: DesktopCookieStore? = null,
    private val scheduler: NetworkRequestScheduler = NetworkRequestScheduler(),
    private val policyProvider: () -> DesktopNetworkPolicy = { DesktopNetworkPolicy() },
    /** Directory the extension host spills large request bodies into; see [readSpilledBody]. */
    private val brokerTempRoot: java.nio.file.Path? = null,
) : AutoCloseable {
    // Redirects are followed here so every destination uses its own permissions and session.
    private val baseClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectionSpecs(TlsFallback.defaultSpecs)
        .build()

    internal fun connectionSpecs(): List<okhttp3.ConnectionSpec> = currentClient().connectionSpecs

    @Volatile private var client = baseClient
    private var appliedPolicy: DesktopNetworkPolicy? = null

    @Synchronized
    private fun currentClient(): OkHttpClient {
        val policy = policyProvider().validate()
        if (policy != appliedPolicy) {
            val builder = baseClient.newBuilder()
                .connectTimeout(policy.connectTimeoutSeconds.toLong(), TimeUnit.SECONDS)
                .readTimeout(policy.readTimeoutSeconds.toLong(), TimeUnit.SECONDS)
                .writeTimeout(policy.readTimeoutSeconds.toLong(), TimeUnit.SECONDS)
            when (policy.proxyMode) {
                DesktopProxyMode.SYSTEM -> builder.proxy(null)
                DesktopProxyMode.DIRECT -> builder.proxy(java.net.Proxy.NO_PROXY)
                DesktopProxyMode.HTTP, DesktopProxyMode.SOCKS -> builder.proxy(
                    java.net.Proxy(
                        if (policy.proxyMode == DesktopProxyMode.HTTP) {
                            java.net.Proxy.Type.HTTP
                        } else {
                            java.net.Proxy.Type.SOCKS
                        },
                        java.net.InetSocketAddress.createUnresolved(policy.proxyHost, policy.proxyPort),
                    ),
                )
            }
            builder.dns(DesktopDns.forPolicy(policy, baseClient))
            client.connectionPool.evictAll()
            client = builder.withTlsFallback()
            appliedPolicy = policy
        }
        return client
    }
    private val domainRegistry = ExtensionDomainRegistry()
    private val memoryCookies = ConcurrentHashMap<String, List<Cookie>>()

    /** The policy in effect now, for child processes that open their own connections (JCEF). */
    fun currentPolicy(): DesktopNetworkPolicy = policyProvider().validate()

    fun userAgentFor(url: String): String = cookieStore?.getUserAgent(url.toHttpUrl().host)
        ?: policyProvider().userAgent.takeIf { it.isNotBlank() } ?: defaultUserAgent

    /** True when the extension sent no browser identity, only the token `Mozilla/5.0`. */
    internal fun isStubUserAgent(value: String?): Boolean {
        val agent = value?.trim().orEmpty()
        return agent.isEmpty() || (agent.startsWith("Mozilla/5.0", ignoreCase = true) && '(' !in agent)
    }

    fun registerExtensionDomains(pkg: String, domains: List<String>) =
        domainRegistry.registerExtensionDomains(pkg, domains)

    fun addExtensionDomains(pkg: String, domains: Collection<String>) =
        domainRegistry.addExtensionDomains(pkg, domains)

    fun registerSourceOwner(sourceId: Long, pkg: String) =
        domainRegistry.registerSourceOwner(sourceId, pkg)

    fun unregisterExtensionDomains(pkg: String) =
        domainRegistry.unregisterExtensionDomains(pkg)

    fun registerRuntimePageUrl(url: String, extensionId: String? = null, sourceId: Long? = null) =
        domainRegistry.registerRuntimePageUrl(url, extensionId, sourceId)

    fun isDomainAllowed(host: String, extensionId: String? = null): Boolean =
        domainRegistry.isDomainAllowed(host, extensionId)

    internal fun observedHosts(extensionId: String): Set<String> =
        domainRegistry.observedHosts(extensionId)

    suspend fun downloadRawBytes(request: BrokerHttpRequest): ByteArray {
        val response = execute(request)
        if (response.code !in 200..299) {
            throw SourceHttpException(
                response.code,
                retryAfter(
                    response.headers.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value?.firstOrNull(),
                ),
                response.failureKind(),
            )
        }
        return response.bytes
    }

    suspend fun executeBrokeredRequest(
        request: BrokerHttpRequest,
        browsing: Boolean = false,
    ): BrokerHttpResponse = runBrokered(request, browsing) { response ->
        val inlineBody = if (isBinaryContentType(response.headers)) {
            null
        } else {
            response.bytes.takeIf { it.size <= MAX_INLINE_BYTES }?.toString(Charsets.UTF_8)
        }
        BrokerHttpResponse(
            statusCode = response.code,
            headers = response.headers.mapValues { it.value.joinToString(", ") },
            body = inlineBody,
            bodyBase64 = Base64.getEncoder().encodeToString(response.bytes),
            headerValues = response.headers,
            finalUrl = response.url,
            failureKind = response.failureKind(),
        )
    }

    internal suspend fun executeBrokeredRequestToSpill(
        request: BrokerHttpRequest,
        spillDirectory: java.io.File,
        browsing: Boolean = false,
    ): BrokerHttpResponse = runBrokered(request, browsing) { response ->
        val headerMap = response.headers.mapValues { it.value.joinToString(", ") }
        val failureKind = response.failureKind()
        if (response.bytes.size > SPILL_THRESHOLD_BYTES) {
            spillDirectory.mkdirs()
            val file = java.io.File(spillDirectory, "broker-${java.util.UUID.randomUUID()}.bin")
            try {
                file.writeBytes(response.bytes)
            } catch (error: Exception) {
                file.delete()
                throw error
            }
            BrokerHttpResponse(
                statusCode = response.code,
                headers = headerMap,
                body = null,
                bodyBase64 = null,
                bodyFileName = file.name,
                headerValues = response.headers,
                finalUrl = response.url,
                failureKind = failureKind,
            )
        } else {
            val inlineBody = if (isBinaryContentType(response.headers)) {
                null
            } else {
                response.bytes.takeIf { it.size <= MAX_INLINE_BYTES }?.toString(Charsets.UTF_8)
            }
            BrokerHttpResponse(
                statusCode = response.code,
                headers = headerMap,
                body = inlineBody,
                bodyBase64 = Base64.getEncoder().encodeToString(response.bytes),
                headerValues = response.headers,
                finalUrl = response.url,
                failureKind = failureKind,
            )
        }
    }

    private suspend inline fun runBrokered(
        request: BrokerHttpRequest,
        browsing: Boolean,
        transform: (DesktopNetworkResponse) -> BrokerHttpResponse,
    ): BrokerHttpResponse = try {
        transform(execute(request, browsing))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (denied: SecurityException) {
        BrokerHttpResponse(403, error = denied.message, failureKind = NetworkFailureKind.DOMAIN_DENIED)
    } catch (invalid: IllegalArgumentException) {
        BrokerHttpResponse(400, error = invalid.message, failureKind = NetworkFailureKind.INVALID_REQUEST)
    } catch (failure: IOException) {
        val kind = when (failure) {
            is javax.net.ssl.SSLException -> NetworkFailureKind.TLS
            is java.net.SocketTimeoutException -> NetworkFailureKind.TIMEOUT
            is java.net.UnknownHostException, is java.net.NoRouteToHostException -> NetworkFailureKind.OFFLINE
            is java.net.ConnectException ->
                if (policyProvider().proxyMode in setOf(DesktopProxyMode.HTTP, DesktopProxyMode.SOCKS)) {
                    NetworkFailureKind.PROXY
                } else {
                    NetworkFailureKind.CONNECTION
                }
            else -> NetworkFailureKind.CONNECTION
        }
        mihon.desktop.logging.DesktopLogger.warn(
            "DesktopNetworkHelper",
            "Brokered ${request.method} ${request.url} failed ($kind) for ${request.extensionId ?: request.sourceId}",
            failure,
        )
        BrokerHttpResponse(502, error = "$kind: ${failure.message}", failureKind = kind)
    }

    internal fun readSpilledBody(fileName: String): ByteArray {
        val path = java.nio.file.Path.of(fileName).toAbsolutePath().normalize()
        // Resolve links before trusting the path: the extension host can write in its temp area.
        val real = path.toRealPath()
        val root = brokerTempRoot?.toAbsolutePath()?.normalize()
            ?: java.nio.file.Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize()
        val realRoot = runCatching { root.toRealPath() }.getOrNull()
        require(realRoot != null && real.startsWith(realRoot) && real.fileName.toString().startsWith("mihon-broker-")) {
            "Refusing request body outside the broker temp area: $fileName"
        }
        require(java.nio.file.Files.size(real) <= MAX_RESPONSE_BYTES) { "Request body exceeds 64 MiB" }
        return java.nio.file.Files.readAllBytes(real)
    }

    private suspend fun execute(request: BrokerHttpRequest, browsing: Boolean = false): DesktopNetworkResponse {
        val owner = request.extensionId ?: request.sourceId?.let(domainRegistry::ownerFor)
        val identity = owner ?: LEGACY_OWNER
        var url = request.url.toHttpUrl()
        var permittedCdnRedirect: HttpUrl? = null
        var method = request.method.uppercase()
        var bytes = request.bodyBase64?.let { Base64.getDecoder().decode(it) }
            ?: request.body?.toByteArray()
            ?: request.bodyFileName?.let { readSpilledBody(it) }
        require((bytes?.size ?: 0) <= MAX_RESPONSE_BYTES) { "Request body exceeds 64 MiB" }
        val headers = linkedMapOf<String, List<String>>()
        request.headers.forEach { (key, value) -> headers[key] = listOf(value) }
        request.headerValues.forEach { (key, values) ->
            headers.keys.removeAll { it.equals(key, true) }
            headers[key] = values
        }
        repeat(MAX_REDIRECTS + 1) { hop ->
            mihon.desktop.logging.DesktopLogger.debug("DesktopNetworkHelper", "Forwarding $method $url for $identity")
            enforceDomainAccess(url, owner, browsing, permittedCdnRedirect)
            val okRequest = buildOkHttpRequest(url, method, bytes, headers, identity)
            val response = scheduler.withPermit(url.host, "$identity:${request.sourceId}", request.priority) {
                awaitResponse(okRequest, identity).also { received ->
                    if (received.code == 429 || received.code == 503) {
                        retryAfter(
                            received.headers.entries.firstOrNull {
                                it.key.equals("Retry-After", true)
                            }?.value?.firstOrNull(),
                        )?.let { scheduler.deferHost(url.host, it) }
                    }
                }
            }
            val location = response.headers.entries
                .firstOrNull { it.key.equals("Location", true) }?.value?.firstOrNull()
            if (response.code !in REDIRECT_CODES || location == null) return response
            if (hop == MAX_REDIRECTS) throw IOException("Too many HTTP redirects")
            val next = url.resolve(location) ?: throw IOException("Invalid HTTP redirect")
            val cdnRedirect = next.takeIf { ImageCdnRedirectPolicy.allows(owner, method, url, it) }
            permittedCdnRedirect = cdnRedirect
            if (!browsing && cdnRedirect == null && ExtensionHostGuard.isAllowedScheme(next.scheme)) {
                domainRegistry.registerRedirectHost(next.host, owner)
            }
            if (next.host != url.host || next.scheme != url.scheme || next.port != url.port) {
                headers.keys.removeAll {
                    it.equals("Authorization", true) || it.equals("Cookie", true) || it.equals("Host", true)
                }
            }
            if ((response.code in setOf(301, 302) && method == "POST") || (response.code == 303 && method != "HEAD")) {
                method = "GET"
                bytes = null
                headers.keys.removeAll {
                    it.equals("Content-Type", true) || it.equals("Content-Length", true) ||
                        it.equals("Transfer-Encoding", true)
                }
            }
            url = next
        }
        error("Unreachable redirect state")
    }

    private fun enforceDomainAccess(
        url: HttpUrl,
        owner: String?,
        browsing: Boolean,
        permittedCdnRedirect: HttpUrl?,
    ) {
        val policy = policyProvider().domainPolicy
        val label = owner ?: "the request"
        when (domainRegistry.evaluateDomainAccess(url.host, url.scheme, owner, policy)) {
            DomainAccessResult.Allowed -> Unit
            DomainAccessResult.BlockedScheme -> throw SecurityException(
                "Access denied: unsupported URL scheme '${url.scheme}' for $label",
            )
            DomainAccessResult.BlockedPrivateNetwork -> throw SecurityException(
                "Access denied: private or local network host '${url.host}' is blocked for $label",
            )
            DomainAccessResult.BlockedByStrictPolicy -> {
                val allowedBypass = url == permittedCdnRedirect ||
                    (browsing && ExtensionHostGuard.isAllowedScheme(url.scheme))
                if (!allowedBypass) {
                    throw SecurityException(
                        "Access denied: domain '${url.host}' is not declared for $label under STRICT policy",
                    )
                }
            }
        }
    }

    private fun buildOkHttpRequest(
        url: HttpUrl,
        method: String,
        bytes: ByteArray?,
        headers: Map<String, List<String>>,
        identity: String,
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

    private suspend fun awaitResponse(
        request: Request,
        identity: String,
    ): DesktopNetworkResponse = suspendCancellableCoroutine { continuation ->
        val call = currentClient().newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        val parsed = Cookie.parseAll(it.request.url, it.headers)
                        if (cookieStore != null) {
                            cookieStore.saveFromResponse(identity, it.request.url, parsed)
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
                        val content = it.body.byteStream().use { stream -> stream.readNBytes(MAX_RESPONSE_BYTES + 1) }
                        if (content.size > MAX_RESPONSE_BYTES) throw IOException("HTTP response exceeds 64 MiB")
                        DesktopNetworkResponse(it.code, it.headers.toMultimap(), content, it.request.url.toString())
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (failure: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(failure)
                }
            }
        })
    }

    override fun close() {
        scheduler.close()
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }

    companion object {
        private const val LEGACY_OWNER = "__desktop__"
        private const val MAX_RESPONSE_BYTES = 64 * 1024 * 1024
        private const val MAX_INLINE_BYTES = 4 * 1024 * 1024
        private const val SPILL_THRESHOLD_BYTES = 256 * 1024
        private const val MAX_REDIRECTS = 8
        private val BINARY_CONTENT_PREFIXES = listOf("image/", "video/", "audio/", "application/octet-stream", "font/")

        internal fun isBinaryContentType(headers: Map<String, List<String>>): Boolean {
            val contentType = headers.entries
                .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
                ?.trim()
                ?.lowercase()
                ?: return false
            return BINARY_CONTENT_PREFIXES.any { contentType.startsWith(it) }
        }
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        internal fun retryAfter(raw: String?): Long? {
            raw ?: return null
            raw.trim().toLongOrNull()?.let { return it.coerceIn(0, 86400) * 1000 }
            return runCatching {
                val time = java.time.ZonedDateTime.parse(raw, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli()
                (time - System.currentTimeMillis()).coerceIn(0, 86400000)
            }.getOrNull()
        }
    }
}
