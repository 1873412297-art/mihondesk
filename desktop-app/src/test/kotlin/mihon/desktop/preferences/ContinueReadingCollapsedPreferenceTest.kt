package mihon.desktop.preferences

import io.kotest.matchers.shouldBe
import mihon.desktop.ui.library.ContinueReadingCollapse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class ContinueReadingCollapsedPreferenceTest {

    @Test
    fun collapsedDefaultsFalseAndSurvivesReload(@TempDir dir: Path) {
        val file = dir.resolve("preferences.properties")
        DesktopPreferenceStore(file).load().continueReadingCollapsed shouldBe false
        DesktopPreferenceStore(file).updatePreferences { it.copy(continueReadingCollapsed = true) }
        DesktopPreferenceStore(file).load().continueReadingCollapsed shouldBe true
    }

    @Test
    fun sessionStateIsSeededFromAndWrittenBackToTheStore(@TempDir dir: Path) {
        val file = dir.resolve("preferences.properties")
        val store = DesktopPreferenceStore(file)
        val collapse = ContinueReadingCollapse(store.load().continueReadingCollapsed) { value ->
            store.updatePreferences { it.copy(continueReadingCollapsed = value) }
        }
        collapse.collapsed.value = true
        // A restart builds a new session from a fresh store.
        val restarted = ContinueReadingCollapse(DesktopPreferenceStore(file).load().continueReadingCollapsed)
        restarted.collapsed.value shouldBe true
    }

    @Test
    fun unchangedValuesAreNotWrittenAgain() {
        var writes = 0
        val collapse = ContinueReadingCollapse(initial = true) { writes++ }
        collapse.collapsed.value = true
        writes shouldBe 0
        collapse.collapsed.value = false
        writes shouldBe 1
    }
}
