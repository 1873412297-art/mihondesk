package mihon.desktop.extension

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import mihon.desktop.logging.DesktopLogger
import mihon.extension.ipc.IpcException
import mihon.extension.ipc.NetworkFailure
import mihon.extension.ipc.NetworkFailureKind
import mihon.extension.ipc.findNetworkFailure
import mihon.reader.source.ReaderFailure
import java.io.IOException

/**
 * Bounded retry policy for transient network / upstream failures on idempotent source reads.
 *
 * Uses injectable [delayFn] so tests can verify attempt counts and backoff delays deterministically
 * without sleeping in real time.
 */
data class SourceRetryPolicy(
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    val backoffDelaysMillis: List<Long> = DEFAULT_BACKOFF_DELAYS_MILLIS,
    val maxRetryAfterMillis: Long = DEFAULT_MAX_RETRY_AFTER_MILLIS,
    val delayFn: suspend (Long) -> Unit = { millis -> if (millis > 0L) delay(millis) },
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts must be at least 1" }
        require(maxRetryAfterMillis >= 0L) { "maxRetryAfterMillis must be non-negative" }
    }

    /**
     * Computes the delay before retry index [retryIndex] (0-based), or `null` when an explicit
     * `Retry-After` exceeds [maxRetryAfterMillis] and the caller should fail fast instead of
     * stalling or ignoring the server's backoff hint.
     */
    fun delayForRetry(retryIndex: Int, error: Exception): Long? {
        val explicitRetryAfter = findRetryAfterMillis(error)
        if (explicitRetryAfter != null) {
            if (explicitRetryAfter > maxRetryAfterMillis) return null
            return explicitRetryAfter.coerceAtLeast(0L)
        }
        val fallback = backoffDelaysMillis.getOrNull(retryIndex)
            ?: backoffDelaysMillis.lastOrNull()
            ?: 0L
        return fallback.coerceAtLeast(0L)
    }

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 3
        val DEFAULT_BACKOFF_DELAYS_MILLIS = listOf(600L, 1_500L)
        const val DEFAULT_MAX_RETRY_AFTER_MILLIS = 30_000L

        val Default = SourceRetryPolicy()
    }
}

/**
 * Retries [block] up to [SourceRetryPolicy.maxAttempts] total attempts on transient retryable
 * failures (`5xx`, `408`, `429`, `TIMEOUT`, `CONNECTION`, `TLS`).
 *
 * Deterministic client/auth/verification/parse errors (`401`, `403`, `404`, `WEB_VERIFICATION`,
 * `SITE_BLOCKED`, `AUTHENTICATION_REQUIRED`, `DOMAIN_DENIED`, `INVALID_REQUEST`, etc.) are never
 * retried. [CancellationException] is always rethrown immediately.
 */
internal suspend fun <T> retryTransientSourceRequest(
    operationName: String,
    sourceId: Long? = null,
    policy: SourceRetryPolicy = SourceRetryPolicy.Default,
    block: suspend () -> T,
): T {
    var lastError: Exception? = null
    for (attempt in 0 until policy.maxAttempts) {
        try {
            return block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            lastError = error
            val isLastAttempt = attempt + 1 >= policy.maxAttempts
            if (isLastAttempt || !isRetryableTransientSourceError(error)) {
                throw error
            }
            val delayMillis = policy.delayForRetry(attempt, error) ?: throw error
            val sourceTag = sourceId?.let { " (source=$it)" }.orEmpty()
            DesktopLogger.warn(
                "SourceRetry",
                "Transient failure during $operationName$sourceTag, " +
                    "retrying attempt ${attempt + 2}/${policy.maxAttempts} after ${delayMillis}ms: ${error.message}",
            )
            policy.delayFn(delayMillis)
        }
    }
    throw requireNotNull(lastError)
}

internal fun isTransientHttpStatus(code: Int): Boolean =
    code == 408 || code == 429 || code in 500..599

internal fun isRetryableTransientSourceError(error: Exception): Boolean {
    if (error is CancellationException) return false
    if (error is SourceHttpException) {
        if (error.kind in NON_RETRYABLE_IPC_KINDS) return false
        return isTransientHttpStatus(error.code)
    }
    val structuredFailure = error.findNetworkFailure()
    if (structuredFailure != null) {
        return isRetryableNetworkFailure(structuredFailure, error)
    }
    return when (error) {
        is IpcException -> isRetryableUnstructuredIpcError(error)
        is IOException -> error !is ReaderFailure
        else -> isRetryableTransientMessage(error.message.orEmpty())
    }
}

private fun isRetryableNetworkFailure(failure: NetworkFailure, error: Exception): Boolean = when (failure.kind) {
    NetworkFailureKind.DOMAIN_DENIED,
    NetworkFailureKind.INVALID_REQUEST,
    NetworkFailureKind.AUTHENTICATION_REQUIRED,
    NetworkFailureKind.WEB_VERIFICATION,
    NetworkFailureKind.SITE_BLOCKED,
    NetworkFailureKind.OFFLINE,
    NetworkFailureKind.PROXY,
    -> false
    NetworkFailureKind.TIMEOUT,
    NetworkFailureKind.CONNECTION,
    NetworkFailureKind.TLS,
    NetworkFailureKind.RATE_LIMITED,
    -> true
    NetworkFailureKind.HTTP_ERROR -> {
        if (failure.statusCode > 0) {
            isTransientHttpStatus(failure.statusCode)
        } else {
            isRetryableTransientMessage(error.message.orEmpty())
        }
    }
}

private fun isRetryableUnstructuredIpcError(error: IpcException): Boolean {
    if (error.isTimeout || error.errorKind == "Timeout") return true
    val msg = error.message.orEmpty()
    if (NON_RETRYABLE_MESSAGE_MARKERS.any { msg.contains(it, ignoreCase = true) }) return false
    return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
        TRANSIENT_IPC_MESSAGES.any { msg.contains(it, ignoreCase = true) }
}

private fun isRetryableTransientMessage(message: String): Boolean {
    if (NON_RETRYABLE_MESSAGE_MARKERS.any { message.contains(it, ignoreCase = true) }) return false
    return TRANSIENT_HTTP_REGEX.containsMatchIn(message)
}

private fun findRetryAfterMillis(error: Throwable): Long? =
    generateSequence(error) { it.cause }
        .take(16)
        .filterIsInstance<SourceHttpException>()
        .firstNotNullOfOrNull { it.retryAfterMillis }

private val NON_RETRYABLE_IPC_KINDS = setOf(
    NetworkFailureKind.DOMAIN_DENIED,
    NetworkFailureKind.INVALID_REQUEST,
    NetworkFailureKind.AUTHENTICATION_REQUIRED,
    NetworkFailureKind.WEB_VERIFICATION,
    NetworkFailureKind.SITE_BLOCKED,
)

private val NON_RETRYABLE_MESSAGE_MARKERS = listOf(
    "WEB_VERIFICATION",
    "SITE_BLOCKED",
    "AUTHENTICATION_REQUIRED",
    "DOMAIN_DENIED",
    "INVALID_REQUEST",
)

private val TRANSIENT_HTTP_REGEX = Regex(
    """(?:HTTP(?: error)?|status code)\s+(408|429|5[0-9]{2})\b""",
    RegexOption.IGNORE_CASE,
)

private val TRANSIENT_IPC_MESSAGES = listOf(
    "timed out",
    "Brokered HTTP request failed: TLS",
    "Brokered HTTP request failed: TIMEOUT",
    "Brokered HTTP request failed: CONNECTION",
    "IPC connection terminated",
    "SocketTimeoutException",
    "EOFException",
    "Connection reset",
)
