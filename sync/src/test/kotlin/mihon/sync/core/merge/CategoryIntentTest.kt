package mihon.sync.core.merge

import io.kotest.matchers.shouldBe
import mihon.sync.core.model.AndroidBackupManga
import org.junit.jupiter.api.Test

class CategoryIntentTest {
    @Test
    fun `stamp records sync_categories_at and only grows monotonically`() {
        val stamped1 = CategoryIntent.stamp("""{"sync_device_id":"devA"}""", 200L)
        CategoryIntent.timeOf(stamped1) shouldBe 200L
        SyncMergePolicy.extractDeviceIdFromMemoJson(stamped1) shouldBe "devA"

        val stampedOlder = CategoryIntent.stamp(stamped1, 150L)
        CategoryIntent.timeOf(stampedOlder) shouldBe 200L

        val stampedNewer = CategoryIntent.stamp(stamped1, 350L)
        CategoryIntent.timeOf(stampedNewer) shouldBe 350L
    }

    @Test
    fun `effectiveTime uses recorded timestamp or falls back to lastModifiedAt`() {
        val stamped = CategoryIntent.stamp("{}", 400L)
        CategoryIntent.effectiveTime(stamped, fallbackLastModifiedAt = 900L) shouldBe 400L
        CategoryIntent.effectiveTime("{}", fallbackLastModifiedAt = 900L) shouldBe 900L
        CategoryIntent.effectiveTime("not-json", fallbackLastModifiedAt = 900L) shouldBe 900L
    }

    @Test
    fun `mergeManga preserves newer sync_categories_at even when other side wins lastModifiedAt`() {
        val local = AndroidBackupManga(
            source = 1L,
            url = "/m1",
            title = "Local",
            lastModifiedAt = 500L,
            memo = CategoryIntent.stamp("""{"sync_device_id":"devA"}""", 100L).encodeToByteArray(),
        )
        val remote = AndroidBackupManga(
            source = 1L,
            url = "/m1",
            title = "Remote",
            lastModifiedAt = 300L,
            memo = CategoryIntent.stamp("""{"sync_device_id":"devB"}""", 250L).encodeToByteArray(),
        )

        val merged = SyncMergePolicy.mergeManga(local, "devA", remote, "devB")
        merged.title shouldBe "Local"
        CategoryIntent.timeOf(merged.memo.decodeToString()) shouldBe 250L
    }
}
