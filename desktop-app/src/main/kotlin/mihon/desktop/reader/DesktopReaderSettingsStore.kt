package mihon.desktop.reader

import mihon.desktop.library.model.MangaReaderSettingsOverride
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode
import mihon.reader.prefetch.PrefetchPolicy
import mihon.reader.session.ReaderSettings

enum class ReaderColorFilter {
    NONE,
    INVERT,
    GRAYSCALE,
    INVERT_GRAYSCALE,
    SEPIA,
    NIGHT,
    CUSTOM,
}

enum class ReaderBackgroundColor {
    DARK_GRAY,
    BLACK,
    WHITE,
    WARM_CREAM,
}

enum class ReaderPageTransition {
    NONE,
    FADE,
    SLIDE,
}

/** Versioned desktop-only reader preferences, kept separate from the portable reader-core API. */
data class DesktopReaderSettings(
    val mode: ReadingMode = ReadingMode.SINGLE_LTR,
    val coverOffset: Boolean = false,
    val scaleMode: ScaleMode = ScaleMode.FIT_WIDTH,
    val clickRegions: ClickRegions = ClickRegions(),
    val wheelBehavior: ReaderWheelBehavior = ReaderWheelBehavior.PAGE_NAVIGATION,
    val lastWindowMode: ReaderWindowMode = ReaderWindowMode.NORMAL,
    val colorFilter: ReaderColorFilter = ReaderColorFilter.NONE,
    val backgroundColor: ReaderBackgroundColor = ReaderBackgroundColor.DARK_GRAY,
    val cropBorders: Boolean = false,
    val cropBordersWebtoon: Boolean = false,
    val webtoonMaxWidth: Int = 800,
    val webtoonSidePadding: Int = 0,
    val alwaysShowChapterTransition: Boolean = false,
    val skipReadChapters: Boolean = false,
    val skipFilteredChapters: Boolean = true,
    val skipDuplicateChapters: Boolean = false,
    val preloadPages: Int = PrefetchPolicy.AHEAD_PAGES,
    val keepScreenOn: Boolean = true,
    val pageFlash: Boolean = false,
    val webtoonPreventDownsizing: Boolean = false,
    val webtoonDoubleTapZoom: Boolean = true,
    val customHue: Int = 0,
    val customBrightness: Int = 0,
    val customContrast: Int = 0,
    val dimmingPercent: Int = 100,
    val pageTransition: ReaderPageTransition = ReaderPageTransition.NONE,
    val dualPageSplit: mihon.reader.layout.DualPageSplit = mihon.reader.layout.DualPageSplit.WIDE,
    val dualPageRotateToFit: Boolean = false,
    val dualPageSeamless: Boolean = true,
    /** What the single F11 "immersive" toggle does: true = borderless window, false = OS fullscreen. */
    val immersiveBorderless: Boolean = false,
    /** Continuous-mode auto-scroll speed in dp per second. */
    val autoScrollSpeed: Int = AutoScrollController.DEFAULT_DP_PER_SECOND,
    /** Paged-mode auto-page-turn interval in seconds. */
    val autoPageIntervalSeconds: Int = AutoPageTurnPolicy.DEFAULT_INTERVAL_SECONDS,
) {
    fun toCoreSettings(): ReaderSettings = ReaderSettings(
        mode = mode,
        coverOffset = coverOffset,
        scaleMode = scaleMode,
        dualPageSplit = dualPageSplit,
        dualPageRotateToFit = dualPageRotateToFit,
    )

    fun withOverride(override: MangaReaderSettingsOverride?): DesktopReaderSettings {
        if (override == null || override.isEmpty) return this
        return copy(
            mode = override.readingMode ?: mode,
            scaleMode = override.scaleMode ?: scaleMode,
            dualPageSplit = override.dualPageSplit ?: dualPageSplit,
            dualPageRotateToFit = override.dualPageRotateToFit ?: dualPageRotateToFit,
            dualPageSeamless = override.dualPageSeamless ?: dualPageSeamless,
            coverOffset = override.coverOffset ?: coverOffset,
            cropBorders = override.cropBorders ?: cropBorders,
            cropBordersWebtoon = override.cropBordersWebtoon ?: cropBordersWebtoon,
            webtoonMaxWidth = override.webtoonMaxWidth ?: webtoonMaxWidth,
            webtoonSidePadding = override.webtoonSidePadding ?: webtoonSidePadding,
            preloadPages = override.preloadPages ?: preloadPages,
        )
    }

    fun toMangaOverride(
        baseGlobal: DesktopReaderSettings,
        previous: MangaReaderSettingsOverride? = null,
    ): MangaReaderSettingsOverride? {
        val allMatchGlobal = mode == baseGlobal.mode &&
            scaleMode == baseGlobal.scaleMode &&
            dualPageSplit == baseGlobal.dualPageSplit &&
            dualPageRotateToFit == baseGlobal.dualPageRotateToFit &&
            dualPageSeamless == baseGlobal.dualPageSeamless &&
            coverOffset == baseGlobal.coverOffset &&
            cropBorders == baseGlobal.cropBorders &&
            cropBordersWebtoon == baseGlobal.cropBordersWebtoon &&
            webtoonMaxWidth == baseGlobal.webtoonMaxWidth &&
            webtoonSidePadding == baseGlobal.webtoonSidePadding &&
            preloadPages == baseGlobal.preloadPages
        if (allMatchGlobal) return null
        return MangaReaderSettingsOverride(
            readingMode = mode.takeIf { it != baseGlobal.mode || previous?.readingMode != null },
            scaleMode = scaleMode.takeIf { it != baseGlobal.scaleMode || previous?.scaleMode != null },
            dualPageSplit = dualPageSplit.takeIf {
                it != baseGlobal.dualPageSplit || previous?.dualPageSplit != null
            },
            dualPageRotateToFit = dualPageRotateToFit.takeIf {
                it != baseGlobal.dualPageRotateToFit || previous?.dualPageRotateToFit != null
            },
            dualPageSeamless = dualPageSeamless.takeIf {
                it != baseGlobal.dualPageSeamless || previous?.dualPageSeamless != null
            },
            coverOffset = coverOffset.takeIf { it != baseGlobal.coverOffset || previous?.coverOffset != null },
            cropBorders = cropBorders.takeIf { it != baseGlobal.cropBorders || previous?.cropBorders != null },
            cropBordersWebtoon = cropBordersWebtoon.takeIf {
                it != baseGlobal.cropBordersWebtoon || previous?.cropBordersWebtoon != null
            },
            webtoonMaxWidth = webtoonMaxWidth.takeIf {
                it != baseGlobal.webtoonMaxWidth || previous?.webtoonMaxWidth != null
            },
            webtoonSidePadding = webtoonSidePadding.takeIf {
                it != baseGlobal.webtoonSidePadding || previous?.webtoonSidePadding != null
            },
            preloadPages = preloadPages.takeIf { it != baseGlobal.preloadPages || previous?.preloadPages != null },
        ).takeUnless { it.isEmpty }
    }
}

/**
 * Persistence edge for the chapter bookmark toggle shown in the reader chrome.
 *
 * The reader screen accepts any implementation so the application can back it with the library
 * repository. [DesktopReaderSettingsStore.bookmarkStore] provides a desktop-local fallback.
 */
interface ReaderChapterBookmarkStore {
    fun isBookmarked(chapterId: Long): Boolean

    fun setBookmarked(chapterId: Long, bookmarked: Boolean)
}

data class ClickRegions(
    val leftAction: ReaderClickAction = ReaderClickAction.PREVIOUS,
    val centerAction: ReaderClickAction = ReaderClickAction.TOGGLE_CHROME,
    val rightAction: ReaderClickAction = ReaderClickAction.NEXT,
    val leftEndPercent: Int = 25,
    val centerEndPercent: Int = 75,
) {
    init {
        require(leftEndPercent in 1 until centerEndPercent) { "left click region must precede the center region" }
        require(centerEndPercent in 2..99) { "center click region must end before 100" }
    }
}

enum class ReaderClickAction { PREVIOUS, TOGGLE_CHROME, NEXT, NONE }

enum class ReaderWheelBehavior { PAGE_NAVIGATION, SCROLL }

enum class ReaderWindowMode { NORMAL, FULLSCREEN, BORDERLESS }

class DesktopReaderSettingsStore(private val preferences: DesktopPreferenceStore) {

    fun loadEffective(override: MangaReaderSettingsOverride? = null): DesktopReaderSettings =
        load().withOverride(override)

    fun load(): DesktopReaderSettings {
        val defaults = DesktopReaderSettings()
        return readDisplay(defaults).let(::readWebtoon).let(::readColors)
    }

    private fun readClickRegions(defaults: ClickRegions): ClickRegions = runCatching {
        ClickRegions(
            leftAction = enumOrDefault(preferences.property(LEFT_ACTION), defaults.leftAction),
            centerAction = enumOrDefault(preferences.property(CENTER_ACTION), defaults.centerAction),
            rightAction = enumOrDefault(preferences.property(RIGHT_ACTION), defaults.rightAction),
            leftEndPercent = preferences.property(LEFT_END)?.toIntOrNull() ?: defaults.leftEndPercent,
            centerEndPercent = preferences.property(CENTER_END)?.toIntOrNull() ?: defaults.centerEndPercent,
        )
    }
        // ClickRegions validates its bounds; a hand-edited file with overlapping regions falls back
        // to the default layout rather than leaving the reader without tap zones.
        .getOrDefault(defaults)

    private fun readDisplay(defaults: DesktopReaderSettings): DesktopReaderSettings = defaults.copy(
        mode = enumOrDefault(preferences.property(MODE), defaults.mode),
        coverOffset = preferences.property(COVER_OFFSET)?.toBooleanStrictOrNull() ?: defaults.coverOffset,
        scaleMode = enumOrDefault(preferences.property(SCALE), defaults.scaleMode),
        clickRegions = readClickRegions(defaults.clickRegions),
        wheelBehavior = enumOrDefault(preferences.property(WHEEL), defaults.wheelBehavior),
        lastWindowMode = enumOrDefault(preferences.property(WINDOW), defaults.lastWindowMode),
        pageTransition = enumOrDefault(preferences.property(PAGE_TRANSITION), defaults.pageTransition),
        dualPageSplit = enumOrDefault(preferences.property(DUAL_PAGE_SPLIT), defaults.dualPageSplit),
        dualPageRotateToFit = preferences.property(DUAL_PAGE_ROTATE_TO_FIT)?.toBooleanStrictOrNull()
            ?: defaults.dualPageRotateToFit,
        dualPageSeamless = preferences.property(DUAL_PAGE_SEAMLESS)?.toBooleanStrictOrNull()
            ?: defaults.dualPageSeamless,
        keepScreenOn = preferences.property(KEEP_SCREEN_ON)?.toBooleanStrictOrNull() ?: defaults.keepScreenOn,
        pageFlash = preferences.property(PAGE_FLASH)?.toBooleanStrictOrNull() ?: defaults.pageFlash,
        preloadPages = preferences.property(PRELOAD_PAGES)?.toIntOrNull()
            ?.coerceIn(DesktopPreloadPolicy.MIN_PRELOAD_PAGES, DesktopPreloadPolicy.MAX_PRELOAD_PAGES)
            ?: defaults.preloadPages,
    )

    private fun readWebtoon(defaults: DesktopReaderSettings): DesktopReaderSettings = defaults.copy(
        cropBorders = preferences.property(CROP_BORDERS)?.toBooleanStrictOrNull() ?: defaults.cropBorders,
        immersiveBorderless = preferences.property(IMMERSIVE_BORDERLESS)?.toBooleanStrictOrNull()
            ?: defaults.immersiveBorderless,
        cropBordersWebtoon = preferences.property(CROP_BORDERS_WEBTOON)?.toBooleanStrictOrNull()
            ?: defaults.cropBordersWebtoon,
        webtoonMaxWidth = preferences.property(WEBTOON_MAX_WIDTH)?.toIntOrNull() ?: defaults.webtoonMaxWidth,
        autoScrollSpeed = (preferences.property(AUTO_SCROLL_SPEED)?.toIntOrNull() ?: defaults.autoScrollSpeed)
            .coerceIn(AutoScrollController.MIN_DP_PER_SECOND, AutoScrollController.MAX_DP_PER_SECOND),
        autoPageIntervalSeconds = AutoPageTurnPolicy.clamp(
            preferences.property(AUTO_PAGE_INTERVAL)?.toIntOrNull() ?: defaults.autoPageIntervalSeconds,
        ),
        webtoonSidePadding = preferences.property(WEBTOON_SIDE_PADDING)?.toIntOrNull()
            ?: defaults.webtoonSidePadding,
        webtoonPreventDownsizing = preferences.property(WEBTOON_PREVENT_DOWNSIZING)?.toBooleanStrictOrNull()
            ?: defaults.webtoonPreventDownsizing,
        webtoonDoubleTapZoom = preferences.property(WEBTOON_DOUBLE_TAP_ZOOM)?.toBooleanStrictOrNull()
            ?: defaults.webtoonDoubleTapZoom,
        alwaysShowChapterTransition = preferences.property(ALWAYS_SHOW_CHAPTER_TRANSITION)
            ?.toBooleanStrictOrNull() ?: defaults.alwaysShowChapterTransition,
        skipReadChapters = preferences.property(SKIP_READ)?.toBooleanStrictOrNull() ?: defaults.skipReadChapters,
        skipFilteredChapters = preferences.property(SKIP_FILTERED)?.toBooleanStrictOrNull()
            ?: defaults.skipFilteredChapters,
        skipDuplicateChapters = preferences.property(SKIP_DUPLICATE)?.toBooleanStrictOrNull()
            ?: defaults.skipDuplicateChapters,
    )

    private fun readColors(defaults: DesktopReaderSettings): DesktopReaderSettings = defaults.copy(
        colorFilter = enumOrDefault(preferences.property(COLOR_FILTER), defaults.colorFilter),
        backgroundColor = enumOrDefault(preferences.property(BG_COLOR), defaults.backgroundColor),
        customHue = preferences.property(CUSTOM_HUE)?.toIntOrNull()
            ?.coerceIn(0, 360) ?: defaults.customHue,
        customBrightness = preferences.property(CUSTOM_BRIGHTNESS)?.toIntOrNull()
            ?.coerceIn(-100, 100) ?: defaults.customBrightness,
        customContrast = preferences.property(CUSTOM_CONTRAST)?.toIntOrNull()
            ?.coerceIn(-100, 100) ?: defaults.customContrast,
        dimmingPercent = preferences.property(DIMMING_PERCENT)?.toIntOrNull()
            ?.coerceIn(20, 100) ?: defaults.dimmingPercent,
    )

    fun save(settings: DesktopReaderSettings) {
        preferences.update {
            setProperty(MODE, settings.mode.name)
            setProperty(COVER_OFFSET, settings.coverOffset.toString())
            setProperty(SCALE, settings.scaleMode.name)
            setProperty(LEFT_ACTION, settings.clickRegions.leftAction.name)
            setProperty(CENTER_ACTION, settings.clickRegions.centerAction.name)
            setProperty(RIGHT_ACTION, settings.clickRegions.rightAction.name)
            setProperty(LEFT_END, settings.clickRegions.leftEndPercent.toString())
            setProperty(CENTER_END, settings.clickRegions.centerEndPercent.toString())
            setProperty(WHEEL, settings.wheelBehavior.name)
            setProperty(WINDOW, settings.lastWindowMode.name)
            setProperty(COLOR_FILTER, settings.colorFilter.name)
            setProperty(BG_COLOR, settings.backgroundColor.name)
            setProperty(CROP_BORDERS, settings.cropBorders.toString())
            setProperty(CROP_BORDERS_WEBTOON, settings.cropBordersWebtoon.toString())
            setProperty(IMMERSIVE_BORDERLESS, settings.immersiveBorderless.toString())
            setProperty(WEBTOON_MAX_WIDTH, settings.webtoonMaxWidth.toString())
            setProperty(AUTO_SCROLL_SPEED, settings.autoScrollSpeed.toString())
            setProperty(AUTO_PAGE_INTERVAL, settings.autoPageIntervalSeconds.toString())
            setProperty(WEBTOON_SIDE_PADDING, settings.webtoonSidePadding.toString())
            setProperty(ALWAYS_SHOW_CHAPTER_TRANSITION, settings.alwaysShowChapterTransition.toString())
            setProperty(SKIP_READ, settings.skipReadChapters.toString())
            setProperty(SKIP_FILTERED, settings.skipFilteredChapters.toString())
            setProperty(SKIP_DUPLICATE, settings.skipDuplicateChapters.toString())
            setProperty(PRELOAD_PAGES, settings.preloadPages.toString())
            setProperty(KEEP_SCREEN_ON, settings.keepScreenOn.toString())
            setProperty(PAGE_FLASH, settings.pageFlash.toString())
            setProperty(WEBTOON_PREVENT_DOWNSIZING, settings.webtoonPreventDownsizing.toString())
            setProperty(WEBTOON_DOUBLE_TAP_ZOOM, settings.webtoonDoubleTapZoom.toString())
            setProperty(CUSTOM_HUE, settings.customHue.toString())
            setProperty(CUSTOM_BRIGHTNESS, settings.customBrightness.toString())
            setProperty(CUSTOM_CONTRAST, settings.customContrast.toString())
            setProperty(DIMMING_PERCENT, settings.dimmingPercent.toString())
            setProperty(PAGE_TRANSITION, settings.pageTransition.name)
            setProperty(DUAL_PAGE_SPLIT, settings.dualPageSplit.name)
            setProperty(DUAL_PAGE_ROTATE_TO_FIT, settings.dualPageRotateToFit.toString())
            setProperty(DUAL_PAGE_SEAMLESS, settings.dualPageSeamless.toString())
        }
    }

    fun isChapterBookmarked(chapterId: Long): Boolean =
        preferences.property(bookmarkKey(chapterId))?.toBooleanStrictOrNull() ?: false

    fun setChapterBookmarked(chapterId: Long, bookmarked: Boolean) {
        val key = bookmarkKey(chapterId)
        preferences.update {
            if (bookmarked) {
                setProperty(key, true.toString())
            } else {
                remove(key)
            }
        }
    }

    fun bookmarkStore(): ReaderChapterBookmarkStore = object : ReaderChapterBookmarkStore {
        override fun isBookmarked(chapterId: Long): Boolean = isChapterBookmarked(chapterId)

        override fun setBookmarked(chapterId: Long, bookmarked: Boolean) =
            setChapterBookmarked(chapterId, bookmarked)
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(value: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == value } ?: default

    private fun bookmarkKey(chapterId: Long): String = "$BOOKMARK_PREFIX$chapterId"

    private companion object {
        const val BOOKMARK_PREFIX = "reader.bookmark.chapter."
        const val MODE = "reader.v1.mode"
        const val COVER_OFFSET = "reader.v1.cover-offset"
        const val SCALE = "reader.v1.scale"
        const val LEFT_ACTION = "reader.v1.click.left-action"
        const val CENTER_ACTION = "reader.v1.click.center-action"
        const val RIGHT_ACTION = "reader.v1.click.right-action"
        const val LEFT_END = "reader.v1.click.left-end"
        const val CENTER_END = "reader.v1.click.center-end"
        const val WHEEL = "reader.v1.wheel"
        const val WINDOW = "reader.v1.window"
        const val COLOR_FILTER = "reader.v1.color-filter"
        const val BG_COLOR = "reader.v1.background-color"
        const val CROP_BORDERS = "reader.v1.crop-borders"
        const val CROP_BORDERS_WEBTOON = "reader.v1.crop-borders-webtoon"
        const val IMMERSIVE_BORDERLESS = "reader.v1.immersive-borderless"
        const val WEBTOON_MAX_WIDTH = "reader.v1.webtoon-max-width"
        const val AUTO_SCROLL_SPEED = "reader.v1.auto-scroll-speed"
        const val AUTO_PAGE_INTERVAL = "reader.v1.auto-page-interval"
        const val WEBTOON_SIDE_PADDING = "reader.v1.webtoon-side-padding"
        const val ALWAYS_SHOW_CHAPTER_TRANSITION = "reader.v1.always-show-chapter-transition"
        const val SKIP_READ = "reader.v1.skip-read"
        const val SKIP_FILTERED = "reader.v1.skip-filtered"
        const val SKIP_DUPLICATE = "reader.v1.skip-duplicate"
        const val PRELOAD_PAGES = "reader.v1.preload-pages"
        const val KEEP_SCREEN_ON = "reader.v1.keep-screen-on"
        const val PAGE_FLASH = "reader.v1.page-flash"
        const val WEBTOON_PREVENT_DOWNSIZING = "reader.v1.webtoon-prevent-downsizing"
        const val WEBTOON_DOUBLE_TAP_ZOOM = "reader.v1.webtoon-double-tap-zoom"
        const val CUSTOM_HUE = "reader.v1.custom-hue"
        const val CUSTOM_BRIGHTNESS = "reader.v1.custom-brightness"
        const val CUSTOM_CONTRAST = "reader.v1.custom-contrast"
        const val DIMMING_PERCENT = "reader.v1.dimming-percent"
        const val PAGE_TRANSITION = "reader.v1.page-transition"
        const val DUAL_PAGE_SPLIT = "reader.v1.dual-page-split"
        const val DUAL_PAGE_ROTATE_TO_FIT = "reader.v1.dual-page-rotate-to-fit"
        const val DUAL_PAGE_SEAMLESS = "reader.v1.dual-page-seamless"
    }
}
