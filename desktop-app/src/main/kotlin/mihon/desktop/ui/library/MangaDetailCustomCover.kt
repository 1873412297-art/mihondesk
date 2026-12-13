package mihon.desktop.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.desktop.image.CustomCoverManager

/**
 * Whether [mangaId] has a custom cover, checked on the IO dispatcher instead of during composition:
 * the first detail frame never waits on a filesystem lookup. Only the cover dialog/menu read it.
 */
@Composable
internal fun rememberHasCustomCover(manager: CustomCoverManager?, mangaId: Long, refreshKey: Int): Boolean {
    val state = produceState(initialValue = false, manager, mangaId, refreshKey) {
        value = manager != null && withContext(Dispatchers.IO) { manager.hasCustomCover(mangaId) }
    }
    return state.value
}
