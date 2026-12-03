package mihon.desktop.reader

import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mihon.desktop.ui.reader.ComposeTileBridge
import mihon.desktop.ui.reader.IntrinsicPageSizeCache
import mihon.reader.cache.WeightedTileCache
import mihon.reader.image.ImageIoPageDecoder
import mihon.reader.memory.BoundedReaderMemoryBudget
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReadingMode
import mihon.reader.prefetch.NavigationDirection
import mihon.reader.session.AnimationCoordinator
import mihon.reader.session.ReaderContentPosition
import mihon.reader.source.BoundedPageInput
import mihon.reader.source.ChapterSource
import mihon.reader.source.ChapterSourceFactory
import mihon.reader.source.ReaderChapterAsset
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import javax.imageio.ImageIO

@OptIn(ExperimentalCoroutinesApi::class)
class BridgeWarmupTest {

    @Test
    fun `updatePosition pre-warms adjacent pages for synchronous frame peek`() = runBlocking {
        val source = InMemoryChapterSource(asset(1), pageCount = 5)
        val cache = WeightedTileCache(8L * 1024L * 1024L)
        val budget = BoundedReaderMemoryBudget(8L * 1024L * 1024L) { cache.relievePressure() }
        val bridge = ComposeTileBridge(unpinnedCapacityBytes = 8L * 1024L * 1024L)
        val frameCache = BridgeFrameCache()
        val pageSizes = IntrinsicPageSizeCache()
        val pipeline = DesktopReaderContentPipeline(
            decoder = ImageIoPageDecoder(budget),
            cache = cache,
            scope = this,
            sourceFactory = ChapterSourceFactory { error("no adjacent chapter expected") },
            bridge = bridge,
            frameCache = frameCache,
            pageSizes = pageSizes,
        )
        val animation = AnimationCoordinator(this, loadFrame = { null })
        val content = DesktopReaderContent(pipeline, bridge, pageSizes, animation, frameCache)

        pipeline.open(source)
        pipeline.updatePosition(
            ReaderContentPosition(
                selectedIndex = 2,
                visiblePages = listOf(source.pages[2].id),
                mode = ReadingMode.SINGLE_LTR,
                direction = NavigationDirection.FORWARD,
                foreground = true,
                contentVisible = true,
            ),
        )

        withTimeout(5_000) {
            while (
                content.tryPeekCachedFrame(source.pages[3].id)?.also { it.tile.close() } == null ||
                content.tryPeekCachedFrame(source.pages[1].id)?.also { it.tile.close() } == null
            ) {
                delay(15)
            }
        }

        val nextFrame = content.tryPeekCachedFrame(source.pages[3].id).shouldNotBeNull()
        val prevFrame = content.tryPeekCachedFrame(source.pages[1].id).shouldNotBeNull()
        nextFrame.metadata.width shouldBe 4
        prevFrame.metadata.height shouldBe 4
        nextFrame.tile.close()
        prevFrame.tile.close()

        animation.close()
        pipeline.close()
        bridge.close()
        budget.close()
        cache.close()
    }

    private fun asset(chapterId: Long) = ReaderChapterAsset(
        mangaId = 1,
        chapterId = chapterId,
        mangaTitle = "manga",
        chapterName = "chapter-$chapterId",
        storageRoot = Path.of("."),
        relativePath = Path.of("chapter-$chapterId"),
        assetKind = "directory",
        sizeBytes = 1,
        modifiedAt = 1,
        lastPageRead = 0,
        read = false,
    )

    private class InMemoryChapterSource(
        override val asset: ReaderChapterAsset,
        pageCount: Int,
    ) : ChapterSource {
        private val bytes = ByteArrayOutputStream().use { out ->
            val img = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB).apply {
                setRGB(0, 0, Color.RED.rgb)
            }
            ImageIO.write(img, "png", out)
            out.toByteArray()
        }

        val pages = (0 until pageCount).map { index ->
            PageDescriptor(PageId(asset.chapterId.toString(), "page-$index.png"), 4, 4)
        }

        override suspend fun pages(): List<PageDescriptor> = pages

        override suspend fun open(pageId: PageId): BoundedPageInput =
            BoundedPageInput(ByteArrayInputStream(bytes), bytes.size.toLong())

        override fun close() = Unit
    }
}
