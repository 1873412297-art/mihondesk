package mihon.desktop.preferences

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DesktopPreferenceStoreSnapshotTest {
    @Test
    fun `snapshot matches per-key reads and is an immutable point-in-time copy`(@TempDir tempDir: Path) {
        val file = tempDir.resolve("prefs.properties")
        val store = DesktopPreferenceStore(file)
        store.update {
            setProperty("extension.source.enabled.1", "false")
            setProperty("extension.source.preference.1.mirror", "b")
        }

        val snapshot = store.snapshotProperties()
        snapshot["extension.source.enabled.1"] shouldBe store.property("extension.source.enabled.1")
        snapshot["extension.source.preference.1.mirror"] shouldBe "b"
        snapshot.keys.forEach { key -> snapshot[key] shouldBe store.property(key) }

        store.update { setProperty("extension.source.enabled.1", "true") }
        snapshot["extension.source.enabled.1"] shouldBe "false"
        store.snapshotProperties()["extension.source.enabled.1"] shouldBe "true"
    }

    @Test
    fun `snapshot sees writes made by another store instance on the same file`(@TempDir tempDir: Path) {
        val file = tempDir.resolve("prefs.properties")
        val reader = DesktopPreferenceStore(file)
        reader.snapshotProperties() shouldBe emptyMap()

        DesktopPreferenceStore(file).update { setProperty("extension.incognito.ext.one", "true") }

        reader.snapshotProperties()["extension.incognito.ext.one"] shouldBe "true"
    }
}
