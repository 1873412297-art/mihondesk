package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mihon.desktop.reader.BridgeFrameCache
import mihon.desktop.reader.DesktopReaderContent
import mihon.desktop.reader.DesktopReaderContentPipeline
import mihon.reader.cache.WeightedTileCache
import mihon.reader.image.ImageIoPageDecoder
import mihon.reader.memory.BoundedReaderMemoryBudget
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.session.AnimationCoordinator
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

@OptIn(ExperimentalTestApi::class)
class DecodedReaderPageSyncTest {

    @Test
    fun `pre-warmed page renders on frame 0 without loading spinner`() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val cache = WeightedTileCache(4L * 1024L * 1024L)
        val budget = BoundedReaderMemoryBudget(4L * 1024L * 1024L) { cache.relievePressure() }
        val bridge = ComposeTileBridge(unpinnedCapacityBytes = 4L * 1024L * 1024L)
        val frameCache = BridgeFrameCache()
        val pipeline = DesktopReaderContentPipeline(
            decoder = ImageIoPageDecoder(budget),
            cache = cache,
            scope = scope,
            sourceFactory = ChapterSourceFactory { error("no adjacent chapter expected") },
            bridge = bridge,
            frameCache = frameCache,
        )
        val animation = AnimationCoordinator(scope, loadFrame = { null })
        val content = DesktopReaderContent(pipeline, bridge, IntrinsicPageSizeCache(), animation, frameCache)
        val source = SinglePageSource()
        runBlocking {
            pipeline.open(source)
            // Warm the page into ComposeTileBridge before composing DecodedReaderPage.
            content.loadFrame(source.page.id, frameIndex = 0).tile.close()
        }

        var show by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalReaderForeground provides true) {
                if (show) {
                    Box(Modifier.size(200.dp)) {
                        DecodedReaderPage(
                            content = content,
                            page = source.page,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
            }
        }

        onNodeWithTag("reader-decoded-${source.page.id.entryName}").assertIsDisplayed()
        onNodeWithTag("reader-page-loading-${source.page.id.entryName}").assertDoesNotExist()

        show = false
        waitForIdle()
        animation.close()
        pipeline.close()
        bridge.close()
        budget.close()
        cache.close()
        scope.cancel()
    }

    @Test
    fun `cropBorders suppresses uncropped probed pageSizes and keeps visible frame on toggle`() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val cache = WeightedTileCache(4L * 1024L * 1024L)
        val budget = BoundedReaderMemoryBudget(4L * 1024L * 1024L) { cache.relievePressure() }
        val bridge = ComposeTileBridge(unpinnedCapacityBytes = 4L * 1024L * 1024L)
        val frameCache = BridgeFrameCache()
        val pipeline = DesktopReaderContentPipeline(
            decoder = ImageIoPageDecoder(budget),
            cache = cache,
            scope = scope,
            sourceFactory = ChapterSourceFactory { error("no adjacent chapter expected") },
            bridge = bridge,
            frameCache = frameCache,
        )
        val animation = AnimationCoordinator(scope, loadFrame = { null })
        val sizeCache = IntrinsicPageSizeCache()
        val content = DesktopReaderContent(pipeline, bridge, sizeCache, animation, frameCache)
        val source = SinglePageSource()
        runBlocking {
            pipeline.open(source)
            // Warm uncropped frame and record an uncropped probed size in sizeCache.
            content.loadFrame(source.page.id, frameIndex = 0, cropBorders = false).tile.close()
            sizeCache.record(source.page.id, PageSize(100, 200))
        }

        val reportedSizes = mutableListOf<PageSize>()
        val sink = ReaderPageSizeSink { _, size -> reportedSizes += size }
        var cropBorders by mutableStateOf(true)
        var show by mutableStateOf(true)

        setContent {
            CompositionLocalProvider(
                LocalReaderForeground provides true,
                LocalReaderCropBorders provides cropBorders,
                LocalReaderPageSizeSink provides sink,
            ) {
                if (show) {
                    Box(Modifier.size(200.dp)) {
                        DecodedReaderPage(
                            content = content,
                            page = source.page,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
            }
        }

        waitForIdle()
        onNodeWithTag("reader-decoded-${source.page.id.entryName}").assertIsDisplayed()
        reportedSizes.filter { it == PageSize(100, 200) }.shouldBeEmpty()
        reportedSizes.shouldNotBeEmpty()
        reportedSizes.last() shouldBe PageSize(8, 8)

        // Toggling cropBorders off keeps the decoded page displayed without a loading spinner.
        cropBorders = false
        waitForIdle()
        onNodeWithTag("reader-decoded-${source.page.id.entryName}").assertIsDisplayed()
        onNodeWithTag("reader-page-loading-${source.page.id.entryName}").assertDoesNotExist()

        show = false
        waitForIdle()
        animation.close()
        pipeline.close()
        bridge.close()
        budget.close()
        cache.close()
        scope.cancel()
    }

    private class SinglePageSource : ChapterSource {
        override val asset = ReaderChapterAsset(
            mangaId = 1,
            chapterId = 1,
            mangaTitle = "manga",
            chapterName = "chapter-1",
            storageRoot = Path.of("."),
            relativePath = Path.of("chapter-1"),
            assetKind = "directory",
            sizeBytes = 1,
            modifiedAt = 1,
            lastPageRead = 0,
            read = false,
        )
        val page = PageDescriptor(PageId("1", "warm-page.png"), 8, 8)
        private val bytes = ByteArrayOutputStream().use { out ->
            val img = BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB).apply {
                setRGB(0, 0, Color.BLUE.rgb)
            }
            ImageIO.write(img, "png", out)
            out.toByteArray()
        }

        override suspend fun pages(): List<PageDescriptor> = listOf(page)

        override suspend fun open(pageId: PageId): BoundedPageInput =
            BoundedPageInput(ByteArrayInputStream(bytes), bytes.size.toLong())

        override fun close() = Unit
    }
}
