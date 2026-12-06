package mihon.desktop.extension

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import mihon.extension.ipc.BrokerHttpRequest
import mihon.extension.ipc.IpcException
import mihon.extension.ipc.NetworkFailureKind
import mihon.extension.ipc.RequestPriority
import mihon.extension.source.model.Page
import mihon.reader.image.ImageFormatDetector
import mihon.reader.image.ReaderImageFormat
import java.io.IOException

/** Shared by online reading and offline downloads: preserve the extension's full image pipeline. */
suspend fun downloadSourcePage(
    sourceId: Long,
    page: Page,
    chapterUrl: String,
    network: DesktopNetworkHelper,
    sourceManager: DesktopSourceManager? = null,
    processManager: WindowsExtensionProcessManager? = null,
    priority: Int = RequestPriority.READER,
): ByteArray = withContext(RequestPriority(priority)) {
    var failure: Exception? = null
    repeat(4) { attempt ->
        try {
            val sourceBytes = when {
                sourceManager != null -> sourceManager.getImage(sourceId, page)
                processManager != null -> processManager.getImage(sourceId, page)
                else -> null
            }
            val bytes = sourceBytes ?: run {
                val imageUrl = page.imageUrl?.takeIf { it.isNotBlank() } ?: page.url
                require(imageUrl.startsWith("https://") || imageUrl.startsWith("http://")) {
                    "Source returned no absolute image URL"
                }
                network.registerRuntimePageUrl(imageUrl, sourceId = sourceId)
                val headers = page.headers.toMutableMap()
                if (headers.keys.none { it.equals("Referer", ignoreCase = true) } &&
                    (chapterUrl.startsWith("https://") || chapterUrl.startsWith("http://"))
                ) {
                    headers["Referer"] = chapterUrl
                }
                network.downloadRawBytes(
                    BrokerHttpRequest("GET", imageUrl, headers, sourceId = sourceId, priority = priority),
                )
            }
            if (ImageFormatDetector.detect(bytes) == ReaderImageFormat.UNKNOWN) {
                throw mihon.reader.source.ReaderFailure.UnsupportedImage("server returned non-image data")
            }
            return@withContext bytes
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failure = error
            // Parsing and compatibility errors are deterministic; only retry network failures.
            if (!isRetryablePageError(error) || attempt == 3) throw error
            delay((error as? SourceHttpException)?.retryAfterMillis ?: (2_000L shl attempt))
        }
    }
    throw requireNotNull(failure)
}

private val RETRYABLE_IPC_KINDS = setOf(
    NetworkFailureKind.TIMEOUT,
    NetworkFailureKind.CONNECTION,
    NetworkFailureKind.TLS,
    NetworkFailureKind.RATE_LIMITED,
)

private val NON_RETRYABLE_IPC_KINDS = setOf(
    NetworkFailureKind.DOMAIN_DENIED,
    NetworkFailureKind.INVALID_REQUEST,
    NetworkFailureKind.AUTHENTICATION_REQUIRED,
    NetworkFailureKind.WEB_VERIFICATION,
    NetworkFailureKind.SITE_BLOCKED,
)

private val TRANSIENT_HTTP_REGEX = Regex("HTTP(?: error)? (408|429|5[0-9]{2})", RegexOption.IGNORE_CASE)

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

internal fun isRetryablePageError(error: Exception): Boolean = when (error) {
    is SourceHttpException -> error.code == 408 || error.code == 429 || error.code in 500..599
    is IpcException -> {
        val kind = error.networkFailure?.kind
        when {
            kind in NON_RETRYABLE_IPC_KINDS -> false
            kind in RETRYABLE_IPC_KINDS -> true
            error.isTimeout || error.errorKind == "Timeout" -> true
            else -> {
                val msg = error.message.orEmpty()
                TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                    TRANSIENT_IPC_MESSAGES.any { msg.contains(it, ignoreCase = true) }
            }
        }
    }
    is IOException -> error !is mihon.reader.source.ReaderFailure
    else -> TRANSIENT_HTTP_REGEX.containsMatchIn(error.message.orEmpty())
}
