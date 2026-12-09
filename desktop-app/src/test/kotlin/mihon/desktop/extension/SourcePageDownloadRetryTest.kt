package mihon.desktop.extension

import io.kotest.matchers.shouldBe
import mihon.extension.ipc.IpcException
import mihon.extension.ipc.NetworkFailure
import mihon.extension.ipc.NetworkFailureKind
import mihon.reader.source.ReaderFailure
import org.junit.jupiter.api.Test

class SourcePageDownloadRetryTest {

    @Test
    fun `transient IPC timeout, TLS, and rate-limit errors are retryable`() {
        isRetryablePageError(IpcException("IPC callback 'broker_http' timed out")) shouldBe true
        isRetryablePageError(
            IpcException("Brokered HTTP request failed: TLS: Remote host terminated the handshake"),
        ) shouldBe true
        isRetryablePageError(
            IpcException(
                "Brokered HTTP request failed",
                networkFailure = NetworkFailure(NetworkFailureKind.TLS, 502, "n2.kemono.cr"),
            ),
        ) shouldBe true
        isRetryablePageError(IpcException("request failed", isTimeout = true)) shouldBe true
        isRetryablePageError(IpcException("HttpException: HTTP error 500 at keiyoushi.a.v.a")) shouldBe true
        isRetryablePageError(
            IpcException(
                "Server error",
                networkFailure = NetworkFailure(NetworkFailureKind.HTTP_ERROR, 500, "example.com"),
            ),
        ) shouldBe true
        isRetryablePageError(SourceHttpException(429)) shouldBe true
        isRetryablePageError(SourceHttpException(503)) shouldBe true
    }

    @Test
    fun `deterministic auth, verification, and unsupported image errors are not retried`() {
        isRetryablePageError(
            IpcException("Log in via WebView and purchase this chapter to read."),
        ) shouldBe false
        isRetryablePageError(
            IpcException(
                "Unauthorized",
                networkFailure = NetworkFailure(NetworkFailureKind.AUTHENTICATION_REQUIRED, 401, "example.com"),
            ),
        ) shouldBe false
        isRetryablePageError(
            IpcException(
                "Challenge",
                networkFailure = NetworkFailure(NetworkFailureKind.WEB_VERIFICATION, 403, "example.com"),
            ),
        ) shouldBe false
        isRetryablePageError(SourceHttpException(503, kind = NetworkFailureKind.WEB_VERIFICATION)) shouldBe false
        isRetryablePageError(SourceHttpException(404)) shouldBe false
        isRetryablePageError(ReaderFailure.UnsupportedImage("not an image")) shouldBe false
    }
}
