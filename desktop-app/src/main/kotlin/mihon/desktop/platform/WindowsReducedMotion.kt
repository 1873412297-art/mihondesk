@file:Suppress("FunctionName")

package mihon.desktop.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.sun.jna.Native
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.delay
import mihon.desktop.logging.DesktopLogger

internal interface User32Spi : StdCallLibrary {
    fun SystemParametersInfoW(action: Int, param: Int, value: IntByReference, winIni: Int): Boolean
}

/** Reads Windows "Show animations in Windows" (SPI_GETCLIENTAREAANIMATION); false elsewhere or on error. */
object WindowsReducedMotion {
    private const val SPI_GETCLIENTAREAANIMATION = 0x1042

    private val isWindows: Boolean = System.getProperty("os.name").orEmpty()
        .startsWith("Windows", ignoreCase = true)

    /** Queries the OS each call so a mid-session change to Windows animations is picked up. */
    fun prefersReducedMotion(): Boolean {
        if (!isWindows) return false
        return runCatching {
            val user32 = Native.load("user32", User32Spi::class.java)
            val enabled = IntByReference(1)
            user32.SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, enabled, 0) && enabled.value == 0
        }.onFailure { err -> DesktopLogger.warn("ReducedMotion", "SPI query failed: " + err.message) }
            .getOrDefault(false)
    }

    /** Snapshot used as the CompositionLocal default before [rememberWindowsReducedMotion] runs. */
    val prefersReducedMotion: Boolean
        get() = prefersReducedMotion()
}

/**
 * Observes the Windows animations setting and refreshes about once a second so toggling
 * "Show animations in Windows" applies without restarting the app.
 */
@Composable
fun rememberWindowsReducedMotion(pollMillis: Long = 1000L): Boolean {
    var reduced by remember { mutableStateOf(WindowsReducedMotion.prefersReducedMotion()) }
    LaunchedEffect(pollMillis) {
        while (true) {
            delay(pollMillis)
            val next = WindowsReducedMotion.prefersReducedMotion()
            if (next != reduced) reduced = next
        }
    }
    return reduced
}
