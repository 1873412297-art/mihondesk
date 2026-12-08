package mihon.desktop.sync

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mihon.desktop.category.DesktopCategoryService
import mihon.desktop.history.DesktopHistoryService
import mihon.desktop.library.db.DesktopLibraryDatabaseFactory
import mihon.desktop.library.model.ChapterRecord
import mihon.desktop.library.model.HistoryRecord
import mihon.desktop.library.model.HistoryWithDetails
import mihon.desktop.library.model.MangaRecord
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

class SyncMutationTriggerTest {

    @TempDir
    lateinit var tempDir: Path

    private suspend fun awaitCount(counter: AtomicInteger, expected: Int) = withTimeout(5_000) {
        while (counter.get() < expected) delay(10)
    }

    @Test
    fun `category service invokes onChanged on create rename reorder assign and delete`(): Unit = runBlocking {
        val repo = DesktopLibraryDatabaseFactory.open(tempDir.resolve("category-trigger.db"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val triggers = AtomicInteger()
            val service = DesktopCategoryService(repo, repo, scope, onChanged = { triggers.incrementAndGet() })
            val mangaId = repo.insertManga(MangaRecord(sourceId = 1L, url = "/m", title = "Manga"))

            service.createCategory("   ")
            delay(100)
            triggers.get() shouldBe 0

            service.createCategory("Action")
            awaitCount(triggers, 1)
            val categoryId = withTimeout(5_000) {
                while (service.categories.value.isEmpty()) delay(10)
                service.categories.value.single().id
            }

            service.renameCategory(categoryId, "   ")
            delay(100)
            triggers.get() shouldBe 1

            service.renameCategory(categoryId, "Adventure")
            awaitCount(triggers, 2)

            service.reorderCategory(categoryId, 3L)
            awaitCount(triggers, 3)

            service.setMangaCategories(mangaId, listOf(categoryId))
            awaitCount(triggers, 4)

            service.deleteCategory(categoryId)
            awaitCount(triggers, 5)
            triggers.get() shouldBe 5
        } finally {
            scope.cancel()
            repo.close()
        }
    }

    @Test
    fun `history service invokes onChanged on delete restore and clearAll`(): Unit = runBlocking {
        val repo = DesktopLibraryDatabaseFactory.open(tempDir.resolve("history-trigger.db"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val triggers = AtomicInteger()
            val service = DesktopHistoryService(repo, repo, scope, onChanged = { triggers.incrementAndGet() })
            val mangaId = repo.insertManga(MangaRecord(sourceId = 1L, url = "/m", title = "Manga"))
            val chapterId = repo.insertChapter(ChapterRecord(mangaId = mangaId, url = "/c1", name = "Ch 1"))
            repo.upsertHistory(HistoryRecord(chapterId = chapterId, lastRead = 1_000L, readDuration = 50L))

            service.deleteItem(chapterId)
            awaitCount(triggers, 1)

            service.restoreItem(
                HistoryWithDetails(
                    chapterId = chapterId,
                    mangaId = mangaId,
                    mangaTitle = "Manga",
                    mangaThumbnailUrl = null,
                    mangaSourceId = 1L,
                    chapterName = "Ch 1",
                    chapterNumber = 1.0,
                    lastPageRead = 0L,
                    read = false,
                    lastRead = 1_000L,
                    readDuration = 50L,
                ),
            )
            awaitCount(triggers, 2)

            service.clearAll()
            awaitCount(triggers, 3)
            triggers.get() shouldBe 3
        } finally {
            scope.cancel()
            repo.close()
        }
    }
}
