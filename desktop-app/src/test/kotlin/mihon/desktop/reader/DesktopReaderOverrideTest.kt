package mihon.desktop.reader

import io.kotest.matchers.shouldBe
import mihon.desktop.library.model.MangaReaderSettingsOverride
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.reader.layout.DualPageSplit
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class DesktopReaderOverrideTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `dualPageSeamless defaults to true and round trips through store`() {
        val file = tempDir.resolve("seamless.properties")
        val store = DesktopReaderSettingsStore(DesktopPreferenceStore(file))

        store.load().dualPageSeamless shouldBe true

        store.save(DesktopReaderSettings(dualPageSeamless = false))
        DesktopReaderSettingsStore(DesktopPreferenceStore(file)).load().dualPageSeamless shouldBe false
        Files.readString(file).contains("reader.v1.dual-page-seamless=false") shouldBe true
    }

    @Test
    fun `withOverride applies all per-manga fields`() {
        val base = DesktopReaderSettings()
        val override = MangaReaderSettingsOverride(
            readingMode = ReadingMode.WEBTOON,
            scaleMode = ScaleMode.FIT_HEIGHT,
            dualPageSplit = DualPageSplit.NEVER,
            dualPageRotateToFit = true,
            dualPageSeamless = false,
            coverOffset = true,
            cropBorders = true,
            cropBordersWebtoon = true,
            webtoonMaxWidth = 960,
            webtoonSidePadding = 15,
            preloadPages = 8,
        )

        val effective = base.withOverride(override)
        effective.mode shouldBe ReadingMode.WEBTOON
        effective.scaleMode shouldBe ScaleMode.FIT_HEIGHT
        effective.dualPageSplit shouldBe DualPageSplit.NEVER
        effective.dualPageRotateToFit shouldBe true
        effective.dualPageSeamless shouldBe false
        effective.coverOffset shouldBe true
        effective.cropBorders shouldBe true
        effective.cropBordersWebtoon shouldBe true
        effective.webtoonMaxWidth shouldBe 960
        effective.webtoonSidePadding shouldBe 15
        effective.preloadPages shouldBe 8
    }

    @Test
    fun `toMangaOverride stores only differing or previously overridden fields and returns null when matching`() {
        val globalBase = DesktopReaderSettings(mode = ReadingMode.SINGLE_LTR, scaleMode = ScaleMode.FIT_WIDTH)

        globalBase.toMangaOverride(globalBase) shouldBe null

        val changedMode = globalBase.copy(mode = ReadingMode.WEBTOON)
        val firstOverride = changedMode.toMangaOverride(globalBase)
        firstOverride shouldBe MangaReaderSettingsOverride(readingMode = ReadingMode.WEBTOON)

        // When another field differs, previously overridden fields stay explicitly overridden even if reverted
        val changedScaleAndRevertedMode = globalBase.copy(scaleMode = ScaleMode.FIT_HEIGHT)
        val secondOverride = changedScaleAndRevertedMode.toMangaOverride(globalBase, firstOverride)
        secondOverride shouldBe MangaReaderSettingsOverride(
            readingMode = ReadingMode.SINGLE_LTR,
            scaleMode = ScaleMode.FIT_HEIGHT,
        )

        // When all fields match globalBase, toMangaOverride returns null
        globalBase.toMangaOverride(globalBase, secondOverride) shouldBe null
    }
}
