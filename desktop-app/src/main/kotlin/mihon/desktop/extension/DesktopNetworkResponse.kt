package mihon.desktop.extension

import mihon.extension.ipc.NetworkFailureKind
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class SourceHttpException(
    val code: Int,
    val retryAfterMillis: Long? = null,
    val kind: NetworkFailureKind? = null,
) : IOException("HTTP $code${kind?.let { " · $it" }.orEmpty()}")

internal data class DesktopNetworkResponse(
    val code: Int,
    val headers: Map<String, List<String>>,
    val bytes: ByteArray,
    val url: String,
) {
    fun retryAfterHeader(): String? = headers.entries
        .firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
        ?.value
        ?.firstOrNull()

    fun failureKind(): NetworkFailureKind? {
        val preview = bytes.take(8_192).toByteArray().toString(Charsets.UTF_8).lowercase()
        return when {
            code == 429 -> NetworkFailureKind.RATE_LIMITED
            code == 403 && "cloudflare" in preview &&
                ("sorry, you have been blocked" in preview || "error code: 1020" in preview) ->
                NetworkFailureKind.SITE_BLOCKED
            code in setOf(403, 503) &&
                (
                    headers.any { (key, values) -> key.equals("cf-mitigated", true) && "challenge" in values } ||
                        "cf-chl-" in preview || "challenge-platform" in preview || "captcha" in preview
                    ) ->
                NetworkFailureKind.WEB_VERIFICATION
            code == 401 || code == 403 -> NetworkFailureKind.AUTHENTICATION_REQUIRED
            code !in 200..399 -> NetworkFailureKind.HTTP_ERROR
            else -> null
        }
    }
}

internal fun isBinaryContentHeaders(headers: Map<String, List<String>>): Boolean {
    val contentType = headers.entries
        .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
        ?.value
        ?.firstOrNull()
        ?.trim()
        ?.lowercase()
        ?: return false
    return BINARY_CONTENT_PREFIXES.any { contentType.startsWith(it) }
}

private val BINARY_CONTENT_PREFIXES = listOf("image/", "video/", "audio/", "application/octet-stream", "font/")

internal fun parseRetryAfterMillis(
    raw: String?,
    nowMillis: Long = System.currentTimeMillis(),
): Long? {
    raw ?: return null
    raw.trim().toLongOrNull()?.let { return it.coerceIn(0L, 86_400L) * 1_000L }
    return runCatching {
        val time = ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME)
            .toInstant().toEpochMilli()
        (time - nowMillis).coerceIn(0L, 86_400_000L)
    }.getOrNull()
}
