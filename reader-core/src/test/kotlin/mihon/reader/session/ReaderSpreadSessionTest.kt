package mihon.reader.session

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mihon.reader.layout.DualPageSplit
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReadingMode
import mihon.reader.model.TemporarySpread
import mihon.reader.source.BoundedPageInput
import mihon.reader.source.ChapterDirection
import mihon.reader.source.ChapterSource
import mihon.reader.source.ChapterSourceFactory
import mihon.reader.source.ReaderChapterAsset
import mihon.reader.source.ReaderChapterCatalog
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.nio.file.Path

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderSpreadSessionTest {

    @Test
    fun `dual mode spread shift realigns pairing after wide spreads and resets on chapter open`() = runTest {
        val ch1 = chapterAsset(1)
        val ch2 = chapterAsset(2)
        val ch1Pages = listOf(100 to 200, 400 to 200, 100 to 200, 100 to 200, 100 to 200, 100 to 200)
            .mapIndexed { i, (w, h) -> PageDescriptor(PageId("1", "page-$i.jpg"), w, h) }
        val ch2Pages = (0 until 4).map { PageDescriptor(PageId("2", "page-$it.jpg"), 100, 200) }
        val session = newSession(
            chapters = listOf(ch1, ch2),
            pagesByChapter = mapOf(1L to ch1Pages, 2L to ch2Pages),
            settings = ReaderSettings(mode = ReadingMode.DUAL_LTR, dualPageSplit = DualPageSplit.WIDE),
        )

        session.open(1)
        runCurrent()
        session.dispatch(ReaderAction.SelectPage(3))
        runCurrent()
        session.state.value.isCurrentRunShifted() shouldBe false

        session.dispatch(ReaderAction.ToggleSpreadShift)
        runCurrent()
        session.state.value.shiftedSpreadRunStarts.shouldContainExactly(ch1Pages[2].id)
        session.state.value.isCurrentRunShifted() shouldBe true

        // With run starting at page 2 shifted, groups after wide page 1 are [2], [3,4], [5].
        session.dispatch(ReaderAction.Next)
        runCurrent()
        session.state.value.selectedIndex shouldBe 5

        session.dispatch(ReaderAction.Previous)
        runCurrent()
        session.state.value.selectedIndex shouldBe 3

        // Opening chapter 2 resets ephemeral spread shifts while preserving persistent coverOffset.
        session.open(2)
        runCurrent()
        session.state.value.shiftedSpreadRunStarts.shouldBeEmpty()
        session.state.value.coverOffset shouldBe false
    }

    @Test
    fun `single mode temporary spread pairs neighbors, shifts alignment, and auto-exits on page turn`() = runTest {
        val ch1 = chapterAsset(1)
        val ch1Pages = (0 until 6).map { PageDescriptor(PageId("1", "page-$it.jpg"), 100, 200) }
        val session = newSession(
            chapters = listOf(ch1),
            pagesByChapter = mapOf(1L to ch1Pages),
            settings = ReaderSettings(mode = ReadingMode.SINGLE_RTL),
        )

        session.open(1)
        runCurrent()
        session.dispatch(ReaderAction.SelectPage(2))
        runCurrent()

        session.dispatch(ReaderAction.ToggleTemporarySpread)
        runCurrent()
        session.state.value.temporarySpread shouldBe TemporarySpread(2, 3)

        // Shift swaps [2,3] <-> [1,2].
        session.dispatch(ReaderAction.ToggleSpreadShift)
        runCurrent()
        session.state.value.temporarySpread shouldBe TemporarySpread(1, 2)

        // Next jumps cleanly past the merged spread to page 3 and exits temporary spread.
        session.dispatch(ReaderAction.Next)
        runCurrent()
        session.state.value.selectedIndex shouldBe 3
        session.state.value.temporarySpread.shouldBeNull()

        // Pair [3,4] and step backward -> lands on page 2 and exits temporary spread.
        session.dispatch(ReaderAction.ToggleTemporarySpread)
        runCurrent()
        session.state.value.temporarySpread shouldBe TemporarySpread(3, 4)

        session.dispatch(ReaderAction.Previous)
        runCurrent()
        session.state.value.selectedIndex shouldBe 2
        session.state.value.temporarySpread.shouldBeNull()
    }

    @Test
    fun `temporary spread at last page pairs with previous page and ignores continuous modes`() = runTest {
        val ch1 = chapterAsset(1)
        val ch1Pages = (0 until 4).map { PageDescriptor(PageId("1", "page-$it.jpg"), 100, 200) }
        val session = newSession(
            chapters = listOf(ch1),
            pagesByChapter = mapOf(1L to ch1Pages),
            settings = ReaderSettings(mode = ReadingMode.SINGLE_LTR),
        )

        session.open(1)
        runCurrent()
        session.dispatch(ReaderAction.SelectPage(3))
        runCurrent()
        session.dispatch(ReaderAction.ToggleTemporarySpread)
        runCurrent()
        session.state.value.temporarySpread shouldBe TemporarySpread(2, 3)

        // Toggling again exits temporary spread.
        session.dispatch(ReaderAction.ToggleTemporarySpread)
        runCurrent()
        session.state.value.temporarySpread.shouldBeNull()

        // Continuous modes ignore ToggleTemporarySpread.
        session.dispatch(ReaderAction.ChangeMode(ReadingMode.WEBTOON))
        session.dispatch(ReaderAction.ToggleTemporarySpread)
        runCurrent()
        session.state.value.temporarySpread.shouldBeNull()
    }

    private fun kotlinx.coroutines.test.TestScope.newSession(
        chapters: List<ReaderChapterAsset>,
        pagesByChapter: Map<Long, List<PageDescriptor>>,
        settings: ReaderSettings,
    ): DefaultReaderSession = DefaultReaderSession(
        scope = backgroundScope,
        catalog = object : ReaderChapterCatalog {
            override fun chapterAsset(chapterId: Long) = chapters.firstOrNull { it.chapterId == chapterId }
            override fun adjacentReadableChapter(chapterId: Long, direction: ChapterDirection): ReaderChapterAsset? {
                val index = chapters.indexOfFirst { it.chapterId == chapterId }
                if (index < 0) return null
                val target = if (direction == ChapterDirection.NEXT) index + 1 else index - 1
                return chapters.getOrNull(target)
            }
        },
        sourceFactory = ChapterSourceFactory { asset ->
            object : ChapterSource {
                override val asset = asset
                override suspend fun pages() = pagesByChapter.getValue(asset.chapterId)
                override suspend fun open(pageId: PageId): BoundedPageInput =
                    BoundedPageInput(ByteArrayInputStream(ByteArray(0)), 0)
                override fun close() = Unit
            }
        },
        progressSink = ReaderProgressSink { ProgressWriteResult.APPLIED },
        generationSource = AtomicReaderGenerationSource(),
        settings = settings,
    )

    private fun chapterAsset(id: Long) = ReaderChapterAsset(
        mangaId = 10L,
        chapterId = id,
        mangaTitle = "manga",
        chapterName = "chapter-$id",
        storageRoot = Path.of("."),
        relativePath = Path.of("chapter-$id"),
        assetKind = "directory",
        sizeBytes = 100L,
        modifiedAt = 1L,
        lastPageRead = 0L,
        read = false,
    )
}
