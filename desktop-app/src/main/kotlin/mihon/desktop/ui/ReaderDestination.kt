package mihon.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.desktop.DesktopRuntime
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.library.model.MangaReaderSettings
import mihon.desktop.library.model.MangaReaderSettingsOverride
import mihon.desktop.library.model.readerSettingsOverride
import mihon.desktop.library.repository.LibraryMutationPort
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.logging.runSuspendCatching
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.reader.DesktopReaderHandle
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.desktop.reader.ReaderChapterBookmarkStore
import mihon.desktop.ui.library.toMangaRecord
import mihon.desktop.ui.reader.DecodedReaderPage
import mihon.desktop.ui.reader.PageSize
import mihon.desktop.ui.reader.PredecodedPageFrame
import mihon.desktop.ui.reader.ReaderChapterTransitionChapter
import mihon.desktop.ui.reader.ReaderScreen
import mihon.desktop.ui.shortcut.DesktopKeyBindingStore
import mihon.desktop.ui.shortcut.DesktopKeyBindings
import mihon.reader.model.PageId
import mihon.reader.session.ReaderLoadState

@Composable
internal fun ReaderDestination(
    destination: DesktopDestination.Reader,
    runtime: DesktopRuntime,
    mangaTitle: String,
    chapterTitle: String,
    onBack: () -> Unit,
    onOpenMangaDetails: () -> Unit,
    onFullscreen: () -> Unit,
    onBorderless: () -> Unit,
    onEscape: () -> Boolean,
    onPreviousChapter: () -> Unit = {},
    onNextChapter: () -> Unit = {},
    onChapterSelected: ((Long) -> Unit)? = null,
    hasPreviousChapter: Boolean = false,
    hasNextChapter: Boolean = false,
    mangaId: Long? = null,
    chapterCatalog: List<ReaderChapterTransitionChapter> = emptyList(),
    previousChapter: ReaderChapterTransitionChapter? = null,
    nextChapter: ReaderChapterTransitionChapter? = null,
    currentChapter: ReaderChapterTransitionChapter? = null,
    currentChapterDownloaded: Boolean = false,
    bookmarkStore: ReaderChapterBookmarkStore? = null,
    foreground: Boolean = true,
    landAtEnd: Boolean = false,
) {
    val strings = LocalStrings.current
    if (runtime.readerFactory == null) {
        Text(strings.readerUnavailable)
        return
    }
    var openContext by remember(mangaId) { mutableStateOf(ReaderOpenContext()) }
    LaunchedEffect(destination.chapterId, mangaId) {
        val resolved = withContext(Dispatchers.IO) {
            resolveReaderOpenContext(runtime, destination.chapterId, mangaId)
        }
        if (!openContext.ready ||
            openContext.mangaId != resolved.mangaId ||
            openContext.override != resolved.override
        ) {
            openContext = resolved
        }
    }
    val effectiveMangaId = openContext.mangaId
    val override = openContext.override
    if (!openContext.ready) {
        ReaderOpening(strings.readerOpeningChapter)
        return
    }
    val activeHandle = rememberReaderHandle(runtime, effectiveMangaId, override)
    OpenReaderChapter(activeHandle, destination.chapterId, landAtEnd)
    if (activeHandle == null) return ReaderOpening(strings.readerOpeningChapter)
    val activeSession = activeHandle.session
    val coroutineScope = rememberCoroutineScope()
    val onSaveMangaOverride: ((MangaReaderSettingsOverride?) -> Unit)? = remember(runtime, effectiveMangaId) {
        effectiveMangaId?.let { id ->
            { newOverride ->
                coroutineScope.launch(Dispatchers.IO) {
                    saveMangaReaderOverride(runtime, id, newOverride)
                }
            }
        }
    }
    val predecodePageFrame: suspend (PageId, Boolean) -> PredecodedPageFrame? = remember(activeHandle) {
        { pageId, cropBorders ->
            val frame = activeHandle.content.loadFrame(pageId, frameIndex = 0, cropBorders = cropBorders)
            PredecodedPageFrame(
                lease = frame.tile,
                size = PageSize(frame.metadata.width, frame.metadata.height),
            )
        }
    }
    ReaderScreen(
        session = activeSession,
        title = mangaTitle,
        chapterTitle = chapterTitle,
        settingsStore = remember(runtime.preferences) { DesktopReaderSettingsStore(runtime.preferences) },
        keyBindingStore = remember(runtime.preferences) { DesktopKeyBindingStore(runtime.preferences) },
        readerSettingsOverride = override,
        onSaveMangaOverride = onSaveMangaOverride,
        onBack = onBack,
        onOpenMangaDetails = onOpenMangaDetails,
        onFullscreen = onFullscreen,
        onBorderless = onBorderless,
        onEscape = onEscape,
        onPreviousChapter = onPreviousChapter,
        onNextChapter = onNextChapter,
        onChapterSelected = onChapterSelected,
        hasPreviousChapter = hasPreviousChapter,
        hasNextChapter = hasNextChapter,
        onRetryChapter = { activeSession.open(destination.chapterId) },
        mangaId = mangaId,
        chapterCatalog = chapterCatalog,
        previousChapter = previousChapter,
        nextChapter = nextChapter,
        currentChapter = currentChapter,
        currentChapterDownloaded = currentChapterDownloaded,
        bookmarkStore = bookmarkStore,
        foreground = foreground,
        pageContent = { page, _, modifier ->
            DecodedReaderPage(content = activeHandle.content, page = page, modifier = modifier)
        },
        predecodePageFrame = predecodePageFrame,
    )
}

private class ReaderOpenContext(
    val mangaId: Long? = null,
    val override: MangaReaderSettingsOverride? = null,
    val ready: Boolean = false,
)

private fun resolveReaderOpenContext(
    runtime: DesktopRuntime,
    chapterId: Long,
    mangaId: Long?,
): ReaderOpenContext {
    val effectiveMangaId = mangaId ?: runtime.library.chapterAsset(chapterId)?.mangaId
    val override = effectiveMangaId?.let { runtime.library.mangaSnapshot(it)?.readerSettingsOverride }
    return ReaderOpenContext(mangaId = effectiveMangaId, override = override, ready = true)
}

private suspend fun saveMangaReaderOverride(
    runtime: DesktopRuntime,
    mangaId: Long,
    override: MangaReaderSettingsOverride?,
) {
    runSuspendCatching {
        val current = runtime.library.mangaSnapshot(mangaId) ?: return@runSuspendCatching
        val updatedViewerFlags = MangaReaderSettings.encodeViewerFlags(
            current.viewerFlags,
            override?.readingMode,
        )
        val updatedMemo = MangaReaderSettings.encode(current.memoJson, override)
        val mutationPort: LibraryMutationPort = runtime.library
        mutationPort.updateManga(
            current.toMangaRecord().copy(
                viewerFlags = updatedViewerFlags,
                memoJson = updatedMemo,
            ),
        )
    }.onFailure {
        DesktopLogger.warn("ReaderDestination", "Failed to save manga reader settings override for $mangaId", it)
    }
}

@Composable
private fun rememberReaderHandle(
    runtime: DesktopRuntime,
    mangaId: Long?,
    initialOverride: MangaReaderSettingsOverride?,
): DesktopReaderHandle? {
    // Chapter changes and live override edits stay on this handle; only manga changes rebuild it.
    var readerHandle by remember(mangaId) { mutableStateOf<DesktopReaderHandle?>(null) }
    DisposableEffect(readerHandle) {
        val handle = readerHandle
        onDispose { handle?.session?.cancelWithoutFlush() }
    }
    LaunchedEffect(mangaId) {
        if (readerHandle != null) return@LaunchedEffect
        val factory = runtime.readerFactory ?: return@LaunchedEffect
        val handle = withContext(Dispatchers.Default) {
            factory.createHandle(
                isIncognito = runtime.preferences.load().incognitoMode,
                readerSettingsOverride = initialOverride,
            )
        }
        readerHandle = handle
    }
    return readerHandle
}

@Composable
private fun ReaderOpening(message: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Text(message)
    }
}

@Composable
private fun OpenReaderChapter(handle: DesktopReaderHandle?, chapterId: Long, atEnd: Boolean) {
    LaunchedEffect(handle, chapterId, atEnd) {
        if (handle == null) return@LaunchedEffect
        withContext(Dispatchers.Default) {
            val current = handle.session.state.value
            val alreadyOpen = current.chapterId == chapterId && current.loadState is ReaderLoadState.Ready &&
                (!atEnd || current.selectedIndex == current.pages.lastIndex)
            if (!alreadyOpen) handle.session.open(chapterId, atEnd)
        }
    }
}
