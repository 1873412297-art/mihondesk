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
import java.util.concurrent.atomic.AtomicBoolean

internal data class LoadedDesktopTile(
    val tile: WeightedTileCache.LoadedTile,
    val metadata: ImageMetadata,
)

/** Compose-facing content handle backed by the same coordinator used by its reader session. */
class DesktopReaderContent internal constructor(
    private val pipeline: DesktopReaderContentPipeline,
    internal val bridge: ComposeTileBridge,
    val pageSizes: IntrinsicPageSizeCache,
    private val animationCoordinator: AnimationCoordinator,
    internal val frameCache: BridgeFrameCache = BridgeFrameCache(),
) : AnimationVisibilityReporter {
    val selectedAnimationFrame: StateFlow<FrameId?> = animationCoordinator.selectedFrame

    fun startAnimation(pageId: PageId, metadata: ImageMetadata) {
        if (!metadata.isAnimated) return
        animationCoordinator.start(
            pageId,
            AnimationProbe(metadata.frameCount, metadata.frameDurationsMillis),
        )
    }

    fun stopAnimation(pageId: PageId) {
        if (selectedAnimationFrame.value?.pageId == pageId) {
            animationCoordinator.cancelForPageOrChapterChange()
        }
    }

    override fun setContentVisible(visible: Boolean) {
        animationCoordinator.setContentVisible(visible)
    }

    override fun setForeground(foreground: Boolean) {
        animationCoordinator.setForeground(foreground)
    }

    suspend fun loadAnimatedFrame(frameId: FrameId): ReaderAnimatedFrame {
        val loaded = pipeline.loadTile(frameId.pageId, frameId.frameIndex)
        val lease = if (loaded.tile.resident) null else AutoCloseable { loaded.tile.tile.close() }
        return ReaderAnimatedFrame(loaded.tile.tile.key, loaded.tile.tile.image, lease)
    }

    fun tryPeekCachedFrame(pageId: PageId, cropBorders: Boolean = false): DesktopReaderPageFrame? {
        val cached = frameCache.get(pageId, cropBorders) ?: return null
        val tile = bridge.tryAcquireSync(cached.key) ?: return null
        return DesktopReaderPageFrame(tile, cached.metadata)
    }

    suspend fun loadFrame(
        pageId: PageId,
        frameIndex: Int,
        cropBorders: Boolean = false,
    ): DesktopReaderPageFrame = withContext(Dispatchers.IO) {
        val loaded = pipeline.loadTile(pageId, frameIndex)
        try {
            val prepared = prepareDisplayFrame(loaded, cropBorders)
            pageSizes.record(pageId, prepared.metadata)
            if (frameIndex == 0) {
                frameCache.put(pageId, cropBorders, prepared.bridgeKey, prepared.metadata)
            }
            DesktopReaderPageFrame(bridge.acquire(prepared.bridgeKey, prepared.image), prepared.metadata)
        } finally {
            if (!loaded.tile.resident) loaded.tile.tile.close()
        }
    }

    suspend fun loadRegionTiles(
        pageId: PageId,
        visibleBounds: IntRect,
        sampleSize: Int,
    ): DesktopReaderTileSet = withContext(Dispatchers.IO) {
        val loaded = pipeline.loadRegionTiles(pageId, visibleBounds, sampleSize)
        val bridged = ArrayList<DesktopReaderTile>(loaded.size)
        try {
            loaded.forEach { item ->
                bridged += DesktopReaderTile(
                    bounds = item.tile.tile.key.bounds,
                    tile = bridge.acquire(item.tile.tile.key, item.tile.tile.image),
                )
            }
            DesktopReaderTileSet(bridged)
        } catch (failure: Throwable) {
            bridged.forEach { it.close() }
            throw failure
        } finally {
            loaded.filterNot { it.tile.resident }.forEach { it.tile.tile.close() }
        }
    }

    fun releaseRegionTiles(pageId: PageId) {
        pipeline.releaseRegionTiles(pageId)
    }
}

data class DesktopReaderPageFrame(
    val tile: ComposeTileBridge.BridgeTile,
    val metadata: ImageMetadata,
)

internal data class CachedFrameEntry(
    val key: TileKey,
    val metadata: ImageMetadata,
)

class BridgeFrameCache(private val maxEntries: Int = 64) {
    private val lock = Any()
    private val entries = object : LinkedHashMap<Pair<PageId, Boolean>, CachedFrameEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Pair<PageId, Boolean>, CachedFrameEntry>?,
        ): Boolean = size > maxEntries
    }

    internal fun get(pageId: PageId, cropBorders: Boolean): CachedFrameEntry? = synchronized(lock) {
        entries[pageId to cropBorders]
    }

    internal fun put(pageId: PageId, cropBorders: Boolean, key: TileKey, metadata: ImageMetadata) {
        synchronized(lock) {
            entries[pageId to cropBorders] = CachedFrameEntry(key, metadata)
        }
    }

    internal fun invalidatePage(pageId: PageId) {
        synchronized(lock) {
            entries.remove(pageId to false)
            entries.remove(pageId to true)
        }
    }

    internal fun clear() {
        synchronized(lock) { entries.clear() }
    }
}

internal data class PreparedDisplayFrame(
    val image: java.awt.image.BufferedImage,
    val bridgeKey: TileKey,
    val metadata: ImageMetadata,
)

internal fun prepareDisplayFrame(
    loaded: LoadedDesktopTile,
    cropBorders: Boolean,
): PreparedDisplayFrame {
    val sourceImage = loaded.tile.tile.image
    val imageToBridge = if (cropBorders) SmartBorderCropper.crop(sourceImage) else sourceImage
    val wasCropped = imageToBridge.width != sourceImage.width || imageToBridge.height != sourceImage.height
    val sourceKey = loaded.tile.tile.key
    val bridgeKey = if (wasCropped) {
        sourceKey.copy(bounds = IntRect(1, 1, loaded.metadata.width, loaded.metadata.height))
    } else {
        sourceKey
    }
    val displayMetadata = if (wasCropped) {
        loaded.metadata.copy(
            width = Math.multiplyExact(imageToBridge.width, sourceKey.sampleSize),
            height = Math.multiplyExact(imageToBridge.height, sourceKey.sampleSize),
        )
    } else {
        loaded.metadata
    }
    return PreparedDisplayFrame(imageToBridge, bridgeKey, displayMetadata)
}

data class DesktopReaderTile(
    val bounds: IntRect,
    val tile: ComposeTileBridge.BridgeTile,
) : AutoCloseable {
    override fun close() = tile.close()
}

class DesktopReaderTileSet(
    val tiles: List<DesktopReaderTile>,
) : AutoCloseable {
    override fun close() = tiles.forEach { it.close() }
}

data class DesktopReaderHandle(
    val session: mihon.reader.session.ReaderSession,
    val content: DesktopReaderContent,
)
