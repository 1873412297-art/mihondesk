package mihon.desktop.security

import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import mihon.desktop.platform.DesktopPlatform
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.awt.Window

class WindowsUserAuthenticatorTest {

    private class FakeWindowsAuthBackend(
        private val helloResult: WindowsHelloResult?,
        private val credUiResult: SystemAuthResult = SystemAuthResult.Failed,
    ) : WindowsAuthBackend {
        var helloCalls = 0
        var credUiCalls = 0
        var lastReason: String? = null

        override fun requestWindowsHello(reason: String, ownerWindow: Window?): WindowsHelloResult? {
            helloCalls++
            lastReason = reason
            return helloResult
        }

        override fun promptWindowsCredentials(reason: String, ownerWindow: Window?): SystemAuthResult {
            credUiCalls++
            lastReason = reason
            return credUiResult
        }
    }

    @Test
    fun `windows hello verified succeeds without falling back to cred ui`() {
        val backend = FakeWindowsAuthBackend(WindowsHelloResult.Verified)
        val auth = WindowsUserAuthenticator(backend)

        auth.authenticate("Reset lock", null) shouldBe SystemAuthResult.Verified
        backend.helloCalls shouldBe 1
        backend.credUiCalls shouldBe 0
        backend.lastReason shouldBe "Reset lock"
    }

    @Test
    fun `windows hello cancellation returns cancelled without falling back`() {
        val backend = FakeWindowsAuthBackend(WindowsHelloResult.Canceled)
        val auth = WindowsUserAuthenticator(backend)

        auth.authenticate("Reset lock", null) shouldBe SystemAuthResult.Cancelled
        backend.helloCalls shouldBe 1
        backend.credUiCalls shouldBe 0
    }

    @Test
    fun `windows hello retries exhausted or busy returns failed without falling back`() {
        for (result in listOf(WindowsHelloResult.RetriesExhausted, WindowsHelloResult.DeviceBusy)) {
            val backend = FakeWindowsAuthBackend(result)
            val auth = WindowsUserAuthenticator(backend)

            auth.authenticate("Reset lock", null) shouldBe SystemAuthResult.Failed
            backend.helloCalls shouldBe 1
            backend.credUiCalls shouldBe 0
        }
    }

    @Test
    fun `windows hello unavailable states fall back to windows credential prompt`() {
        val fallbackTriggers = listOf(
            WindowsHelloResult.DeviceNotPresent,
            WindowsHelloResult.NotConfiguredForUser,
            WindowsHelloResult.DisabledByPolicy,
            null,
        )
        for (trigger in fallbackTriggers) {
            val backend = FakeWindowsAuthBackend(trigger, credUiResult = SystemAuthResult.Verified)
            val auth = WindowsUserAuthenticator(backend)

            auth.authenticate("Reset lock", null) shouldBe SystemAuthResult.Verified
            backend.helloCalls shouldBe 1
            backend.credUiCalls shouldBe 1
        }
    }

    @Test
    fun `winrt checkAvailability succeeds through live combase bindings on windows`() {
        assumeTrue(DesktopPlatform.isWindows)
        WindowsHelloInterop.checkAvailability().shouldNotBeNull()
    }
}
