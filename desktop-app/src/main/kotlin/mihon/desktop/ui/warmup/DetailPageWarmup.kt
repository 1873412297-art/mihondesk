package mihon.desktop.ui.warmup

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import mihon.desktop.library.model.LibraryChapter
import mihon.desktop.library.model.MangaDetails
import mihon.desktop.navigation.LocalShellPageActive
import mihon.desktop.navigation.LocalShellPageWarming
import mihon.desktop.ui.common.BackdropImage
import mihon.desktop.ui.library.MangaDetailScreen
import mihon.desktop.ui.library.MangaDetailUiState

const val DETAIL_PAGE_WARMUP_TEST_TAG = "startup-detail-page-warmup"

/** Frames the loading view stays up, and the loaded layout stays up, before [DetailPageWarmup] is done. */
internal const val DETAIL_WARMUP_LOADING_FRAMES = 2
internal const val DETAIL_WARMUP_LOADED_FRAMES = 4

private const val DETAIL_WARMUP_ALPHA = 0.01f
private const val SAMPLE_CHAPTERS = 14

/**
 * Builds and draws a manga detail page once, off screen and invisible (1% alpha, under the active
 * page): the loading view, then the loaded layout (header, action row, chapter list, next-chapter
 * button) of a synthetic manga, plus the full-size blurred backdrop. This pays the first
 * composition, class loading, text shaping and shader costs of the first real detail open at idle.
 * The page is inactive ([LocalShellPageActive] = false), takes no pointer input and no focus, and
 * has no-op actions. [onDone] fires after the last frame; the caller then removes it.
 */
@Composable
fun DetailPageWarmup(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val currentOnDone = rememberUpdatedState(onDone)
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repeat(DETAIL_WARMUP_LOADING_FRAMES) { withFrameNanos { } }
        loaded = true
        repeat(DETAIL_WARMUP_LOADED_FRAMES) { withFrameNanos { } }
        currentOnDone.value()
    }
    val backdrop = remember { warmupBitmap() }
    val state = remember(loaded) { if (loaded) sampleLoadedState() else MangaDetailUiState(loading = true) }
    CompositionLocalProvider(
        LocalShellPageActive provides false,
        LocalShellPageWarming provides true,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .graphicsLayer { alpha = DETAIL_WARMUP_ALPHA }
                .clearAndSetSemantics { testTag = DETAIL_PAGE_WARMUP_TEST_TAG }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        }
                    }
                }
                .focusProperties { onEnter = { cancelFocusChange() } }
                .focusGroup(),
        ) {
            Box(Modifier.fillMaxWidth().height(320.dp).clipToBounds()) {
                BackdropImage(backdrop, instant = true, fadingAlpha = { 1f })
            }
            MangaDetailScreen(state = state, onBack = {}, showBack = true, modifier = Modifier.fillMaxSize())
        }
    }
}

internal fun sampleLoadedState(): MangaDetailUiState {
    val manga = MangaDetails(
        id = WARMUP_MANGA_ID,
        sourceId = 0L,
        url = "/warmup",
        title = "示例漫画 Warmup Sample",
        artist = "作者",
        author = "作者",
        description = "这是一个用于预热详情页的示例简介。 Sample description for the detail warmup.",
        genreJson = "[\"动作\",\"冒险\",\"Fantasy\"]",
        status = 1L,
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
    val chapters = (1..SAMPLE_CHAPTERS).map { n ->
        LibraryChapter(
            id = n.toLong(),
            mangaId = WARMUP_MANGA_ID,
            url = "/warmup/$n",
            name = "第 $n 话 Chapter $n",
            scanlator = if (n % 2 == 0) "汉化组" else null,
            read = n <= 3,
            bookmark = n == 5,
            lastPageRead = 0L,
            dateFetch = 0L,
            dateUpload = 1_700_000_000_000L + n * 86_400_000L,
            chapterNumber = n.toDouble(),
            sourceOrder = (SAMPLE_CHAPTERS - n).toLong(),
            lastModifiedAt = 0L,
            version = 0L,
            memoJson = "{}",
        )
    }
    return MangaDetailUiState(manga = manga, chapters = chapters, allChapters = chapters)
}

/** Never a real manga id (ids are positive), so nothing is looked up or cached under it. */
private const val WARMUP_MANGA_ID = -1L
