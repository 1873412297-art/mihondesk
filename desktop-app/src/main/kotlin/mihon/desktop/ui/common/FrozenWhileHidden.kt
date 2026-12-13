package mihon.desktop.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import mihon.desktop.navigation.LocalShellPageActive
import mihon.desktop.navigation.LocalShellPageWarming

@PublishedApi
internal class FrozenValue<T>(var value: T)

/**
 * [live] (read lazily) while the enclosing kept-alive page is shown (or being warmed); while it is hidden, the
 * value it last had. A hidden page therefore reads no state from [live], so it is not recomposed
 * when [live] changes and picks the newest value up again when it is shown. Read the source only
 * through this function in the page, and keep the page lambda itself free of changing captures.
 */
@Composable
internal inline fun <T> frozenWhileHidden(crossinline live: () -> T): T {
    val reading = LocalShellPageActive.current || LocalShellPageWarming.current
    val frozen = remember { FrozenValue(live()) }
    if (reading) frozen.value = live()
    return frozen.value
}
