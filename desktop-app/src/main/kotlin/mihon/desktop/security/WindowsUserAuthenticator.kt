package mihon.desktop.security

import java.awt.Window

internal interface WindowsAuthBackend {
    fun requestWindowsHello(reason: String, ownerWindow: Window?): WindowsHelloResult?
    fun promptWindowsCredentials(reason: String, ownerWindow: Window?): SystemAuthResult
}

internal object LiveWindowsAuthBackend : WindowsAuthBackend {
    override fun requestWindowsHello(reason: String, ownerWindow: Window?): WindowsHelloResult? =
        WindowsHelloInterop.requestVerification(reason, ownerWindow)

    override fun promptWindowsCredentials(reason: String, ownerWindow: Window?): SystemAuthResult =
        WindowsCredentialPrompt.promptAndVerify(reason, ownerWindow)
}

/**
 * Authenticates the current Windows user: prefers Windows Hello (`UserConsentVerifier`) and falls
 * back to Windows account credentials (`CredUI` + `LogonUserW` + `EqualSid`) when Windows Hello is
 * not present or not configured on the machine.
 */
internal class WindowsUserAuthenticator(
    private val backend: WindowsAuthBackend = LiveWindowsAuthBackend,
) : SystemUserAuthenticator {

    override fun authenticate(reason: String, ownerWindow: Window?): SystemAuthResult {
        val helloResult = backend.requestWindowsHello(reason, ownerWindow)
        return when (helloResult) {
            WindowsHelloResult.Verified -> SystemAuthResult.Verified
            WindowsHelloResult.Canceled -> SystemAuthResult.Cancelled
            WindowsHelloResult.RetriesExhausted,
            WindowsHelloResult.DeviceBusy,
            -> SystemAuthResult.Failed
            WindowsHelloResult.DeviceNotPresent,
            WindowsHelloResult.NotConfiguredForUser,
            WindowsHelloResult.DisabledByPolicy,
            null,
            -> backend.promptWindowsCredentials(reason, ownerWindow)
        }
    }
}
