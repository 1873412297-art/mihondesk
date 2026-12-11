package mihon.desktop.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether the library "continue reading" strip is collapsed for this window.
 * Held by the app session so a new [LibraryPane] composition (navigation return,
 * detail page, destination switch) does not expand it again.
 */
internal class ContinueReadingCollapse {
    val collapsed: MutableState<Boolean> = mutableStateOf(false)
}

/** Null outside the app shell; previews and unit tests then keep composition-local state. */
internal val LocalContinueReadingCollapse = staticCompositionLocalOf<ContinueReadingCollapse?> { null }

@Composable
internal fun rememberContinueReadingCollapsed(): MutableState<Boolean> {
    val session = LocalContinueReadingCollapse.current
    val local = rememberSaveable { mutableStateOf(false) }
    return session?.collapsed ?: local
}
