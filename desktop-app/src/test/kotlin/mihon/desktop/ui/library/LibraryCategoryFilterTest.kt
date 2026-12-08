package mihon.desktop.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mihon.desktop.category.DesktopCategory
import mihon.desktop.category.SYSTEM_ALL_CATEGORY
import mihon.desktop.category.SYSTEM_UNCATEGORIZED_CATEGORY
import mihon.desktop.i18n.AppLanguage
import mihon.desktop.i18n.ProvideDesktopStrings
import mihon.desktop.library.db.DesktopLibraryDatabaseFactory
import mihon.desktop.library.model.CategoryRecord
import mihon.desktop.library.model.LibraryManga
import mihon.desktop.library.model.MangaRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class LibraryCategoryFilterTest {

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `library screen renders category chips including uncategorized and notifies selection`() = runComposeUiTest {
        var selectedCatId: Long? = null
        var manageCategoriesClicked = false

        val categories = listOf(
            SYSTEM_ALL_CATEGORY,
            SYSTEM_UNCATEGORIZED_CATEGORY,
            DesktopCategory(id = 10L, name = "Shonen", order = 1),
            DesktopCategory(id = 20L, name = "Seinen", order = 2),
        )

        val state = LibraryUiState(
            loading = false,
            items = listOf(
                LibraryManga(
                    id = 1L,
                    sourceId = 1L,
                    url = "/1",
                    title = "Bleach",
                    thumbnailUrl = null,
                    chapterCount = 10,
                    unreadCount = 5,
                ),
            ),
            categories = categories,
            selectedCategoryId = SYSTEM_ALL_CATEGORY.id,
        )

        setContent {
            ProvideDesktopStrings(AppLanguage.SimplifiedChinese) {
                Box(modifier = Modifier.requiredSize(800.dp, 600.dp)) {
                    LibraryScreen(
                        state = state,
                        onQueryChange = {},
                        onMangaSelected = {},
                        onImportBackup = {},
                        onImportLocal = {},
                        onCategorySelected = { selectedCatId = it },
                        onManageCategories = { manageCategoriesClicked = true },
                    )
                }
            }
        }

        onNodeWithTag("library-categories-row").assertExists()
        onNodeWithTag("library-category-chip--1").assertExists()
        onNodeWithTag("library-category-chip--2").assertExists()
        onNodeWithText("未分类").assertExists()
        onNodeWithTag("library-category-chip-10").assertExists()
        onNodeWithTag("library-category-chip-20").assertExists()

        onNodeWithTag("library-category-chip--2").performClick()
        assertEquals(SYSTEM_UNCATEGORIZED_CATEGORY.id, selectedCatId)

        onNodeWithTag("library-category-chip-10").performClick()
        assertEquals(10L, selectedCatId)

        onNodeWithTag("library-manage-categories-button").performClick()
        assertEquals(true, manageCategoriesClicked)
    }

    @Test
    fun `selecting uncategorized tab shows only manga without user categories`(@TempDir tempDir: Path): Unit =
        runBlocking {
            val repository = DesktopLibraryDatabaseFactory.open(tempDir.resolve("uncat-tab.db"))
            val presenterScope = CoroutineScope(coroutineContext + SupervisorJob())
            try {
                val actionCat = repository.upsertCategory(CategoryRecord(name = "热血", sortOrder = 1L))
                val categorizedId = repository.insertManga(
                    MangaRecord(sourceId = 1L, url = "/m/1", title = "Categorized", favorite = true),
                )
                val uncategorizedId = repository.insertManga(
                    MangaRecord(sourceId = 1L, url = "/m/2", title = "Uncategorized", favorite = true),
                )
                repository.setMangaCategories(categorizedId, listOf(actionCat))

                val presenter = LibraryPresenter(
                    repository = repository,
                    mutationPort = repository,
                    scope = presenterScope,
                )

                val allState = withTimeout(5000) {
                    presenter.state.first { !it.loading && it.items.size == 2 }
                }
                allState.categories.map { it.id } shouldContainExactly listOf(
                    SYSTEM_ALL_CATEGORY.id,
                    SYSTEM_UNCATEGORIZED_CATEGORY.id,
                    actionCat,
                )

                presenter.selectCategory(SYSTEM_UNCATEGORIZED_CATEGORY.id)
                val uncatState = withTimeout(5000) {
                    presenter.state.first {
                        !it.loading && it.selectedCategoryId == SYSTEM_UNCATEGORIZED_CATEGORY.id && it.items.size == 1
                    }
                }
                uncatState.items.map { it.id } shouldBe listOf(uncategorizedId)
            } finally {
                presenterScope.cancel()
                repository.close()
            }
        }
}
