package mihon.desktop.ui.browse

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import mihon.desktop.extension.ExtensionStoreItem
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.SManga

/** Lets code outside Browse (the Ctrl+K palette) open a source manga inside the Browse tab. */
class BrowseRequests {
    var navigationState by mutableStateOf<BrowseNavigationState>(BrowseNavigationState.Home)
    private val _pending = MutableStateFlow<BrowseNavigationState?>(null)
    val pending: StateFlow<BrowseNavigationState?> = _pending.asStateFlow()

    private var nextSourceSessionToken = 1L
    private val sourceSessions = LinkedHashMap<Long, BrowseSourceSession>(16, 0.75f, true)
    private val activeSourceSessionTokens = HashMap<Long, Long>()

    fun openManga(source: SourceDescriptor, manga: SManga) {
        _pending.value = BrowseNavigationState.MangaDetail(source, manga)
    }

    internal fun openOrResumeSourceSession(sourceId: Long): BrowseSourceSession =
        openOrResumeSourceSession(
            source = SourceDescriptor(id = sourceId, name = "", lang = "", className = ""),
        )

    internal fun openOrResumeSourceSession(
        source: SourceDescriptor,
        requestedMode: SourceListingMode = SourceListingMode.Popular,
        explicitModeSelection: Boolean = false,
        store: BrowseSourceSessionStore? = null,
    ): BrowseSourceSession {
        val existing = sourceSessions[source.id]?.takeIf { it.token == activeSourceSessionTokens[source.id] }
            ?: store?.load(source.id)?.let { persisted ->
                val token = nextSourceSessionToken++
                val snapshot = persisted.toBrowseSourceSnapshot(source)
                BrowseSourceSession(
                    token = token,
                    sourceId = source.id,
                    snapshot = snapshot,
                    scrollIndex = persisted.scrollIndex.coerceIn(
                        0,
                        (snapshot.uiState.mangas.size - 1).coerceAtLeast(0),
                    ),
                    scrollOffset = persisted.scrollOffset.coerceAtLeast(0),
                )
            }
        val existingMode = existing?.snapshot?.uiState?.mode
        if (existing != null && (!explicitModeSelection || existingMode == requestedMode)) {
            activeSourceSessionTokens[source.id] = existing.token
            sourceSessions[source.id] = existing
            trimSourceSessions()
            return existing
        }
        val token = nextSourceSessionToken++
        activeSourceSessionTokens[source.id] = token
        return BrowseSourceSession(token = token, sourceId = source.id).also { created ->
            sourceSessions[source.id] = created
            trimSourceSessions()
        }
    }

    internal fun updateSourceSession(
        token: Long,
        snapshot: BrowseSourceSnapshot,
        scrollIndex: Int,
        scrollOffset: Int,
        store: BrowseSourceSessionStore? = null,
    ) {
        val sourceId = snapshot.uiState.source.id
        if (activeSourceSessionTokens[sourceId] != token) return
        sourceSessions[sourceId] = BrowseSourceSession(
            token = token,
            sourceId = sourceId,
            snapshot = snapshot,
            scrollIndex = scrollIndex,
            scrollOffset = scrollOffset,
        )
        trimSourceSessions()
        store?.stage(snapshot, scrollIndex, scrollOffset)
    }

    internal fun clearSourceSession(sourceId: Long? = null) {
        if (sourceId == null) {
            activeSourceSessionTokens.clear()
            sourceSessions.clear()
        } else {
            activeSourceSessionTokens.remove(sourceId)
            sourceSessions.remove(sourceId)
        }
    }

    internal fun peekSourceSession(sourceId: Long): BrowseSourceSession? =
        sourceSessions[sourceId]?.takeIf { it.token == activeSourceSessionTokens[sourceId] }

    private fun trimSourceSessions() {
        val iterator = sourceSessions.entries.iterator()
        while (sourceSessions.size > MAX_CACHED_SOURCE_SESSIONS && iterator.hasNext()) {
            val evicted = iterator.next().key
            iterator.remove()
            activeSourceSessionTokens.remove(evicted)
        }
    }

    private companion object {
        private const val MAX_CACHED_SOURCE_SESSIONS = 20
    }

    private val _pendingInstall = MutableStateFlow<ExtensionStoreItem?>(null)
    val pendingInstall: StateFlow<ExtensionStoreItem?> = _pendingInstall.asStateFlow()
    private val _pendingMigration = MutableStateFlow<SourceWithMangaCount?>(null)
    val pendingMigration: StateFlow<SourceWithMangaCount?> = _pendingMigration.asStateFlow()

    /** Installs a repo extension after the user clicked "install extension" in the activity center. */
    fun installExtension(item: ExtensionStoreItem) {
        _pendingInstall.value = item
    }

    fun openMigration(source: SourceWithMangaCount) {
        _pendingMigration.value = source
    }

    fun consumeInstall() {
        _pendingInstall.value = null
    }

    fun consumeMigration() {
        _pendingMigration.value = null
    }

    fun consume() {
        _pending.value = null
    }
}
