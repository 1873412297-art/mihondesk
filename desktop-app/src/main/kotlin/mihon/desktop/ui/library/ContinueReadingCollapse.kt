package mihon.desktop.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether the library "continue reading" strip is collapsed.
 * Held by the app session so a new [LibraryPane] composition (navigation return,
 * detail page, destination switch) does not expand it again, and seeded from and written back to
 * the desktop preferences through [persist] so it also survives a restart.
 */
internal class ContinueReadingCollapse(
    initial: Boolean = false,
    private val persist: (Boolean) -> Unit = {},
) {
    private val state = mutableStateOf(initial)

    val collapsed: MutableState<Boolean> = object : MutableState<Boolean> {
        override var value: Boolean
            get() = state.value
            set(value) {
                if (state.value == value) return
                state.value = value
                persist(value)
            }

        override fun component1(): Boolean = value

        override fun component2(): (Boolean) -> Unit = { value = it }
    }
}

/** Null outside the app shell; previews and unit tests then keep composition-local state. */
internal val LocalContinueReadingCollapse = staticCompositionLocalOf<ContinueReadingCollapse?> { null }

@Composable
internal fun rememberContinueReadingCollapsed(): MutableState<Boolean> {
    val session = LocalContinueReadingCollapse.current
    val local = rememberSaveable { mutableStateOf(false) }
    return session?.collapsed ?: local
}
