package mihon.desktop.reader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.ui.reader.ComposeTileBridge
import mihon.desktop.ui.reader.IntrinsicPageSizeCache
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.prefetch.PageLoadPriority
import mihon.reader.session.ReaderContentPosition

/**
 * Pre-warms [ComposeTileBridge] ImageBitmaps for adjacent pages off the UI thread so frame 0
 * of a page turn has the incoming page ready in memory without blocking composition or draw.
 */
internal class BridgeWarmupScheduler(
    private val scope: CoroutineScope,
    private val bridge: ComposeTileBridge,
    private val frameCache: BridgeFrameCache,
    private val pageSizes: IntrinsicPageSizeCache? = null,
    private val cropBorders: () -> Boolean = { false },
    private val loadTile: suspend (PageId, Int) -> LoadedDesktopTile,
) {
    private val lock = Any()
    private var warmupJob: Job? = null

    fun schedule(pages: List<PageDescriptor>, position: ReaderContentPosition) {
        val targets = adjacentPageIds(pages, position)
        if (targets.isEmpty()) {
            cancel()
            return
        }
        val previous = synchronized(lock) {
            val current = warmupJob
            warmupJob = scope.launch(Dispatchers.IO + PageLoadPriority { false }) {
                warmPages(targets)
            }
            current
        }
        previous?.cancel()
    }

    fun invalidatePage(pageId: PageId) {
        frameCache.invalidatePage(pageId)
        bridge.invalidatePage(pageId)
    }

    fun cancel() {
        val job = synchronized(lock) {
            val current = warmupJob
            warmupJob = null
            current
        }
        job?.cancel()
    }

    private suspend fun warmPages(targets: List<PageId>) {
        yield()
        val crop = cropBorders()
        for (pageId in targets) {
            currentCoroutineContext().ensureActive()
            val cached = frameCache.get(pageId, crop)?.let { bridge.tryAcquireSync(it.key) }
            if (cached != null) {
                cached.close()
                continue
            }
            warmSinglePage(pageId, crop)
        }
    }

    private suspend fun warmSinglePage(pageId: PageId, crop: Boolean) {
        try {
            val loaded = loadTile(pageId, 0)
            try {
                val prepared = prepareDisplayFrame(loaded, crop)
                pageSizes?.record(pageId, prepared.metadata)
                bridge.warm(prepared.bridgeKey, prepared.image)
                frameCache.put(pageId, crop, prepared.bridgeKey, prepared.metadata)
            } finally {
                if (!loaded.tile.resident) loaded.tile.tile.close()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DesktopLogger.debug("Reader", "Bridge warmup skipped for ${pageId.entryName}", error)
        }
    }

    private fun adjacentPageIds(
        pages: List<PageDescriptor>,
        position: ReaderContentPosition,
    ): List<PageId> {
        if (pages.isEmpty()) return emptyList()
        val visible = position.visiblePages.toSet()
        val offsets = intArrayOf(1, 2, -1, -2)
        val result = ArrayList<PageId>(offsets.size)
        for (offset in offsets) {
            val index = position.selectedIndex + offset
            if (index !in pages.indices) continue
            val pageId = pages[index].id
            if (pageId !in visible && pageId !in result) {
                result += pageId
            }
        }
        return result
    }
}
