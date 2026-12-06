package mihon.desktop.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import mihon.desktop.library.model.LibraryChapter
import mihon.desktop.library.model.MangaDetails
import mihon.desktop.ui.MihonDesktopTheme
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class MangaDetailProgressStripTest {

    private fun manga() = MangaDetails(
        7L,
        107L,
        "/7",
        "Progress Manga",
        null,
        "Author",
        "Description",
        "[]",
        1L,
        null,
        true,
        0L,
        0L,
        0L,
        "ALWAYS_UPDATE",
        0L,
        null,
        "[]",
        0L,
        "",
        true,
        "{}",
        emptyList(),
    )

    private fun chapter(id: Long, read: Boolean) = LibraryChapter(
        id = id,
        mangaId = 7L,
        url = "/$id",
        name = "Chapter $id",
        scanlator = null,
        read = read,
        bookmark = false,
        lastPageRead = 0L,
        dateFetch = 0L,
        dateUpload = 0L,
        chapterNumber = id.toDouble(),
        sourceOrder = id,
        lastModifiedAt = 0L,
        version = 0L,
        memoJson = "{}",
    )

    @Test
    fun `renders accurate reading progress percentage and ratio`() = runComposeUiTest {
        val state = MangaDetailUiState(
            manga = manga(),
            chapters = listOf(
                chapter(1L, read = true),
                chapter(2L, read = true),
                chapter(3L, read = false),
                chapter(4L, read = false),
            ),
            downloadedChapterIds = setOf(1L, 3L),
            loading = false,
        )

        setContent {
            MihonDesktopTheme {
                Box(Modifier.requiredSize(960.dp, 800.dp)) {
                    MangaDetailScreen(state = state, onBack = {})
                }
            }
        }

        onNodeWithTag("manga-detail-progress-strip").assertExists()
        onNodeWithTag("manga-detail-progress-percent").assertTextEquals("50%")
        onNodeWithText("2 / 4").assertExists()
    }

    @Test
    fun `hides progress strip when chapter list is empty`() = runComposeUiTest {
        val state = MangaDetailUiState(
            manga = manga(),
            chapters = emptyList(),
            loading = false,
        )

        setContent {
            MihonDesktopTheme {
                Box(Modifier.requiredSize(960.dp, 800.dp)) {
                    MangaDetailScreen(state = state, onBack = {})
                }
            }
        }

        onNodeWithTag("manga-detail-progress-strip").assertDoesNotExist()
    }
}
