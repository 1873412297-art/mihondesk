package mihon.desktop.library.db

import io.kotest.matchers.shouldBe
import mihon.desktop.library.model.CategoryRecord
import mihon.desktop.library.model.MangaRecord
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class LibraryCategoryCountTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `librarySnapshot counts only user categories and treats system default category 0 as uncategorized`() {
        DesktopLibraryDatabaseFactory.open(tempDir.resolve("categories.db")).use { repo ->
            val uncategorizedId = repo.insertManga(
                MangaRecord(sourceId = 1L, url = "/uncat", title = "Uncategorized", favorite = true),
            )
            val categorizedId = repo.insertManga(
                MangaRecord(sourceId = 1L, url = "/cat", title = "Categorized", favorite = true),
            )
            val actionCategoryId = repo.upsertCategory(CategoryRecord(id = 0L, name = "Action", sortOrder = 1L))
            val comedyCategoryId = repo.upsertCategory(CategoryRecord(id = 0L, name = "Comedy", sortOrder = 2L))
            repo.setMangaCategories(categorizedId, listOf(actionCategoryId, comedyCategoryId))

            val allBefore = repo.librarySnapshot(null).associateBy { it.id }
            allBefore.getValue(uncategorizedId).categoryCount shouldBe 0L
            allBefore.getValue(categorizedId).categoryCount shouldBe 2L

            val byCategory = repo.librarySnapshot(actionCategoryId).associateBy { it.id }
            byCategory.getValue(categorizedId).categoryCount shouldBe 2L

            // Clearing user categories moves manga back to categoryCount == 0.
            repo.setMangaCategories(categorizedId, emptyList())
            val allAfter = repo.librarySnapshot(null).associateBy { it.id }
            allAfter.getValue(categorizedId).categoryCount shouldBe 0L
        }
    }
}
