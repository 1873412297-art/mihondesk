package mihon.desktop.extension

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import mihon.extension.ipc.IpcException
import mihon.extension.ipc.NetworkFailure
import mihon.extension.ipc.NetworkFailureKind
import mihon.reader.source.ReaderFailure
import org.junit.jupiter.api.Test

class SourceRequestRetryTest {

    @Test
    fun `retries transient HTTP 500 until success with expected backoff delays`(): Unit = runBlocking {
        val delays = mutableListOf<Long>()
        val policy = SourceRetryPolicy(delayFn = { delays += it })
        var attempts = 0

        val result = retryTransientSourceRequest("getChapterList", sourceId = 42L, policy = policy) {
            attempts++
            if (attempts < 3) {
                throw IpcException(
                    "HttpException: HTTP error 500 at keiyoushi.a.v.a",
                    networkFailure = NetworkFailure(NetworkFailureKind.HTTP_ERROR, 500, "example.com"),
                )
            }
            "ok"
        }

        result shouldBe "ok"
        attempts shouldBe 3
        delays shouldBe listOf(600L, 1_500L)
    }

    @Test
    fun `exhausts bounded retries on persistent HTTP 500 and rethrows last failure`(): Unit = runBlocking {
        val delays = mutableListOf<Long>()
        val policy = SourceRetryPolicy(delayFn = { delays += it })
        var attempts = 0

        val thrown = shouldThrow<IpcException> {
            retryTransientSourceRequest("getMangaDetails", sourceId = 42L, policy = policy) {
                attempts++
                throw IpcException("HttpException: HTTP error 500 at keiyoushi.a.v.a")
            }
        }

        thrown.message shouldBe "HttpException: HTTP error 500 at keiyoushi.a.v.a"
        attempts shouldBe 3
        delays shouldBe listOf(600L, 1_500L)
    }

    @Test
    fun `respects explicit Retry-After and fails fast when Retry-After exceeds cap`(): Unit = runBlocking {
        val delays = mutableListOf<Long>()
        val policy = SourceRetryPolicy(maxRetryAfterMillis = 5_000L, delayFn = { delays += it })
        var attempts = 0

        val value = retryTransientSourceRequest("getPageList", policy = policy) {
            attempts++
            if (attempts == 1) throw SourceHttpException(429, retryAfterMillis = 1_250L)
            "recovered"
        }
        value shouldBe "recovered"
        attempts shouldBe 2
        delays shouldBe listOf(1_250L)

        delays.clear()
        var cappedAttempts = 0
        shouldThrow<SourceHttpException> {
            retryTransientSourceRequest("getPageList", policy = policy) {
                cappedAttempts++
                throw SourceHttpException(429, retryAfterMillis = 60_000L)
            }
        }
        cappedAttempts shouldBe 1
        delays shouldBe emptyList()
    }

    @Test
    fun `never retries 401 403 404 verification blocked domain invalid or parse errors`(): Unit = runBlocking {
        val nonRetryableErrors = listOf<Exception>(
            SourceHttpException(401),
            SourceHttpException(403),
            SourceHttpException(404),
            SourceHttpException(503, kind = NetworkFailureKind.WEB_VERIFICATION),
            IpcException(
                "HTTP error 403",
                networkFailure = NetworkFailure(NetworkFailureKind.HTTP_ERROR, 403, "a.com"),
            ),
            IpcException(
                "HTTP error 404",
                networkFailure = NetworkFailure(NetworkFailureKind.HTTP_ERROR, 404, "a.com"),
            ),
            IpcException(
                "Challenge",
                networkFailure = NetworkFailure(NetworkFailureKind.WEB_VERIFICATION, 503, "a.com"),
            ),
            IpcException("Blocked", networkFailure = NetworkFailure(NetworkFailureKind.SITE_BLOCKED, 403, "a.com")),
            IpcException(
                "Unauthorized",
                networkFailure = NetworkFailure(NetworkFailureKind.AUTHENTICATION_REQUIRED, 401, "a.com"),
            ),
            IpcException("Denied", networkFailure = NetworkFailure(NetworkFailureKind.DOMAIN_DENIED, 403, "a.com")),
            IpcException("Bad req", networkFailure = NetworkFailure(NetworkFailureKind.INVALID_REQUEST, 400, "a.com")),
            IpcException("Offline", networkFailure = NetworkFailure(NetworkFailureKind.OFFLINE, 502, "a.com")),
            IllegalStateException("Unexpected JSON token at offset 4"),
            ReaderFailure.UnsupportedImage("not an image"),
        )

        for (error in nonRetryableErrors) {
            val delays = mutableListOf<Long>()
            var attempts = 0
            shouldThrow<Exception> {
                retryTransientSourceRequest("testOp", policy = SourceRetryPolicy(delayFn = { delays += it })) {
                    attempts++
                    throw error
                }
            }
            attempts shouldBe 1
            delays shouldBe emptyList()
        }
    }

    @Test
    fun `rethrows CancellationException immediately without retrying`(): Unit = runBlocking {
        val delays = mutableListOf<Long>()
        var attempts = 0

        shouldThrow<CancellationException> {
            retryTransientSourceRequest("getChapterList", policy = SourceRetryPolicy(delayFn = { delays += it })) {
                attempts++
                throw CancellationException("user cancelled")
            }
        }
        attempts shouldBe 1
        delays shouldBe emptyList()

        var delayCancelAttempts = 0
        shouldThrow<CancellationException> {
            retryTransientSourceRequest(
                "getChapterList",
                policy = SourceRetryPolicy(delayFn = { throw CancellationException("cancelled in backoff") }),
            ) {
                delayCancelAttempts++
                throw IpcException("HttpException: HTTP error 500 at keiyoushi.a.v.a")
            }
        }
        delayCancelAttempts shouldBe 1
    }
}
