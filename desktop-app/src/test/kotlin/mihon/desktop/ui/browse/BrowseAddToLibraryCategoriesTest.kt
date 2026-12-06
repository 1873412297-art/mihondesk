package mihon.desktop.ui.browse

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mihon.desktop.category.DesktopCategory
import mihon.desktop.extension.DesktopSourceManager
import mihon.desktop.extension.OnlineMangaSyncService
import mihon.desktop.extension.registerBuiltinSource
import mihon.desktop.i18n.AppLanguage
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.library.db.DesktopLibraryDatabaseFactory
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.WindowsCatalogueSource
import mihon.extension.source.model.FilterList
import mihon.extension.source.model.MangasPage
import mihon.extension.source.model.Page
import mihon.extension.source.model.SChapter
import mihon.extension.source.model.SManga
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class BrowseAddToLibraryCategoriesTest {
    @TempDir lateinit var tempDir: Path

    private val strings = DesktopStrings.resolve(AppLanguage.SimplifiedChinese)
    private val testSourceDescriptor = SourceDescriptor(
        id = FakeSource.ID,
        name = "Fake",
        lang = "en",
        className = "ext.test.FakeSource",
        supportsLatest = false,
    )

    @Test
    fun `selectableUserCategories filters system and blank categories and sorts by order`() {
        val result = selectableUserCategories(
            listOf(
                DesktopCategory(id = 0L, name = "Default", order = 0L, flags = 0L),
                DesktopCategory(id = -1L, name = "All", order = -1L, flags = 0L),
                DesktopCategory(id = 2L, name = " ", order = 1L, flags = 0L),
                DesktopCategory(id = 5L, name = "连载中", order = 20L, flags = 0L),
                DesktopCategory(id = 3L, name = "已完结", order = 10L, flags = 0L),
            ),
        )

        result.map { it.id } shouldContainExactly listOf(3L, 5L)
    }

    @Test
    fun `addToLibrary assigns selected categories and updates library state`(): Unit = runBlocking {
        val repository = DesktopLibraryDatabaseFactory.open(tempDir.resolve("assign.db"))
        try {
            val manager = DesktopSourceManager().apply { registerBuiltinSource(FakeSource()) }
            val onlineSync = OnlineMangaSyncService(repository, manager)
            val snackbars = mutableListOf<String>()
            val assigned = mutableListOf<Pair<Long, List<Long>>>()
            val controller = BrowseSourceController(
                source = testSourceDescriptor,
                initialMode = SourceListingMode.Popular,
                sourceManager = manager,
                library = repository,
                onlineSync = onlineSync,
                scope = this,
                strings = strings,
                showSnackbar = { snackbars += it },
                onSetCategories = { mangaId, ids -> assigned += mangaId to ids },
            )
            val manga = SManga(url = "/series/one", title = "One", initialized = true)

            controller.addToLibrary(manga, listOf(1L, 3L))
            withTimeout(5000) {
                controller.state.first { "/series/one" in it.inLibraryUrls && it.libraryPendingUrls.isEmpty() }
            }

            val persistedId = repository.findManga(FakeSource.ID, manga.url)?.id!!
            assigned.shouldHaveSize(1)
            assigned.single() shouldBe (persistedId to listOf(1L, 3L))
            controller.state.value.inLibraryUrls shouldBe setOf("/series/one")
            controller.state.value.libraryPendingUrls shouldBe emptySet()
            snackbars.shouldHaveSize(1)
        } finally {
            repository.close()
        }
    }

    @Test
    fun `empty categories skips onSetCategories and toggleLibrary removes cleanly`(): Unit =
        runBlocking {
            val repository = DesktopLibraryDatabaseFactory.open(tempDir.resolve("empty.db"))
            try {
                val manager = DesktopSourceManager().apply { registerBuiltinSource(FakeSource()) }
                val onlineSync = OnlineMangaSyncService(repository, manager)
                val assigned = mutableListOf<Pair<Long, List<Long>>>()
                val controller = BrowseSourceController(
                    source = testSourceDescriptor,
                    initialMode = SourceListingMode.Popular,
                    sourceManager = manager,
                    library = repository,
                    onlineSync = onlineSync,
                    scope = this,
                    strings = strings,
                    showSnackbar = {},
                    onSetCategories = { mangaId, ids -> assigned += mangaId to ids },
                )
                val manga = SManga(url = "/series/two", title = "Two", initialized = true)

                controller.addToLibrary(manga, emptyList())
                withTimeout(5000) {
                    controller.state.first { "/series/two" in it.inLibraryUrls && it.libraryPendingUrls.isEmpty() }
                }

                assigned shouldBe emptyList()
                controller.state.value.inLibraryUrls shouldBe setOf("/series/two")

                controller.toggleLibrary(manga)
                withTimeout(5000) {
                    controller.state.first { "/series/two" !in it.inLibraryUrls && it.libraryPendingUrls.isEmpty() }
                }

                assigned shouldBe emptyList()
                controller.state.value.inLibraryUrls shouldBe emptySet()
            } finally {
                repository.close()
            }
        }

    private class FakeSource : WindowsCatalogueSource {
        override val id = ID
        override val name = "Fake"
        override val lang = "en"
        override suspend fun getPopularManga(page: Int) = MangasPage(emptyList(), false)
        override suspend fun getLatestUpdates(page: Int) = MangasPage(emptyList(), false)
        override suspend fun searchManga(page: Int, query: String, filters: FilterList) = MangasPage(emptyList(), false)
        override suspend fun getMangaDetails(manga: SManga): SManga = manga.copy(initialized = true)
        override suspend fun getChapterList(manga: SManga): List<SChapter> =
            listOf(SChapter(url = "/chapter/1", name = "Chapter 1", chapterNumber = 1f))
        override suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()

        companion object {
            const val ID = 9002L
        }
    }
}
