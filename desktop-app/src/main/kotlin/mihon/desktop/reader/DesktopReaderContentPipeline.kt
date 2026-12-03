package mihon.desktop.reader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import mihon.desktop.extension.OnlineChapterSource
import mihon.desktop.ui.reader.AnimationVisibilityReporter
import mihon.desktop.ui.reader.ComposeTileBridge
import mihon.desktop.ui.reader.IntrinsicPageSizeCache
import mihon.desktop.ui.reader.ReaderAnimatedFrame
import mihon.desktop.ui.reader.SmartBorderCropper
import mihon.reader.cache.CacheMetrics
import mihon.reader.cache.WeightedTileCache
import mihon.reader.image.ImageMetadata
import mihon.reader.image.IntRect
import mihon.reader.image.PageDecoder
import mihon.reader.image.TileKey
import mihon.reader.image.TilePlanner
import mihon.reader.model.FrameId
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReadingMode
import mihon.reader.prefetch.NavigationDirection
import mihon.reader.prefetch.PageLoadCoordinator
import mihon.reader.prefetch.PageLoadPriority
import mihon.reader.prefetch.PrefetchPolicy
import mihon.reader.session.AdjacentChapterWarmup
import mihon.reader.session.AnimationCoordinator
import mihon.reader.session.AnimationProbe
import mihon.reader.session.ReaderContentPipeline
import mihon.reader.session.ReaderContentPosition
import mihon.reader.source.ChapterSource
import mihon.reader.source.ChapterSourceFactory
import mihon.reader.source.usePageInput
import java.util.concurrent.atomic.AtomicBoolean

/** The session-owned production bridge from reader state to bounded decode/cache coordination. */
class DesktopReaderContentPipeline(
    private val decoder: PageDecoder,
    private val cache: WeightedTileCache,
    private val scope: CoroutineScope,
    private val sourceFactory: ChapterSourceFactory,
    private val maxFullPagePixels: Long = DEFAULT_MAX_FULL_PAGE_PIXELS,
    private val preloadPages: () -> Int = { PrefetchPolicy.AHEAD_PAGES },
    private val mangaCache: MangaOnlineCache? = null,
    bridge: ComposeTileBridge? = null,
    frameCache: BridgeFrameCache? = null,
    pageSizes: IntrinsicPageSizeCache? = null,
    cropBorders: () -> Boolean = { false },
) : ReaderContentPipeline {
    private val lock = Any()
    private val bridgeWarmup: BridgeWarmupScheduler? = if (bridge != null && frameCache != null) {
        BridgeWarmupScheduler(scope, bridge, frameCache, pageSizes, cropBorders, ::loadTile)
    } else {
        null
    }
    private var coordinator: PageLoadCoordinator? = null
    private var warmupRequest: AdjacentChapterWarmup? = null
    private var warmupJob: Job? = null
    private val drainingWarmups = ArrayDeque<Job>()
    private var extendedPrefetchJob: Job? = null
    private var chapterSource: ChapterSource? = null
    private var chapterPages: List<PageDescriptor> = emptyList()
    private val preloadFailures = HashSet<PageId>()
    private val closed = AtomicBoolean(false)

    override suspend fun open(source: ChapterSource): List<PageDescriptor> {
        check(!closed.get()) { "reader content pipeline is closed" }
        // The shared cache outlives one coordinator. Evict the old chapter unless this is a reopen
        // of the same unchanged asset (retry), where its decoded tiles are still valid.
        val previousAsset = synchronized(lock) { chapterSource?.asset }
        if (previousAsset != null) {
            val sameAsset = previousAsset.chapterId == source.asset.chapterId &&
                previousAsset.sizeBytes == source.asset.sizeBytes &&
                previousAsset.modifiedAt == source.asset.modifiedAt
            if (!sameAsset) cache.invalidateChapter(previousAsset.chapterId.toString())
        }
        closeChapter()
        val next = newCoordinator()
        synchronized(lock) { coordinator = next }
        return try {
            val opened = next.openChapter(source)
            synchronized(lock) {
                chapterPages = opened
                chapterSource = source
                preloadFailures.clear()
            }
            // Neighbor bytes are owned by the manga cache, which outlives this chapter.
            mangaCache?.chapterOpened(source.asset.chapterId)
            opened
        } catch (failure: Throwable) {
            synchronized(lock) { if (coordinator === next) coordinator = null }
            next.close()
            throw failure
        }
    }

    override fun updatePosition(position: ReaderContentPosition) {
        val active = activeCoordinator()
        if (position.foreground && position.contentVisible) {
            active.updatePosition(
                selectedIndex = position.selectedIndex,
                visiblePages = position.visiblePages,
                mode = position.mode,
                direction = position.direction,
            )
            val requested = DesktopPreloadPolicy.clamp(preloadPages())
            if (requested == PrefetchPolicy.AHEAD_PAGES) {
                // Native coordinator path: keep its proven prefetch cancellation semantics.
                cancelExtendedPrefetch()
            } else {
                // The core window is hardcoded, so a custom window is scheduled here instead:
                // drop the coordinator's native prefetch and run ours for the requested size.
                active.cancelPrefetch()
                scheduleExtendedPrefetch(active, position, requested)
            }
            bridgeWarmup?.schedule(synchronized(lock) { chapterPages }, position)
        } else {
            active.cancelPrefetch()
            cancelExtendedPrefetch()
            bridgeWarmup?.cancel()
        }
    }

    override suspend fun loadVisible(pageId: PageId): AutoCloseable? {
        val loaded = loadTile(pageId, frameIndex = 0)
        return if (loaded.tile.resident) null else AutoCloseable { loaded.tile.tile.close() }
    }

    override suspend fun retry(pageId: PageId): AutoCloseable? {
        bridgeWarmup?.invalidatePage(pageId)
        val loaded = activeCoordinator().retry(pageId)
        return if (loaded.resident) null else AutoCloseable { loaded.tile.close() }
    }

    override fun metrics(): CacheMetrics = cache.metrics

    override fun warmAdjacent(request: AdjacentChapterWarmup?) {
        if (closed.get()) return
        val prior = synchronized(lock) {
            if (warmupRequest == request) return
            warmupRequest = request
            val old = warmupJob
            warmupJob = request?.let { target ->
                // Background priority so the page on screen still takes the last host slot.
                scope.launch(PageLoadPriority { false }) { runWarmup(target) }
            }
            if (old != null) drainingWarmups.addLast(old)
            old
        }
        prior?.cancel()
    }

    override fun closeChapter() {
        val (active, warm) = synchronized(lock) {
            val oldCoordinator = coordinator
            coordinator = null
            val oldWarmup = warmupJob
            warmupJob = null
            warmupRequest = null
            if (oldWarmup != null) drainingWarmups.addLast(oldWarmup)
            chapterPages = emptyList()
            chapterSource = null
            preloadFailures.clear()
            oldCoordinator to oldWarmup
        }
        cancelExtendedPrefetch()
        bridgeWarmup?.cancel()
        warm?.cancel()
        active?.close()
    }

    override suspend fun awaitBackgroundRelease() {
        while (true) {
            val next = synchronized(lock) { drainingWarmups.removeFirstOrNull() } ?: return
            next.join()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        closeChapter()
    }

    internal suspend fun loadTile(pageId: PageId, frameIndex: Int): LoadedDesktopTile {
        val active = activeCoordinator()
        val loaded = active.loadVisible(pageId, frameIndex)
        val metadata = requireNotNull(active.loadedMetadata(pageId)) { "loaded page metadata is missing" }
        return LoadedDesktopTile(loaded, metadata)
    }

    internal suspend fun loadRegionTiles(
        pageId: PageId,
        visibleBounds: IntRect,
        sampleSize: Int,
    ): List<LoadedDesktopTile> {
        val active = activeCoordinator()
        val metadata = requireNotNull(active.loadedMetadata(pageId)) { "loaded page metadata is missing" }
        val requests = TilePlanner.plan(
            pageId = pageId,
            frameId = null,
            imageWidth = metadata.width,
            imageHeight = metadata.height,
            visible = visibleBounds,
            sampleSize = sampleSize,
        )
        active.retainVisibleRegions(pageId, requests.mapTo(HashSet()) { it.key })
        val loaded = ArrayList<LoadedDesktopTile>(requests.size)
        try {
            requests.forEach { request ->
                loaded += LoadedDesktopTile(
                    active.loadRegion(pageId, request.key.bounds, sampleSize = request.key.sampleSize),
                    metadata,
                )
            }
            return loaded
        } catch (failure: Throwable) {
            loaded.filterNot { it.tile.resident }.forEach { it.tile.tile.close() }
            throw failure
        }
    }

    internal fun releaseRegionTiles(pageId: PageId) {
        val active = synchronized(lock) { coordinator } ?: return
        runCatching { active.retainVisibleRegions(pageId, emptySet()) }
            .onFailure { mihon.desktop.logging.DesktopLogger.debug("Reader", "Failed to release region tiles", it) }
    }

    internal suspend fun loadAnimationLease(frameId: FrameId): AutoCloseable? {
        val loaded = loadTile(frameId.pageId, frameId.frameIndex).tile
        return if (loaded.resident) null else AutoCloseable { loaded.tile.close() }
    }

    private fun activeCoordinator(): PageLoadCoordinator = synchronized(lock) {
        check(!closed.get()) { "reader content pipeline is closed" }
        checkNotNull(coordinator) { "reader content pipeline has no open chapter" }
    }

    private fun cancelExtendedPrefetch() {
        val job = synchronized(lock) {
            val current = extendedPrefetchJob
            extendedPrefetchJob = null
            current
        }
        job?.cancel()
    }

    /**
     * Launches a background prefetch for the user-configured window. Runs only when the
     * requested size differs from the core default; the coordinator's native prefetch is
     * cancelled first so the two windows never double-load. Jobs are superseded per position
     * update and share the chapter source and tile cache with visible loads, so identical
     * [TileKey]s single-flight instead of decoding twice.
     */
    private fun scheduleExtendedPrefetch(
        coordinator: PageLoadCoordinator,
        position: ReaderContentPosition,
        aheadPages: Int,
    ) {
        val snapshot = synchronized(lock) {
            val pages = chapterPages
            if (pages.isEmpty()) null else pages to chapterSource
        } ?: return
        val pages = snapshot.first
        val source = snapshot.second ?: return
        val visibleSet = position.visiblePages.toSet()
        val wanted = DesktopPreloadPolicy.plan(
            pageCount = pages.size,
            selectedIndex = position.selectedIndex,
            mode = position.mode,
            direction = position.direction,
            aheadPages = aheadPages,
        )
            .map { pages[it].id }
            .filter { it !in visibleSet }
        if (wanted.isEmpty()) {
            cancelExtendedPrefetch()
            return
        }
        val previous = synchronized(lock) {
            val current = extendedPrefetchJob
            extendedPrefetchJob = scope.launch(PageLoadPriority { false }) {
                runExtendedPrefetch(coordinator, source, wanted)
            }
            current
        }
        previous?.cancel()
    }

    private suspend fun runExtendedPrefetch(
        coordinator: PageLoadCoordinator,
        source: ChapterSource,
        pageIds: List<PageId>,
    ) {
        // Let visible demand queued behind this job register first, mirroring the core prefetch.
        yield()
        for (pageId in pageIds) {
            currentCoroutineContext().ensureActive()
            val alreadyFailed = synchronized(lock) { pageId in preloadFailures }
            if (alreadyFailed) continue
            val metadata = coordinator.loadedMetadata(pageId) ?: probeMetadata(source, pageId)
            if (metadata == null) {
                synchronized(lock) { preloadFailures += pageId }
                continue
            }
            val key = extendedFullPageKey(pageId, metadata)
            val loaded = try {
                cache.getOrLoad(key) {
                    decoder.decodePrefetchedPage(source, pageId, metadata, key)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mihon.desktop.logging.DesktopLogger.warn("Reader", "Page preload failed for ${pageId.entryName}", error)
                synchronized(lock) { preloadFailures += pageId }
                continue
            }
            if (!loaded.resident) loaded.tile.close()
        }
    }

    private suspend fun probeMetadata(source: ChapterSource, pageId: PageId): ImageMetadata? = try {
        source.usePageInput(pageId) { decoder.probe(it) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun extendedFullPageKey(pageId: PageId, meta: ImageMetadata): TileKey =
        mihon.reader.image.fullPageTileKey(pageId, FrameId(pageId, 0), meta, maxFullPagePixels)

    private fun newCoordinator() = PageLoadCoordinator(
        decoder = decoder,
        cache = cache,
        scope = scope,
        maxFullPagePixels = maxFullPagePixels,
    )

    private suspend fun runWarmup(request: AdjacentChapterWarmup) {
        val source = try {
            sourceFactory.create(request.asset)
        } catch (_: Exception) {
            return
        }
        try {
            if (request.preloadFirstUnit) {
                val warmer = newCoordinator()
                try {
                    val pages = warmer.openChapter(source)
                    val count = request.preloadCount.coerceAtLeast(1)
                    val targets = if (request.fromEnd) pages.takeLast(count).asReversed() else pages.take(count)
                    for (page in targets) {
                        currentCoroutineContext().ensureActive()
                        // Online bytes are downloaded by the manga cache. Decoding here would be
                        // cancelled on the chapter change and would have to start over.
                        if (source is OnlineChapterSource && !source.isImageCached(page.id)) continue
                        warmer.loadVisible(page.id)
                    }
                } finally {
                    warmer.close()
                }
            } else {
                source.pages()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Adjacent warmup is opportunistic and must never fail the current visible page.
        } finally {
            source.close()
        }
    }

    companion object {
        const val DEFAULT_MAX_FULL_PAGE_PIXELS = 4L * 1024L * 1024L
    }
}
