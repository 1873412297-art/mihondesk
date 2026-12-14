package mihon.desktop.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.image.CustomCoverManager
import mihon.desktop.library.model.MangaReaderSettingsOverride
import mihon.desktop.logging.runSuspendCatching
import mihon.desktop.platform.ScreenAwakeController
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.desktop.reader.ReaderChapterBookmarkStore
import mihon.desktop.reader.input.ClickRegionPolicy
import mihon.desktop.reader.input.ReaderInputMapper
import mihon.desktop.ui.shortcut.DesktopKeyBindingStore
import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReaderPan
import mihon.reader.session.ReaderAction
import mihon.reader.session.ReaderLoadState
import mihon.reader.session.ReaderSession
import mihon.reader.session.ReaderState

/** Observable state and non-input actions for one open reader screen. */
internal class ReaderScreenState(
    val session: ReaderSession,
    val settingsStore: DesktopReaderSettingsStore?,
    val readerSettingsOverride: MangaReaderSettingsOverride?,
    val strings: DesktopStrings,
    val scope: CoroutineScope,
    val density: Density,
    val keyBindingStore: DesktopKeyBindingStore?,
    var chapterTitle: String,
    var chapterBookmarked: Boolean,
    val bookmarkStore: ReaderChapterBookmarkStore?,
    var pageActionTargetProvider: (PageDescriptor, Int) -> ReaderPageActionTarget,
    val pageActionHandler: ReaderPageActionHandler?,
    val pageImageStore: ReaderPageImageStore?,
    val customCoverManager: CustomCoverManager?,
    knownPageSizes: Map<PageId, PageSize>,
    var chapterCatalog: List<ReaderChapterTransitionChapter>,
    var previousChapter: ReaderChapterTransitionChapter?,
    var nextChapter: ReaderChapterTransitionChapter?,
    var currentChapter: ReaderChapterTransitionChapter?,
    var currentChapterDownloaded: Boolean,
    val doubleTapZoom: Float,
    var hasPreviousChapter: Boolean,
    var hasNextChapter: Boolean,
    var onBack: () -> Unit,
    var onFullscreen: () -> Unit,
    var onBorderless: () -> Unit,
    var onEscape: () -> Boolean,
    var onPreviousChapter: () -> Unit,
    var onNextChapter: () -> Unit,
    var onChapterSelected: ((Long) -> Unit)?,
    var onChapterBookmarkChanged: (Boolean) -> Unit,
    var onSaveMangaOverride: ((MangaReaderSettingsOverride?) -> Unit)? = null,
) {
    var knownPageSizes by mutableStateOf(knownPageSizes)
    var mangaOverride by mutableStateOf(readerSettingsOverride)
    var settings by mutableStateOf(session.state.value.toDesktopSettings().withOverride(readerSettingsOverride))
    var overlayVisibility by mutableStateOf(ReaderOverlayVisibilityState())
    val chromeHideRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    var showSettings by mutableStateOf(false)
    var showChapterDrawer by mutableStateOf(false)
    var autoScrolling by mutableStateOf(false)
    var autoScrollHudTick by mutableStateOf(0)
    var spreadHudTick by mutableStateOf(0)
    var spreadHudMessage by mutableStateOf<String?>(null)
    var showShortcuts by mutableStateOf(false)
    var closing by mutableStateOf(false)
    var pressChromeTarget by mutableStateOf<Boolean?>(null)
    val panAccumulator = ReaderPanAccumulator()
    var livePan by mutableStateOf<ReaderPan?>(null)
    fun effectivePan(): ReaderPan = livePan ?: session.state.value.pan
    fun commitLivePan() {
        val pending = livePan ?: return
        livePan = null
        session.dispatch(ReaderAction.SetPan(pending))
    }
    val clickPolicy: ClickRegionPolicy get() = ClickRegionPolicy.from(settings.clickRegions)
    val inputMapper = ReaderInputMapper()
    val touchPan = mihon.desktop.reader.input.ReaderTouchPanTracker()
    val swipe = mihon.desktop.reader.input.ReaderSwipeTracker()
    val focusRequester = FocusRequester()
    val decodedPageSizes = mutableStateMapOf<PageId, PageSize>()
    val pageSizeSink = ReaderPageSizeSink { pageId, size ->
        if (decodedPageSizes[pageId] != size) {
            decodedPageSizes[pageId] = size
            session.dispatch(ReaderAction.SetPageIntrinsicSize(pageId, size.width, size.height))
        }
    }
    val effectivePageSizes: Map<PageId, PageSize> by derivedStateOf {
        if (decodedPageSizes.isEmpty()) knownPageSizes else knownPageSizes + decodedPageSizes
    }
    var sizeChapterId by mutableStateOf<Long?>(null)
    val imageStore = pageImageStore ?: ReaderPageImageStore()
    val effectivePageActionHandler = pageActionHandler
        ?: defaultReaderPageActionHandler(imageStore, customCoverManager, strings.text(UiText.SavePageImage))
    val effectiveBookmarkStore = bookmarkStore ?: settingsStore?.bookmarkStore()
    var pageActionsTarget by mutableStateOf<ReaderPageActionTarget?>(null)
    var pageActionMessage by mutableStateOf<String?>(null)
    var chapterTransition by mutableStateOf<ReaderChapterTransition?>(null)
    val hasInteractiveOverlay: Boolean
        get() = showSettings ||
            showShortcuts ||
            showChapterDrawer ||
            pageActionsTarget != null ||
            chapterTransition != null
    var pendingExternalChapterDirection by mutableStateOf<ReaderChapterTransitionDirection?>(null)
    var pendingChapterDirection by mutableStateOf<ReaderChapterTransitionDirection?>(null)
    var skipArrivalTransition by mutableStateOf(false)
    var navigatingFromChapterId by mutableStateOf<Long?>(null)
    var lastTransitionDirection by mutableStateOf(ReaderChapterTransitionDirection.NEXT)
    var lastReadyState by mutableStateOf<ReaderState?>(null)
    var showDelayedLoading by mutableStateOf(false)
    var chapterTransitionZIndex by mutableStateOf(0f)
    var observedChapterId by mutableStateOf(session.state.value.chapterId)
    var bookmarked by mutableStateOf(chapterBookmarked)
    var acknowledgedIndicator by mutableStateOf(-1 to 0L)
    var pageIndicatorIndex by mutableStateOf<Int?>(null)
    val pageIndicatorAlpha = Animatable(0f)
    var zoomHudVisible by mutableStateOf(false)
    var lastZoom by mutableStateOf(session.state.value.zoom)
    var acknowledgedFlashPage by mutableStateOf(-1 to 0L)
    var isPageFlashing by mutableStateOf(false)
    val screenAwake = ScreenAwakeController()

    fun markReadingInput() {
        overlayVisibility = reduceReaderOverlayVisibility(overlayVisibility, ReaderOverlayEvent.ReadingInput)
        chromeHideRequests.tryEmit(Unit)
    }

    /** The single F11 toggle; the reader setting picks OS fullscreen or a borderless window. */
    fun toggleImmersive() {
        if (settings.immersiveBorderless) onBorderless() else onFullscreen()
    }

    fun applySettings(
        updated: DesktopReaderSettings,
        saveAsGlobal: Boolean = onSaveMangaOverride == null,
    ) {
        val saveOverride = onSaveMangaOverride
        if (saveAsGlobal || saveOverride == null) {
            settingsStore?.save(updated)
            settings = if (saveOverride != null) updated.withOverride(mangaOverride) else updated
            dispatchLiveSettings(settings)
            return
        }
        val globalBase = settingsStore?.load() ?: DesktopReaderSettings()
        val newOverride = updated.toMangaOverride(globalBase, mangaOverride)
        mangaOverride = newOverride
        settings = updated
        saveOverride.invoke(newOverride)
        dispatchLiveSettings(updated)
    }

    fun followGlobalSettings() {
        val globalBase = settingsStore?.load() ?: DesktopReaderSettings()
        mangaOverride = null
        settings = globalBase
        onSaveMangaOverride?.invoke(null)
        dispatchLiveSettings(globalBase)
    }

    fun globalSettingsSnapshot(): DesktopReaderSettings =
        settingsStore?.load() ?: settings

    private fun dispatchLiveSettings(target: DesktopReaderSettings) {
        session.dispatch(ReaderAction.ChangeMode(target.mode))
        session.dispatch(ReaderAction.SetScaleMode(target.scaleMode))
        session.dispatch(ReaderAction.SetCoverOffset(target.coverOffset))
        session.dispatch(ReaderAction.SetDualPageSplit(target.dualPageSplit))
        session.dispatch(ReaderAction.SetDualPageRotateToFit(target.dualPageRotateToFit))
    }

    fun transitionChapterInfo(chapterId: Long? = session.state.value.chapterId): ReaderChapterTransitionChapter {
        val catalogChapter = chapterId?.let { id -> chapterCatalog.firstOrNull { it.id == id } }
        if (catalogChapter != null) return catalogChapter
        val explicit = currentChapter
        return when {
            explicit != null && (chapterId == null || explicit.id == chapterId) -> explicit
            explicit != null -> explicit.copy(id = chapterId)
            else -> ReaderChapterTransitionChapter(
                id = chapterId,
                title = chapterTitle,
                downloaded = currentChapterDownloaded,
            )
        }
    }

    fun buildChapterTransition(
        direction: ReaderChapterTransitionDirection,
        chapterId: Long? = session.state.value.chapterId,
    ): ReaderChapterTransition {
        val current = transitionChapterInfo(chapterId)
        val currentState = session.state.value
        val previousFallback = previousChapter ?: if (currentState.hasPreviousChapter) {
            ReaderChapterTransitionChapter(title = strings.readerPreviousChapter)
        } else {
            null
        }
        val nextFallback = nextChapter ?: if (currentState.hasNextChapter) {
            ReaderChapterTransitionChapter(title = strings.readerNextChapter)
        } else {
            null
        }
        return readerChapterTransition(
            direction = direction,
            current = current,
            chapters = chapterCatalog,
            previous = previousFallback,
            next = nextFallback,
            settings = settings,
        )
    }

    fun closeAndThen(afterClose: () -> Unit) {
        if (closing) return
        closing = true
        if (session.state.value.loadState is ReaderLoadState.Loading ||
            session.state.value.loadState is ReaderLoadState.Idle
        ) {
            session.cancelWithoutFlush()
            afterClose()
            return
        }
        scope.launch {
            runCatching { withContext(Dispatchers.Default) { session.closeAndFlush() } }
                .onFailure {
                    mihon.desktop.logging.DesktopLogger.debug("Reader", "Session close/flush failed", it)
                }
            afterClose()
        }
    }

    fun navigateExternalChapter(direction: ReaderChapterTransitionDirection, targetChapterId: Long? = null) {
        // Opening the next chapter on this session flushes progress. Closing first would
        // destroy the viewer and cancel the pages already warming for the boundary.
        val currentChapterId = session.state.value.chapterId
        if (targetChapterId == null && currentChapterId != null && navigatingFromChapterId == currentChapterId) {
            return
        }
        navigatingFromChapterId = currentChapterId
        lastTransitionDirection = direction
        val chapterSelected = onChapterSelected
        val resolvedTargetId = targetChapterId ?: if (chapterCatalog.isNotEmpty() && chapterSelected != null) {
            buildChapterTransition(direction).target?.id
        } else {
            null
        }
        val useChapterSelected = resolvedTargetId != null &&
            chapterSelected != null &&
            (direction == ReaderChapterTransitionDirection.NEXT || resolvedTargetId != previousChapter?.id)
        skipArrivalTransition = true
        scope.launch {
            runCatching { withContext(Dispatchers.Default) { session.flushProgress() } }
                .onFailure {
                    mihon.desktop.logging.DesktopLogger.debug("Reader", "Session flush failed", it)
                }
            if (useChapterSelected && chapterSelected != null) {
                chapterSelected(resolvedTargetId)
            } else {
                when (direction) {
                    ReaderChapterTransitionDirection.PREVIOUS -> onPreviousChapter()
                    ReaderChapterTransitionDirection.NEXT -> onNextChapter()
                }
            }
        }
    }

    fun openPageActions() {
        val current = session.state.value
        val page = current.pages.getOrNull(current.selectedIndex) ?: return
        pageActionsTarget = pageActionTargetProvider(page, current.selectedIndex)
    }

    fun runPageAction(
        target: ReaderPageActionTarget,
        block: suspend (ReaderPageActionHandler, ReaderPageActionTarget) -> Boolean,
    ) {
        pageActionsTarget = null
        scope.launch {
            val success = runSuspendCatching { block(effectivePageActionHandler, target) }.getOrDefault(false)
            if (!success) pageActionMessage = strings.text(UiText.PageActionFailed)
        }
    }

    fun toggleChapterBookmark() {
        val chapterId = session.state.value.chapterId ?: return
        val updated = !bookmarked
        bookmarked = updated
        effectiveBookmarkStore?.setBookmarked(chapterId, updated)
        onChapterBookmarkChanged(updated)
    }

    fun openChapter(direction: ReaderChapterTransitionDirection) {
        navigateExternalChapter(direction)
    }

    /** Keyboard chapter jumps are silently ignored at the first/last chapter, like the disabled chrome buttons. */
    fun requestChapter(direction: ReaderChapterTransitionDirection) {
        val current = session.state.value
        val available = when (direction) {
            ReaderChapterTransitionDirection.PREVIOUS -> current.hasPreviousChapter || hasPreviousChapter
            ReaderChapterTransitionDirection.NEXT -> current.hasNextChapter || hasNextChapter
        }
        if (available) openChapter(direction)
    }
}
