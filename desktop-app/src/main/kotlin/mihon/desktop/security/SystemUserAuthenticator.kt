package mihon.desktop.security

import mihon.desktop.platform.DesktopPlatform
import java.awt.Window

/** Outcome of asking the host operating system to verify the currently signed-in desktop user. */
sealed interface SystemAuthResult {
    data object Verified : SystemAuthResult
    data object Cancelled : SystemAuthResult
    data object Failed : SystemAuthResult
    data class Unavailable(val reason: String? = null) : SystemAuthResult
}

/**
 * Verifies the currently signed-in desktop user via the operating system (for example Windows
 * Hello PIN/biometrics or Windows account credentials). Implementations may block waiting for
 * user interaction and must be called off the UI thread.
 */
fun interface SystemUserAuthenticator {
    fun authenticate(reason: String, ownerWindow: Window?): SystemAuthResult
}

internal fun createDefaultSystemUserAuthenticator(): SystemUserAuthenticator =
    if (DesktopPlatform.isWindows) {
        WindowsUserAuthenticator()
    } else {
        SystemUserAuthenticator { _, _ ->
            SystemAuthResult.Unavailable("System authentication is only implemented on Windows")
        }
    }
