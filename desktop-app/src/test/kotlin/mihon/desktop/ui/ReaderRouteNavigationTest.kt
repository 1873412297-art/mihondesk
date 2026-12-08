package mihon.desktop.ui

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import mihon.desktop.i18n.AppLanguage
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.library.model.LibraryChapter
import mihon.desktop.library.model.MangaDetails
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.ui.library.ChapterDisplayMode
import mihon.desktop.ui.library.ChapterReaderAvailability
import mihon.desktop.ui.library.ChapterSettings
import mihon.desktop.ui.library.MangaDetailUiState
import org.junit.jupiter.api.Test

class ReaderRouteNavigationTest {
    private val strings = DesktopStrings.resolve(AppLanguage.SimplifiedChinese)

    private fun sampleManga(id: Long = 10L, title: String = "测试漫画") = MangaDetails(
        id = id,
        sourceId = 1L,
        url = "/manga/$id",
        title = title,
        artist = null,
        author = null,
        description = null,
        genreJson = "[]",
        status = 0L,
        thumbnailUrl = null,
        favorite = true,
        dateAdded = 0L,
        viewerFlags = 0L,
        chapterFlags = 0L,
        updateStrategy = "ALWAYS_UPDATE",
        lastModifiedAt = 0L,
        favoriteModifiedAt = null,
        excludedScanlatorsJson = "[]",
        version = 0L,
        notes = "",
        initialized = true,
        memoJson = "{}",
        categories = emptyList(),
    )

    private fun sampleChapter(
        id: Long,
        mangaId: Long = 10L,
        name: String,
        chapterNumber: Double,
        sourceOrder: Long = id,
    ) = LibraryChapter(
        id = id,
        mangaId = mangaId,
        url = "/chapter/$id",
        name = name,
        scanlator = null,
        read = false,
        bookmark = false,
        lastPageRead = 0L,
        dateFetch = 0L,
        dateUpload = 0L,
        chapterNumber = chapterNumber,
        sourceOrder = sourceOrder,
        lastModifiedAt = 0L,
        version = 0L,
        memoJson = "{}",
    )

    @Test
    fun `readerChapterNavigation returns previous, next, and catalog when current chapter is loaded`() {
        val ch1 = sampleChapter(id = 9493L, name = "第 1 话", chapterNumber = 1.0, sourceOrder = 3L)
        val ch2 = sampleChapter(id = 9494L, name = "第 2 话", chapterNumber = 2.0, sourceOrder = 2L)
        val ch3 = sampleChapter(id = 9495L, name = "第 3 话", chapterNumber = 3.0, sourceOrder = 1L)
        val detail = MangaDetailUiState(
            manga = sampleManga(),
            allChapters = listOf(ch3, ch2, ch1),
            readerChapters = listOf(ch1, ch2, ch3),
            readerAvailability = mapOf(
                ch1.id to ChapterReaderAvailability.Readable,
                ch2.id to ChapterReaderAvailability.Readable,
                ch3.id to ChapterReaderAvailability.Readable,
            ),
        )

        val navigation = readerChapterNavigation(detail, currentChapterId = 9494L, strings = strings)

        navigation.previous?.id shouldBe 9493L
        navigation.next?.id shouldBe 9495L
        navigation.catalog.shouldHaveSize(3)
        navigation.catalog.map { it.id } shouldBe listOf(9493L, 9494L, 9495L)
    }

    @Test
    fun `readerChapterNavigation returns empty navigation when detail is empty or belongs to another manga`() {
        val emptyNav = readerChapterNavigation(MangaDetailUiState(), currentChapterId = 9494L, strings = strings)
        emptyNav.catalog.shouldBeEmpty()
        emptyNav.previous.shouldBeNull()
        emptyNav.next.shouldBeNull()

        val otherChapter = sampleChapter(id = 500L, mangaId = 99L, name = "其他漫画第 1 话", chapterNumber = 1.0)
        val mismatchedDetail = MangaDetailUiState(
            manga = sampleManga(id = 99L, title = "其他漫画"),
            allChapters = listOf(otherChapter),
            readerChapters = listOf(otherChapter),
        )
        val mismatchedNav = readerChapterNavigation(mismatchedDetail, currentChapterId = 9494L, strings = strings)
        mismatchedNav.catalog.shouldBeEmpty()
        mismatchedNav.previous.shouldBeNull()
        mismatchedNav.next.shouldBeNull()
    }

    @Test
    fun `mainWindowTitle uses actual chapter label when loaded and avoids chapterId fallback when unloaded`() {
        val unloadedTitle = mainWindowTitle(
            destination = DesktopDestination.Reader(9494L),
            mangaDetailState = MangaDetailUiState(),
            strings = strings,
        )
        unloadedTitle shouldBe "Mihondesk"

        val mismatchedTitle = mainWindowTitle(
            destination = DesktopDestination.Reader(9494L),
            mangaDetailState = MangaDetailUiState(
                manga = sampleManga(id = 99L, title = "其他漫画"),
                allChapters = listOf(sampleChapter(id = 500L, mangaId = 99L, name = "第 1 话", chapterNumber = 1.0)),
            ),
            strings = strings,
        )
        mismatchedTitle shouldBe "Mihondesk"

        val loadedTitle = mainWindowTitle(
            destination = DesktopDestination.Reader(9494L),
            mangaDetailState = MangaDetailUiState(
                manga = sampleManga(id = 10L, title = "测试漫画"),
                allChapters = listOf(sampleChapter(id = 9494L, mangaId = 10L, name = "第 2 话 标题", chapterNumber = 2.0)),
                chapterSettings = ChapterSettings(displayMode = ChapterDisplayMode.Name),
            ),
            strings = strings,
        )
        loadedTitle shouldBe "Mihondesk — 测试漫画 — 第 2 话 标题"
    }
}
