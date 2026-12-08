package mihon.desktop.extension

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mihon.desktop.logging.DesktopLogger
import mihon.extension.ipc.BrokerHttpRequest
import mihon.extension.ipc.BrokerHttpResponse
import mihon.extension.ipc.NetworkFailureKind
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Availability classification for a probed source mirror option. */
enum class MirrorProbeStatus {
    REACHABLE,
    SERVER_ERROR,
    BLOCKED,
    TIMEOUT,
    UNREACHABLE,
}

/** Probe result for a single [SourcePreferenceOption] of a mirror preference. */
data class SourceMirrorProbeResult(
    val optionValue: String,
    val targetUrl: String,
    val status: MirrorProbeStatus,
    val statusCode: Int? = null,
    val latencyMs: Long? = null,
    val error: String? = null,
)

/**
 * Extracts a normalized HTTP/HTTPS probe URL from [option], checking `option.value` first and
 * falling back to `option.label`. Bare hostnames (for example `18comic.vip` or `www.cdnutc.cc`)
 * are normalized to `https://<host>/`.
 */
fun extractProbeTargetUrl(option: SourcePreferenceOption, sourceBaseUrl: String? = null): String? {
    val defaultScheme = sourceBaseUrl?.trim()?.toHttpUrlOrNull()?.scheme
        ?.takeIf { it == "http" || it == "https" }
        ?: "https"
    return extractUrlOrHost(option.value, defaultScheme)
        ?: extractUrlOrHost(option.label, defaultScheme)
}

/**
 * True when [definition] is a [SourcePreferenceType.Select] preference with at least two options
 * that yield valid probeable mirror URLs.
 */
fun isMirrorPreference(definition: SourcePreferenceDefinition, sourceBaseUrl: String? = null): Boolean {
    if (definition.type != SourcePreferenceType.Select || definition.options.size < 2) return false
    var extractable = 0
    for (option in definition.options) {
        if (extractProbeTargetUrl(option, sourceBaseUrl) != null) {
            extractable++
            if (extractable >= 2) return true
        }
    }
    return false
}

/** Returns the `optionValue` of the [MirrorProbeStatus.REACHABLE] result with lowest latency. */
fun fastestReachableOptionValue(results: Map<String, SourceMirrorProbeResult>): String? =
    results.values
        .filter { it.status == MirrorProbeStatus.REACHABLE }
        .minByOrNull { it.latencyMs ?: Long.MAX_VALUE }
        ?.optionValue

/**
 * True when updating [definition] to [newValue] changes a mirror, host, domain, CDN, or endpoint
 * URL that an extension may have cached at instantiation time.
 */
internal fun isMirrorLikePreferenceChange(
    definition: SourcePreferenceDefinition,
    newValue: String,
): Boolean {
    if (isMirrorPreference(definition)) return true
    if (extractUrlOrHost(newValue, "https") != null) return true
    if (ExtensionPackageDomains.fromPreferenceValue(newValue).isNotEmpty()) return true
    val tokens = tokenizePreferenceKey(definition.key)
    if (tokens.any { it in MIRROR_KEY_TOKENS }) return true
    if ("api" in tokens && tokens.none { it in AUTH_KEY_TOKENS }) return true
    return false
}

/** Probes candidate mirror options in a [SourcePreferenceDefinition] concurrently. */
class SourceMirrorProbeService(
    private val networkHelper: DesktopNetworkHelper,
    private val timeoutMs: Long = 6_000L,
    private val maxConcurrency: Int = 4,
) {
    suspend fun probeDefinition(
        definition: SourcePreferenceDefinition,
        sourceBaseUrl: String? = null,
        extensionId: String? = null,
        sourceId: Long? = null,
    ): Map<String, SourceMirrorProbeResult> {
        val targets = definition.options.mapNotNull { option ->
            extractProbeTargetUrl(option, sourceBaseUrl)?.let { option to it }
        }
        if (targets.isEmpty()) return emptyMap()
        val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
        val results = withContext(Dispatchers.IO) {
            coroutineScope {
                targets.map { (option, targetUrl) ->
                    async {
                        semaphore.withPermit {
                            probeOption(option.value, targetUrl, extensionId, sourceId)
                        }
                    }
                }.awaitAll()
            }
        }
        return LinkedHashMap<String, SourceMirrorProbeResult>(results.size).apply {
            results.forEach { put(it.optionValue, it) }
        }
    }

    private suspend fun probeOption(
        optionValue: String,
        targetUrl: String,
        extensionId: String?,
        sourceId: Long?,
    ): SourceMirrorProbeResult {
        val startedAtNanos = System.nanoTime()
        return try {
            val response = withTimeout(timeoutMs) {
                executeProbeRequest(targetUrl, extensionId, sourceId)
            }
            classifyProbeResponse(optionValue, targetUrl, response, elapsedMs(startedAtNanos))
        } catch (timeout: TimeoutCancellationException) {
            DesktopLogger.debug("MirrorProbe", "Mirror probe timed out for $targetUrl", timeout)
            SourceMirrorProbeResult(
                optionValue = optionValue,
                targetUrl = targetUrl,
                status = MirrorProbeStatus.TIMEOUT,
                latencyMs = elapsedMs(startedAtNanos),
                error = timeout.message ?: "Timed out after ${timeoutMs}ms",
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DesktopLogger.warn("MirrorProbe", "Mirror probe failed for $targetUrl", error)
            SourceMirrorProbeResult(
                optionValue = optionValue,
                targetUrl = targetUrl,
                status = MirrorProbeStatus.UNREACHABLE,
                latencyMs = elapsedMs(startedAtNanos),
                error = error.message ?: error::class.simpleName,
            )
        }
    }

    private suspend fun executeProbeRequest(
        targetUrl: String,
        extensionId: String?,
        sourceId: Long?,
    ): BrokerHttpResponse {
        val headRequest = BrokerHttpRequest(
            method = "HEAD",
            url = targetUrl,
            extensionId = extensionId,
            sourceId = sourceId,
        )
        val headResponse = networkHelper.executeBrokeredRequest(headRequest, browsing = true)
        if (headResponse.error == null && headResponse.statusCode in FALLBACK_TO_GET_CODES) {
            return networkHelper.executeBrokeredRequest(
                headRequest.copy(method = "GET"),
                browsing = true,
            )
        }
        return headResponse
    }

    private fun classifyProbeResponse(
        optionValue: String,
        targetUrl: String,
        response: BrokerHttpResponse,
        latencyMs: Long,
    ): SourceMirrorProbeResult {
        if (response.error != null) {
            val status = when (response.failureKind) {
                NetworkFailureKind.TIMEOUT -> MirrorProbeStatus.TIMEOUT
                NetworkFailureKind.DOMAIN_DENIED -> MirrorProbeStatus.BLOCKED
                else -> MirrorProbeStatus.UNREACHABLE
            }
            val code = if (response.failureKind == NetworkFailureKind.DOMAIN_DENIED) response.statusCode else null
            return SourceMirrorProbeResult(
                optionValue = optionValue,
                targetUrl = targetUrl,
                status = status,
                statusCode = code,
                latencyMs = latencyMs,
                error = response.error,
            )
        }
        val status = when (response.statusCode) {
            in 200..399 -> MirrorProbeStatus.REACHABLE
            401, 403, 429 -> MirrorProbeStatus.BLOCKED
            in 500..599 -> MirrorProbeStatus.SERVER_ERROR
            else -> MirrorProbeStatus.UNREACHABLE
        }
        return SourceMirrorProbeResult(
            optionValue = optionValue,
            targetUrl = targetUrl,
            status = status,
            statusCode = response.statusCode,
            latencyMs = latencyMs,
        )
    }

    private fun elapsedMs(startedAtNanos: Long): Long =
        ((System.nanoTime() - startedAtNanos) / NANOS_PER_MILLI).coerceAtLeast(0L)

    companion object {
        private const val NANOS_PER_MILLI = 1_000_000L
        private val FALLBACK_TO_GET_CODES = setOf(405, 501)
    }
}

private fun extractUrlOrHost(raw: String, protocolRelativeScheme: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        parseValidHttpUrl(trimmed)?.let { return it }
    }

    for (match in EXPLICIT_URL_REGEX.findAll(trimmed)) {
        val candidate = match.value.trimEnd('.', ',', ';', ':', '!', '?')
        parseValidHttpUrl(candidate)?.let { return it }
    }

    if (trimmed.startsWith("//") && trimmed.length > 2) {
        parseValidHttpUrl("$protocolRelativeScheme:$trimmed")?.let { return it }
    }

    for (match in BARE_HOST_REGEX.findAll(trimmed)) {
        val host = match.groupValues[1].lowercase()
        if (isValidBareMirrorHost(host)) {
            val normalized = "https://$host/".toHttpUrlOrNull()
            if (normalized != null && normalized.topPrivateDomain() != null) {
                return normalized.toString()
            }
        }
    }
    return null
}

private fun parseValidHttpUrl(candidate: String): String? {
    val parsed = candidate.toHttpUrlOrNull() ?: return null
    val host = parsed.host.lowercase()
    if (host.isEmpty()) return null
    if ('.' !in host && ':' !in host && host != "localhost") return null
    return parsed.toString()
}

private fun isValidBareMirrorHost(lowerHost: String): Boolean {
    if (NON_HOST_PREFIXES.any { lowerHost.startsWith(it) }) return false
    val tld = lowerHost.substringAfterLast('.', "")
    if (tld.length < 2 || tld in NON_DOMAIN_TLDS) return false
    return true
}

private fun tokenizePreferenceKey(key: String): List<String> {
    val normalized = CAMEL_BOUNDARY_REGEX.replace(key, "$1_$2").lowercase()
    return normalized.split(KEY_SEPARATOR_REGEX).filter { it.isNotEmpty() }
}

private val EXPLICIT_URL_REGEX = Regex("https?://[^\\s<>\"'()\\[\\]{},，。;；]+", RegexOption.IGNORE_CASE)
private val BARE_HOST_REGEX = Regex(
    "(?<![a-zA-Z0-9@._-])((?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+" +
        "[a-zA-Z]{2,24})(?![a-zA-Z0-9.-])",
)
private val CAMEL_BOUNDARY_REGEX = Regex("([a-z0-9])([A-Z])")
private val KEY_SEPARATOR_REGEX = Regex("[^a-z0-9]+")

private val MIRROR_KEY_TOKENS = setOf(
    "url",
    "baseurl",
    "domain",
    "domains",
    "mirror",
    "mirrors",
    "host",
    "hosts",
    "cdn",
    "endpoint",
    "server",
    "route",
)
private val AUTH_KEY_TOKENS = setOf("key", "token", "secret", "password", "pass", "auth")

private val NON_DOMAIN_TLDS = setOf(
    "example", "invalid", "test", "localhost", "local", "internal",
    "html", "htm", "json", "xml", "txt", "png", "jpg", "jpeg", "gif", "webp", "avif", "svg",
    "css", "js", "ts", "apk", "mext", "wext", "jar", "dex", "class", "kt", "kts", "java",
    "properties", "sqlite", "db", "bin", "dat", "log", "yml", "yaml", "toml", "ini", "cfg",
    "conf", "bak", "tmp", "lock", "pid", "zip", "mov",
)

private val NON_HOST_PREFIXES = listOf(
    "eu.kanade.",
    "java.",
    "javax.",
    "kotlin.",
    "kotlinx.",
    "android.",
    "androidx.",
    "okhttp3.",
    "okio.",
    "org.jsoup.",
    "org.json.",
    "org.w3c.",
    "org.xml.",
    "org.apache.",
    "com.google.",
    "com.squareup.",
    "io.ktor.",
    "rx.",
    "uy.kohesive.",
    "keiyoushi.",
    "mihon.",
    "tachiyomi.",
)
