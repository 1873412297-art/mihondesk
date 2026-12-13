package mihon.desktop.preferences

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class EnableAnimationsPreferenceTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun enableAnimationsDefaultsTrueAndSurvivesReload() {
        val file = tempDir.resolve("preferences.properties")
        DesktopPreferenceStore(file).load().enableAnimations shouldBe true
        DesktopPreferenceStore(file).save(DesktopPreferences(enableAnimations = false))
        DesktopPreferenceStore(file).load().enableAnimations shouldBe false
    }
}
