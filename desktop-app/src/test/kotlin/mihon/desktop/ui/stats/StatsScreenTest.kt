package mihon.desktop.ui.stats

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.stats.CategoryStatItem
import mihon.desktop.stats.DesktopStatsData
import mihon.desktop.stats.GenreStatItem
import mihon.desktop.stats.OverviewStats
import mihon.desktop.stats.ReadingProgressDistribution
import mihon.desktop.stats.StatusDistribution
import mihon.desktop.stats.TrackerStats
import mihon.desktop.ui.MihonDesktopTheme
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class StatsScreenTest {

    @Test
    fun `renders overview kpis, distributions, genres, categories and trackers`() = runComposeUiTest {
        var refreshed = false
        var openedHistory = false
        val data = DesktopStatsData(
            overview = OverviewStats(
                libraryMangaCount = 24,
                completedMangaCount = 9,
                formattedReadDuration = "12h 30m",
                totalChapterCount = 400,
                readChapterCount = 300,
                unreadChapterCount = 100,
                readPercentage = 75f,
            ),
            statuses = StatusDistribution(ongoingCount = 10, completedCount = 9, onHiatusCount = 5),
            progress = ReadingProgressDistribution(unreadCount = 4, inProgressCount = 11, finishedCount = 9),
            topGenres = listOf(GenreStatItem("Action", 14, 58.3f), GenreStatItem("Fantasy", 8, 33.3f)),
            categories = listOf(CategoryStatItem("Favorites", 12)),
            tracking = TrackerStats(trackedMangaCount = 15, meanScore = 8.6, trackerCount = 2),
        )

        setContent {
            MihonDesktopTheme {
                Box(Modifier.requiredSize(1024.dp, 800.dp)) {
                    StatsScreen(
                        data = data,
                        onRefresh = { refreshed = true },
                        onOpenHistory = { openedHistory = true },
                    )
                }
            }
        }

        onNodeWithTag(STATS_SCREEN_TEST_TAG).assertExists()
        onNodeWithText("24").assertExists()
        onNodeWithText("12h 30m").assertExists()
        onNodeWithText("300 / 400").assertExists()
        onNodeWithText("75%").assertExists()
        onNodeWithText("Action").performScrollTo().assertExists()
        onNodeWithText("#1").assertExists()
        onNodeWithText("Favorites").performScrollTo().assertExists()
        onNodeWithText("8.6 ★").performScrollTo().assertExists()

        onNodeWithTag("stats-open-history").performClick()
        openedHistory shouldBe true

        onNodeWithTag("stats-refresh-button").performClick()
        refreshed shouldBe true
    }

    @Test
    fun `renders loading indicator when stats are loading`() = runComposeUiTest {
        setContent {
            MihonDesktopTheme {
                Box(Modifier.requiredSize(800.dp, 600.dp)) {
                    StatsScreen(data = DesktopStatsData(isLoading = true), onRefresh = {})
                }
            }
        }

        onNodeWithTag(STATS_SCREEN_TEST_TAG).assertExists()
        onNodeWithTag("stats-refresh-button").assertDoesNotExist()
    }
}
