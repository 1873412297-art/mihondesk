package mihon.desktop.ui.browse

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mihon.desktop.logging.DesktopLogger
import mihon.extension.ipc.decodeFilterList
import mihon.extension.ipc.encodeFilterList
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.FilterList
import mihon.extension.source.model.SManga
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

@Serializable
internal data class PersistedBrowseSourceStoreData(
    val version: Int = 1,
    val sessions: List<PersistedSourceSession> = emptyList(),
)

@Serializable
internal data class PersistedSourceSession(
    val sourceId: Long,
    val mode: String,
    val query: String = "",
    val page: Int = 1,
    val hasNextPage: Boolean = false,
    val mangas: List<SManga> = emptyList(),
    val filterListJson: String? = null,
    val requestMode: String? = null,
    val requestPage: Int = 1,
    val requestQuery: String = "",
    val requestFiltersJson: String? = null,
    val requestAppend: Boolean = false,
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0,
    val updatedAtMillis: Long = 0L,
)

class BrowseSourceSessionStore(
    private val file: Path,
    private val maxSources: Int = 20,
    private val maxMangasPerSource: Int = 2_000,
    private val debounceMillis: Long = 500L,
) : AutoCloseable {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val writer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "mihon-browse-session-writer").apply { isDaemon = true }
    }

    private val entries = LinkedHashMap<Long, PersistedSourceSession>(16, 0.75f, true)
    private var loaded = false
    private var dirty = false
    private var closed = false
    private var pendingWrite: ScheduledFuture<*>? = null

    @Synchronized
    internal fun load(sourceId: Long): PersistedSourceSession? {
        ensureLoadedLocked()
        return entries[sourceId]
    }

    @Synchronized
    internal fun stage(snapshot: BrowseSourceSnapshot, scrollIndex: Int, scrollOffset: Int) {
        if (closed) return
        val ui = snapshot.uiState
        if (snapshot.needsReload || ui.mangas.isEmpty()) return
        ensureLoadedLocked()
        val entry = snapshot.toPersistedSession(
            scrollIndex = scrollIndex,
            scrollOffset = scrollOffset,
            maxMangas = maxMangasPerSource,
        )
        entries[ui.source.id] = entry
        trimToMaxSourcesLocked()
        dirty = true
        scheduleDebouncedFlushLocked()
    }

    @Synchronized
    internal fun remove(sourceId: Long) {
        if (closed) return
        ensureLoadedLocked()
        if (entries.remove(sourceId) != null) {
            dirty = true
            scheduleDebouncedFlushLocked()
        }
    }

    @Synchronized
    fun flushAsync() {
        if (closed || !dirty) return
        pendingWrite?.cancel(false)
        pendingWrite = writer.schedule(::flush, 0L, TimeUnit.MILLISECONDS)
    }

    fun flush() {
        val payload = synchronized(this) {
            pendingWrite?.cancel(false)
            pendingWrite = null
            if (!dirty) return
            dirty = false
            PersistedBrowseSourceStoreData(sessions = entries.values.toList())
        }
        try {
            writePayload(payload)
        } catch (error: IOException) {
            DesktopLogger.warn(TAG, "Failed to persist browse source sessions to $file", error)
        } catch (error: RuntimeException) {
            DesktopLogger.warn(TAG, "Unexpected failure persisting browse source sessions to $file", error)
        }
    }

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            pendingWrite?.cancel(false)
            pendingWrite = null
        }
        flush()
        writer.shutdownNow()
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        if (!Files.exists(file)) return
        try {
            val raw = Files.readString(file)
            if (raw.isBlank()) return
            val decoded = json.decodeFromString<PersistedBrowseSourceStoreData>(raw)
            decoded.sessions.forEach { session ->
                if (session.mangas.isNotEmpty()) {
                    entries[session.sourceId] = session
                }
            }
            trimToMaxSourcesLocked()
        } catch (error: IOException) {
            DesktopLogger.warn(TAG, "Failed to read browse source sessions from $file", error)
        } catch (error: Exception) {
            DesktopLogger.warn(TAG, "Ignoring corrupt browse source sessions in $file", error)
        }
    }

    private fun trimToMaxSourcesLocked() {
        val iterator = entries.entries.iterator()
        while (entries.size > maxSources && iterator.hasNext()) {
            iterator.next()
            iterator.remove()
        }
    }

    private fun scheduleDebouncedFlushLocked() {
        pendingWrite?.cancel(false)
        pendingWrite = writer.schedule(::flush, debounceMillis, TimeUnit.MILLISECONDS)
    }

    private fun writePayload(payload: PersistedBrowseSourceStoreData) {
        Files.createDirectories(file.parent)
        val temporary = file.resolveSibling("${file.fileName}.tmp")
        Files.writeString(temporary, json.encodeToString(payload))
        try {
            Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, file, REPLACE_EXISTING)
        }
    }

    private companion object {
        private const val TAG = "BrowseSourceSessionStore"
    }
}

private fun BrowseSourceSnapshot.toPersistedSession(
    scrollIndex: Int,
    scrollOffset: Int,
    maxMangas: Int,
): PersistedSourceSession {
    val ui = uiState
    val cappedMangas = if (ui.mangas.size > maxMangas) ui.mangas.take(maxMangas) else ui.mangas
    val clampedIndex = scrollIndex.coerceIn(0, (cappedMangas.size - 1).coerceAtLeast(0))
    val req = lastRequest
    return PersistedSourceSession(
        sourceId = ui.source.id,
        mode = ui.mode.name,
        query = ui.query,
        page = ui.page.coerceAtLeast(1),
        hasNextPage = ui.hasNextPage,
        mangas = cappedMangas,
        filterListJson = ui.filterList.takeIf { it.isNotEmpty() }?.let(::encodeFilterList),
        requestMode = req?.mode?.name,
        requestPage = req?.page ?: ui.page.coerceAtLeast(1),
        requestQuery = req?.query ?: ui.query,
        requestFiltersJson = req?.filters?.takeIf { it.isNotEmpty() }?.let(::encodeFilterList),
        requestAppend = req?.append ?: false,
        scrollIndex = clampedIndex,
        scrollOffset = scrollOffset.coerceAtLeast(0),
        updatedAtMillis = System.currentTimeMillis(),
    )
}

internal fun PersistedSourceSession.toBrowseSourceSnapshot(source: SourceDescriptor): BrowseSourceSnapshot {
    val listingMode = SourceListingMode.entries.firstOrNull { it.name == mode } ?: SourceListingMode.Popular
    val decodedUiFilters = decodeFilterList(filterListJson)
    val decodedRequestFilters = decodeFilterList(requestFiltersJson)
    val reqMode = requestMode?.let { name ->
        SourceListingMode.entries.firstOrNull { it.name == name }
    } ?: listingMode
    val restoredRequest = SourcePageRequest(
        mode = reqMode,
        page = requestPage.coerceAtLeast(1),
        query = requestQuery,
        filters = decodedRequestFilters,
        append = requestAppend,
    )
    return BrowseSourceSnapshot(
        uiState = BrowseSourceUiState(
            source = source,
            mode = listingMode,
            query = query,
            page = page.coerceAtLeast(1),
            hasNextPage = hasNextPage,
            mangas = mangas,
            filterList = decodedUiFilters,
        ),
        lastRequest = restoredRequest,
        needsReload = false,
        restoredFromDisk = true,
        persistedRequestFiltersJson = requestFiltersJson,
    )
}
