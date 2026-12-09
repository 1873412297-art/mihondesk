package mihon.desktop.security

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.platform.win32.Advapi32
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinError
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.platform.win32.WinNT.HANDLE
import com.sun.jna.platform.win32.WinNT.HANDLEByReference
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import mihon.desktop.logging.DesktopLogger
import java.awt.Window

/**
 * Fallback Windows credential prompt (`CredUIPromptForWindowsCredentialsW`) for machines where
 * Windows Hello is not configured (e.g., local account with only a Windows password).
 *
 * Collected credentials are validated via `LogonUserW`, and the resulting logon token's user SID is
 * verified against the current process token's user SID via `EqualSid` so another local account
 * cannot unlock this user's app lock.
 */
internal object WindowsCredentialPrompt {
    private const val TAG = "WindowsCredUI"
    private const val CREDUIWIN_AUTHPACKAGE_ONLY = 0x00000010
    private const val CREDUIWIN_ENUMERATE_CURRENT_USER = 0x00000200
    private const val LOGON32_LOGON_INTERACTIVE = 2
    private const val LOGON32_PROVIDER_DEFAULT = 0
    private const val TOKEN_QUERY = 0x0008
    private const val INITIAL_CHAR_CAPACITY = 256
    private const val ERROR_INSUFFICIENT_BUFFER = 122

    @Structure.FieldOrder("cbSize", "hwndParent", "pszMessageText", "pszCaptionText", "hbmBanner")
    class CredUiInfo : Structure() {
        @JvmField var cbSize: Int = 0

        @JvmField var hwndParent: Pointer? = null

        @JvmField var pszMessageText: WString? = null

        @JvmField var pszCaptionText: WString? = null

        @JvmField var hbmBanner: Pointer? = null
    }

    @Suppress("ktlint:standard:function-naming")
    private interface CredUi : StdCallLibrary {
        fun CredUIPromptForWindowsCredentialsW(
            pUiInfo: CredUiInfo,
            dwAuthError: Int,
            pulAuthPackage: IntByReference,
            pvInAuthBuffer: Pointer?,
            ulInAuthBufferSize: Int,
            ppvOutAuthBuffer: PointerByReference,
            pulOutAuthBufferSize: IntByReference,
            pfSave: Pointer?,
            dwFlags: Int,
        ): Int

        fun CredUnPackAuthenticationBufferW(
            dwFlags: Int,
            pAuthBuffer: Pointer,
            cbAuthBuffer: Int,
            pszUserName: CharArray,
            pcchMaxUserName: IntByReference,
            pszDomainName: CharArray,
            pcchMaxDomainName: IntByReference,
            pszPassword: CharArray,
            pcchMaxPassword: IntByReference,
        ): Boolean
    }

    private data class UnpackedCredentials(
        val userName: String,
        val domainName: String,
        val password: CharArray,
    ) {
        fun wipe() {
            password.fill('\u0000')
        }
    }

    private val credUi: CredUi? by lazy {
        runCatching { Native.load("credui", CredUi::class.java) }
            .onFailure { DesktopLogger.warn(TAG, "Failed to load credui.dll", it) }
            .getOrNull()
    }

    fun promptAndVerify(reason: String, ownerWindow: Window?): SystemAuthResult {
        val api = credUi ?: return SystemAuthResult.Unavailable("credui.dll is unavailable")
        val info = CredUiInfo().apply {
            cbSize = size()
            hwndParent = resolveHwnd(ownerWindow)
            pszMessageText = WString(reason)
            pszCaptionText = WString("Mihondesk")
        }
        val authPackage = IntByReference(0)
        val outBufRef = PointerByReference()
        val outSizeRef = IntByReference(0)
        val promptStatus = api.CredUIPromptForWindowsCredentialsW(
            pUiInfo = info,
            dwAuthError = 0,
            pulAuthPackage = authPackage,
            pvInAuthBuffer = null,
            ulInAuthBufferSize = 0,
            ppvOutAuthBuffer = outBufRef,
            pulOutAuthBufferSize = outSizeRef,
            pfSave = null,
            dwFlags = CREDUIWIN_AUTHPACKAGE_ONLY or CREDUIWIN_ENUMERATE_CURRENT_USER,
        )
        return when (promptStatus) {
            WinError.ERROR_SUCCESS -> verifyAuthBuffer(api, outBufRef.value, outSizeRef.value)
            WinError.ERROR_CANCELLED -> SystemAuthResult.Cancelled
            else -> {
                DesktopLogger.warn(TAG, "CredUIPromptForWindowsCredentialsW returned error $promptStatus")
                SystemAuthResult.Unavailable("Windows credential prompt failed ($promptStatus)")
            }
        }
    }

    private fun verifyAuthBuffer(api: CredUi, outBuf: Pointer?, outSize: Int): SystemAuthResult {
        if (outBuf == null || outSize <= 0) return SystemAuthResult.Failed
        var unpacked: UnpackedCredentials? = null
        return try {
            unpacked = unpackCredentials(api, outBuf, outSize) ?: return SystemAuthResult.Failed
            verifyCurrentWindowsUser(unpacked)
        } finally {
            unpacked?.wipe()
            outBuf.clear(outSize.toLong())
            Ole32.INSTANCE.CoTaskMemFree(outBuf)
        }
    }

    private fun unpackCredentials(api: CredUi, authBuffer: Pointer, authBufferSize: Int): UnpackedCredentials? {
        val userLen = IntByReference(INITIAL_CHAR_CAPACITY)
        val domainLen = IntByReference(INITIAL_CHAR_CAPACITY)
        val passLen = IntByReference(INITIAL_CHAR_CAPACITY)
        var userBuf = CharArray(userLen.value)
        var domainBuf = CharArray(domainLen.value)
        var passBuf = CharArray(passLen.value)
        var ok = api.CredUnPackAuthenticationBufferW(
            0,
            authBuffer,
            authBufferSize,
            userBuf,
            userLen,
            domainBuf,
            domainLen,
            passBuf,
            passLen,
        )
        if (!ok && Native.getLastError() == ERROR_INSUFFICIENT_BUFFER) {
            passBuf.fill('\u0000')
            userBuf = CharArray(userLen.value.coerceAtLeast(1))
            domainBuf = CharArray(domainLen.value.coerceAtLeast(1))
            passBuf = CharArray(passLen.value.coerceAtLeast(1))
            ok = api.CredUnPackAuthenticationBufferW(
                0,
                authBuffer,
                authBufferSize,
                userBuf,
                userLen,
                domainBuf,
                domainLen,
                passBuf,
                passLen,
            )
        }
        if (!ok) {
            passBuf.fill('\u0000')
            DesktopLogger.warn(TAG, "CredUnPackAuthenticationBufferW failed with error ${Native.getLastError()}")
            return null
        }
        val passwordChars = trimNullTerminator(passBuf)
        passBuf.fill('\u0000')
        return UnpackedCredentials(
            userName = Native.toString(userBuf),
            domainName = Native.toString(domainBuf),
            password = passwordChars,
        )
    }

    private fun verifyCurrentWindowsUser(credentials: UnpackedCredentials): SystemAuthResult {
        val tokenRef = HANDLEByReference()
        val domain = credentials.domainName.ifBlank { null }
        val passwordString = String(credentials.password)
        val loggedIn = Advapi32.INSTANCE.LogonUser(
            credentials.userName,
            domain,
            passwordString,
            LOGON32_LOGON_INTERACTIVE,
            LOGON32_PROVIDER_DEFAULT,
            tokenRef,
        )
        if (!loggedIn || tokenRef.value == null) {
            DesktopLogger.warn(TAG, "LogonUser verification failed with error ${Kernel32.INSTANCE.GetLastError()}")
            return SystemAuthResult.Failed
        }
        val logonToken = tokenRef.value
        return try {
            if (matchesCurrentProcessUserSid(logonToken)) {
                SystemAuthResult.Verified
            } else {
                DesktopLogger.warn(TAG, "LogonUser succeeded for a different Windows user SID; rejecting unlock")
                SystemAuthResult.Failed
            }
        } finally {
            Kernel32.INSTANCE.CloseHandle(logonToken)
        }
    }

    private fun matchesCurrentProcessUserSid(logonToken: HANDLE): Boolean {
        val currentTokenRef = HANDLEByReference()
        if (!Advapi32.INSTANCE.OpenProcessToken(Kernel32.INSTANCE.GetCurrentProcess(), TOKEN_QUERY, currentTokenRef)) {
            DesktopLogger.warn(TAG, "OpenProcessToken failed with error ${Kernel32.INSTANCE.GetLastError()}")
            return false
        }
        val currentToken = currentTokenRef.value
        return try {
            val currentUser = readTokenUser(currentToken) ?: return false
            val logonUser = readTokenUser(logonToken) ?: return false
            Advapi32.INSTANCE.EqualSid(currentUser.User.Sid, logonUser.User.Sid)
        } finally {
            Kernel32.INSTANCE.CloseHandle(currentToken)
        }
    }

    private fun readTokenUser(token: HANDLE): WinNT.TOKEN_USER? {
        val sizeRef = IntByReference(0)
        Advapi32.INSTANCE.GetTokenInformation(
            token,
            WinNT.TOKEN_INFORMATION_CLASS.TokenUser,
            null,
            0,
            sizeRef,
        )
        if (sizeRef.value <= 0) return null
        val tokenUser = WinNT.TOKEN_USER(sizeRef.value)
        val ok = Advapi32.INSTANCE.GetTokenInformation(
            token,
            WinNT.TOKEN_INFORMATION_CLASS.TokenUser,
            tokenUser,
            sizeRef.value,
            sizeRef,
        )
        if (!ok) return null
        tokenUser.read()
        return tokenUser
    }

    private fun trimNullTerminator(buffer: CharArray): CharArray {
        val nullIndex = buffer.indexOf('\u0000')
        val length = if (nullIndex >= 0) nullIndex else buffer.size
        return buffer.copyOf(length)
    }

    private fun resolveHwnd(ownerWindow: Window?): Pointer? {
        val fromWindow = ownerWindow?.takeIf { it.isDisplayable }?.let {
            runCatching { Native.getWindowPointer(it) }
                .onFailure { err -> DesktopLogger.warn(TAG, "Failed to get window pointer", err) }
                .getOrNull()
        }
        return fromWindow ?: User32.INSTANCE.GetForegroundWindow()?.pointer
    }
}
