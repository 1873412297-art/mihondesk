package mihon.desktop.security

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.COM.Unknown
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.User32
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import mihon.desktop.logging.DesktopLogger
import java.awt.Window

/**
 * Result of calling WinRT `Windows.Security.Credentials.UI.UserConsentVerifier` through
 * `IUserConsentVerifierInterop::RequestVerificationForWindowAsync`.
 */
internal enum class WindowsHelloResult(val code: Int) {
    Verified(0),
    DeviceNotPresent(1),
    NotConfiguredForUser(2),
    DisabledByPolicy(3),
    DeviceBusy(4),
    RetriesExhausted(5),
    Canceled(6),
    ;

    companion object {
        fun fromCode(code: Int): WindowsHelloResult? = entries.firstOrNull { it.code == code }
    }
}

internal enum class WindowsHelloAvailability(val code: Int) {
    Available(0),
    DeviceNotPresent(1),
    NotConfiguredForUser(2),
    DisabledByPolicy(3),
    DeviceBusy(4),
    ;

    companion object {
        fun fromCode(code: Int): WindowsHelloAvailability? = entries.firstOrNull { it.code == code }
    }
}

/**
 * Direct JNA/WinRT bridge to Windows Hello (`UserConsentVerifier`).
 *
 * Uses `IUserConsentVerifierInterop::RequestVerificationForWindowAsync` so the native Windows
 * Security dialog is properly owned by the desktop window and supports Face, Fingerprint, and PIN.
 */
internal object WindowsHelloInterop {
    private const val TAG = "WindowsHello"
    private const val CLASS_NAME = "Windows.Security.Credentials.UI.UserConsentVerifier"
    private const val RO_INIT_MULTITHREADED = 1
    private const val S_OK = 0
    private const val S_FALSE = 1
    private const val RPC_E_CHANGED_MODE = 0x80010106.toInt()
    private const val ASYNC_STATUS_STARTED = 0
    private const val ASYNC_STATUS_COMPLETED = 1
    private const val ASYNC_STATUS_CANCELED = 2
    private const val POLL_INTERVAL_MS = 25L

    private val IID_USER_CONSENT_VERIFIER_STATICS = Guid.REFIID(Guid.IID("AF4F3F91-564C-4DDC-B8B5-973447627C65"))
    private val IID_USER_CONSENT_VERIFIER_INTEROP = Guid.REFIID(Guid.IID("39E050C3-4E74-441A-8DC0-B81104DF949C"))
    private val IID_ASYNC_OP_VERIFICATION_RESULT = Guid.REFIID(Guid.IID("FD596FFD-2318-558F-9DBE-D21DF43764A5"))
    private val IID_ASYNC_INFO = Guid.REFIID(Guid.IID("00000036-0000-0000-C000-000000000046"))

    @Suppress("ktlint:standard:function-naming")
    private interface ComBase : StdCallLibrary {
        fun RoInitialize(initType: Int): Int
        fun RoUninitialize()
        fun WindowsCreateString(sourceString: WString, length: Int, string: PointerByReference): Int
        fun WindowsDeleteString(string: Pointer?): Int
        fun RoGetActivationFactory(
            activatableClassId: Pointer,
            iid: Guid.REFIID,
            factory: PointerByReference,
        ): Int
    }

    private class ComObject(pointer: Pointer) : Unknown(pointer) {
        fun invokeHResult(vtableSlot: Int, vararg args: Any?): Int =
            _invokeNativeInt(vtableSlot, arrayOf(pointer, *args))
    }

    private val comBase: ComBase? by lazy {
        runCatching { Native.load("combase", ComBase::class.java) }
            .onFailure { DesktopLogger.warn(TAG, "Failed to load combase.dll", it) }
            .getOrNull()
    }

    fun checkAvailability(): WindowsHelloAvailability? = withWinRt { api ->
        val factory = activateFactory(api, IID_USER_CONSENT_VERIFIER_STATICS) ?: return@withWinRt null
        try {
            val asyncOpRef = PointerByReference()
            val hr = factory.invokeHResult(vtableSlot = 6, asyncOpRef)
            if (hr < 0 || asyncOpRef.value == null) {
                DesktopLogger.warn(TAG, "CheckAvailabilityAsync failed with HRESULT 0x${hr.toUInt().toString(16)}")
                return@withWinRt null
            }
            val code = awaitIntResult(ComObject(asyncOpRef.value)) ?: return@withWinRt null
            WindowsHelloAvailability.fromCode(code)
        } finally {
            factory.Release()
        }
    }

    fun requestVerification(reason: String, ownerWindow: Window?): WindowsHelloResult? = withWinRt { api ->
        val hwnd = resolveHwnd(ownerWindow) ?: run {
            DesktopLogger.warn(TAG, "Cannot resolve native HWND for Windows Hello prompt")
            return@withWinRt null
        }
        val interop = activateFactory(api, IID_USER_CONSENT_VERIFIER_INTEROP) ?: return@withWinRt null
        val hMessage = createHString(api, reason)
        try {
            if (hMessage == null) return@withWinRt null
            val asyncOpRef = PointerByReference()
            val hr = interop.invokeHResult(
                vtableSlot = 6,
                hwnd,
                hMessage,
                IID_ASYNC_OP_VERIFICATION_RESULT,
                asyncOpRef,
            )
            if (hr < 0 || asyncOpRef.value == null) {
                DesktopLogger.warn(
                    TAG,
                    "RequestVerificationForWindowAsync failed with HRESULT 0x${hr.toUInt().toString(16)}",
                )
                return@withWinRt null
            }
            val code = awaitIntResult(ComObject(asyncOpRef.value)) ?: return@withWinRt null
            WindowsHelloResult.fromCode(code)
        } finally {
            if (hMessage != null) api.WindowsDeleteString(hMessage)
            interop.Release()
        }
    }

    private fun <T> withWinRt(block: (ComBase) -> T?): T? {
        val api = comBase ?: return null
        val initHr = api.RoInitialize(RO_INIT_MULTITHREADED)
        val shouldUninitialize = initHr == S_OK || initHr == S_FALSE
        if (!shouldUninitialize && initHr != RPC_E_CHANGED_MODE) {
            DesktopLogger.warn(TAG, "RoInitialize failed with HRESULT 0x${initHr.toUInt().toString(16)}")
            return null
        }
        return try {
            block(api)
        } catch (error: Throwable) {
            DesktopLogger.warn(TAG, "WinRT UserConsentVerifier invocation failed", error)
            null
        } finally {
            if (shouldUninitialize) api.RoUninitialize()
        }
    }

    private fun activateFactory(api: ComBase, iid: Guid.REFIID): ComObject? {
        val hClass = createHString(api, CLASS_NAME) ?: return null
        return try {
            val factoryRef = PointerByReference()
            val hr = api.RoGetActivationFactory(hClass, iid, factoryRef)
            if (hr < 0 || factoryRef.value == null) {
                DesktopLogger.warn(TAG, "RoGetActivationFactory failed with HRESULT 0x${hr.toUInt().toString(16)}")
                null
            } else {
                ComObject(factoryRef.value)
            }
        } finally {
            api.WindowsDeleteString(hClass)
        }
    }

    private fun createHString(api: ComBase, value: String): Pointer? {
        val ref = PointerByReference()
        val hr = api.WindowsCreateString(WString(value), value.length, ref)
        if (hr < 0) {
            DesktopLogger.warn(TAG, "WindowsCreateString failed with HRESULT 0x${hr.toUInt().toString(16)}")
            return null
        }
        return ref.value
    }

    private fun awaitIntResult(asyncOp: ComObject): Int? {
        val asyncInfoRef = PointerByReference()
        val qiHr = asyncOp.QueryInterface(IID_ASYNC_INFO, asyncInfoRef).toInt()
        val asyncInfo = if (qiHr >= 0 && asyncInfoRef.value != null) ComObject(asyncInfoRef.value) else null
        try {
            if (asyncInfo == null) {
                DesktopLogger.warn(
                    TAG,
                    "QueryInterface(IAsyncInfo) failed with HRESULT 0x${qiHr.toUInt().toString(16)}",
                )
                return null
            }
            val status = waitForCompletion(asyncInfo) ?: return null
            if (status == ASYNC_STATUS_CANCELED) return WindowsHelloResult.Canceled.code
            if (status != ASYNC_STATUS_COMPLETED) return null
            val resultRef = IntByReference()
            val resultHr = asyncOp.invokeHResult(vtableSlot = 8, resultRef)
            if (resultHr < 0) {
                DesktopLogger.warn(TAG, "GetResults failed with HRESULT 0x${resultHr.toUInt().toString(16)}")
                return null
            }
            return resultRef.value
        } finally {
            asyncInfo?.invokeHResult(vtableSlot = 10)
            asyncInfo?.Release()
            asyncOp.Release()
        }
    }

    private fun waitForCompletion(asyncInfo: ComObject): Int? {
        val statusRef = IntByReference(ASYNC_STATUS_STARTED)
        while (true) {
            val hr = asyncInfo.invokeHResult(vtableSlot = 7, statusRef)
            if (hr < 0) {
                DesktopLogger.warn(TAG, "IAsyncInfo::get_Status failed with HRESULT 0x${hr.toUInt().toString(16)}")
                return null
            }
            if (statusRef.value != ASYNC_STATUS_STARTED) return statusRef.value
            try {
                Thread.sleep(POLL_INTERVAL_MS)
            } catch (_: InterruptedException) {
                asyncInfo.invokeHResult(vtableSlot = 9)
                Thread.currentThread().interrupt()
                return ASYNC_STATUS_CANCELED
            }
        }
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
