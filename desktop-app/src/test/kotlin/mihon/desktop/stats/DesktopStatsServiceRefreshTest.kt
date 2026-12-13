package mihon.desktop.stats

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mihon.desktop.library.db.DesktopLibraryDatabaseFactory
import mihon.desktop.library.model.MangaRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DesktopStatsServiceRefreshTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `later refreshes keep the loaded stats visible and never fall back to loading`() = runBlocking {
        val repo = DesktopLibraryDatabaseFactory.open(tempDir.resolve("stats.db"))
        try {
            repo.insertManga(MangaRecord(sourceId = 1L, url = "/m/1", title = "One", favorite = true))
            val service = DesktopStatsService(repo)
            assertTrue(service.stats.value.isLoading)

            service.refresh()
            val first = service.stats.value
            assertFalse(first.isLoading)
            assertEquals(1, first.overview.libraryMangaCount)

            val emissions = mutableListOf<DesktopStatsData>()
            val collector = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                service.stats.collect { emissions += it }
            }
            service.refresh() // unchanged library
            repo.insertManga(MangaRecord(sourceId = 1L, url = "/m/2", title = "Two", favorite = true))
            service.refresh() // changed library
            collector.cancel()

            assertTrue(emissions.none { it.isLoading }, "a refresh after the first load must not show loading")
            // Unchanged data is not re-emitted (no recomposition); the change swaps in place.
            assertEquals(listOf(1, 2), emissions.map { it.overview.libraryMangaCount })
        } finally {
            repo.close()
        }
    }
}
