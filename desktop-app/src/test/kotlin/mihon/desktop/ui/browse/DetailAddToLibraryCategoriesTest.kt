package mihon.desktop.ui.browse

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mihon.desktop.category.DesktopCategory
import mihon.desktop.category.initialCategorySelection
import mihon.desktop.category.shouldPromptCategoriesOnAdd
import mihon.desktop.extension.DesktopSourceManager
import mihon.desktop.extension.OnlineMangaSyncService
import mihon.desktop.extension.registerBuiltinSource
import mihon.desktop.i18n.AppLanguage
import mihon.desktop.i18n.ProvideDesktopStrings
import mihon.desktop.library.db.DesktopLibraryDatabaseFactory
import mihon.desktop.library.model.CategoryRecord
import mihon.desktop.library.model.MangaRecord
import mihon.desktop.ui.category.EditMangaCategoriesDialog
import mihon.desktop.ui.library.LibraryPresenter
import mihon.extension.source.WindowsCatalogueSource
import mihon.extension.source.model.FilterList
import mihon.extension.source.model.MangasPage
import mihon.extension.source.model.Page
import mihon.extension.source.model.SChapter
import mihon.extension.source.model.SManga
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalTestApi::class)
class DetailAddToLibraryCategoriesTest {
    @TempDir lateinit var tempDir: Path

    @Test
    fun `category prompt policy only prompts for non-favorite manga when user categories exist`() {
        val systemOnly = listOf(
            DesktopCategory(id = -1L, name = "All", order = -1L, flags = 0L),
            DesktopCategory(id = 0L, name = "Default", order = 0L, flags = 0L),
            DesktopCategory(id = 2L, name = "   ", order = 1L, flags = 0L),
        )
        val withUserCategories = systemOnly + listOf(
            DesktopCategory(id = 10L, name = "追更", order = 2L, flags = 0L),
            DesktopCategory(id = 20L, name = "已完结", order = 1L, flags = 0L),
        )

        shouldPromptCategoriesOnAdd(isAlreadyFavorite = false, categories = emptyList()) shouldBe false
        shouldPromptCategoriesOnAdd(isAlreadyFavorite = false, categories = systemOnly) shouldBe false
        shouldPromptCategoriesOnAdd(isAlreadyFavorite = true, categories = withUserCategories) shouldBe false
        shouldPromptCategoriesOnAdd(isAlreadyFavorite = false, categories = withUserCategories) shouldBe true

        initialCategorySelection(
            assignedCategoryIds = listOf(10L, 999L, -1L),
            userCategories = withUserCategories.filter { it.id > 0L && it.name.isNotBlank() },
        ) shouldContainExactly listOf(10L)
    }

    @Test
    fun `online detail addToLibrary assigns categories locally without redundant network fetches`(): Unit =
        runBlocking {
            val repository = DesktopLibraryDatabaseFactory.open(tempDir.resolve("online-detail.db"))
            try {
                val catA = repository.upsertCategory(CategoryRecord(name = "追更", sortOrder = 1L))
                val catB = repository.upsertCategory(CategoryRecord(name = "收藏", sortOrder = 2L))
                val source = CountingFakeSource()
                val manager = DesktopSourceManager().apply { registerBuiltinSource(source) }
                val syncService = OnlineMangaSyncService(repository, manager)
                val manga = SManga(url = "/manga/100", title = "Test Manga", initialized = false)
                var addedSnackbars = 0
                var refreshCount = 0
                val controller = OnlineDetailController(
                    sourceId = CountingFakeSource.ID,
                    manga = manga,
                    syncService = syncService,
                    scope = this,
                    onOpened = {},
                    onChanged = { refreshCount++ },
                    onShowAddedSnackbar = { addedSnackbars++ },
                )

                // Initial detail load fetches remote details & chapters once.
                controller.load()
                withTimeout(5000) { controller.state.first { !it.loading && it.mangaId != null } }
                val mangaId = controller.state.value.mangaId!!
                source.detailFetches.get() shouldBe 1
                source.chapterFetches.get() shouldBe 1
                repository.mangaSnapshot(mangaId)?.favorite shouldBe false

                // Adding to library with selected categories uses local DB fast-path (no extra remote fetch).
                controller.addToLibrary(listOf(catA, catB))
                withTimeout(5000) {
                    controller.state.first { !it.syncingLibrary && addedSnackbars == 1 }
                }

                source.detailFetches.get() shouldBe 1
                source.chapterFetches.get() shouldBe 1
                val afterAdd = repository.mangaSnapshot(mangaId)!!
                afterAdd.favorite shouldBe true
                afterAdd.categories.map { it.id } shouldContainExactlyInAnyOrder listOf(catA, catB)
                (refreshCount >= 2) shouldBe true

                // Removing and re-adding with empty category list clears old categories (Uncategorized).
                controller.removeFromLibrary()
                withTimeout(5000) {
                    controller.state.first {
                        !it.syncingLibrary && repository.mangaSnapshot(mangaId)?.favorite == false
                    }
                }
                controller.addToLibrary(emptyList())
                withTimeout(5000) {
                    controller.state.first { !it.syncingLibrary && addedSnackbars == 2 }
                }
                val afterReAdd = repository.mangaSnapshot(mangaId)!!
                afterReAdd.favorite shouldBe true
                afterReAdd.categories shouldBe emptyList()
            } finally {
                repository.close()
            }
        }

    @Test
    fun `library presenter setDetailFavorite atomically adds manga and assigns selected categories`(): Unit =
        runBlocking {
            val repository = DesktopLibraryDatabaseFactory.open(tempDir.resolve("library-detail.db"))
            val presenterScope = CoroutineScope(coroutineContext + SupervisorJob())
            try {
                val cat1 = repository.upsertCategory(CategoryRecord(name = "热血", sortOrder = 1L))
                val cat2 = repository.upsertCategory(CategoryRecord(name = "日常", sortOrder = 2L))
                val mangaId = repository.insertManga(
                    MangaRecord(
                        sourceId = 1L,
                        url = "/manga/200",
                        title = "Standalone Manga",
                        favorite = false,
                        initialized = true,
                    ),
                )
                val presenter = LibraryPresenter(
                    repository = repository,
                    mutationPort = repository,
                    scope = presenterScope,
                )
                presenter.openMangaDetail(mangaId)
                withTimeout(5000) {
                    presenter.detailState.first { it.manga?.id == mangaId && !it.loading }
                }

                val resultFlag = CompletableDeferred<Boolean>()
                presenter.setDetailFavorite(favorite = true, categoryIds = listOf(cat1, cat2)) {
                    resultFlag.complete(it)
                }
                withTimeout(5000) { resultFlag.await() } shouldBe true
                withTimeout(5000) {
                    presenter.detailState.first {
                        it.manga?.favorite == true && it.manga.categories.map { c -> c.id }.toSet() == setOf(cat1, cat2)
                    }
                }
                val persisted = repository.mangaSnapshot(mangaId)!!
                persisted.favorite shouldBe true
                persisted.categories.map { it.id } shouldContainExactlyInAnyOrder listOf(cat1, cat2)
            } finally {
                presenterScope.cancel()
                repository.close()
            }
        }

    @Test
    fun `add-to-library category dialog returns selected ids on confirm and skips save on cancel`() =
        runComposeUiTest {
            val categories = listOf(
                DesktopCategory(id = 1L, name = "追更", order = 1L, flags = 0L),
                DesktopCategory(id = 2L, name = "完结", order = 2L, flags = 0L),
            )
            var saved: List<Long>? = null
            var dismissed = 0
            setContent {
                ProvideDesktopStrings(AppLanguage.SimplifiedChinese) {
                    EditMangaCategoriesDialog(
                        allCategories = categories,
                        assignedCategoryIds = setOf(1L),
                        confirmLabel = "添加到书架",
                        onDismiss = { dismissed++ },
                        onSave = { saved = it },
                    )
                }
            }

            onNodeWithTag("manga-category-checkbox-1").assertIsOn()
            onNodeWithTag("manga-category-checkbox-2").assertIsOff()
            onNodeWithTag("manga-category-checkbox-2").performClick()
            onNodeWithText("添加到书架").performClick()

            saved?.toSet() shouldBe setOf(1L, 2L)
            dismissed shouldBe 1
        }

    private class CountingFakeSource : WindowsCatalogueSource {
        val detailFetches = AtomicInteger(0)
        val chapterFetches = AtomicInteger(0)

        override val id = ID
        override val name = "CountingFake"
        override val lang = "zh"
        override suspend fun getPopularManga(page: Int) = MangasPage(emptyList(), false)
        override suspend fun getLatestUpdates(page: Int) = MangasPage(emptyList(), false)
        override suspend fun searchManga(page: Int, query: String, filters: FilterList) = MangasPage(emptyList(), false)
        override suspend fun getMangaDetails(manga: SManga): SManga {
            detailFetches.incrementAndGet()
            return manga.copy(author = "Author", initialized = true)
        }

        override suspend fun getChapterList(manga: SManga): List<SChapter> {
            chapterFetches.incrementAndGet()
            return listOf(SChapter(url = "/ch/1", name = "第1话", chapterNumber = 1f))
        }

        override suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()

        companion object {
            const val ID = 9055L
        }
    }
}
