package mihon.sync.core.merge

import io.kotest.matchers.shouldBe
import mihon.sync.core.model.AndroidBackupChapter
import org.junit.jupiter.api.Test

class BookmarkIntentTest {
    private fun side(
        bookmark: Boolean,
        modified: Long = 0,
        bookmarkAt: Long = 0,
        unbookmarkAt: Long = 0,
    ): BookmarkIntent.Side {
        var memo = "{}"
        if (bookmarkAt > 0) memo = BookmarkIntent.stamp(memo, bookmark = true, at = bookmarkAt)
        if (unbookmarkAt > 0) memo = BookmarkIntent.stamp(memo, bookmark = false, at = unbookmarkAt)
        return BookmarkIntent.Side(bookmark, modified, memo)
    }

    @Test
    fun `without recorded intents bookmark on either side wins as legacy OR`() {
        BookmarkIntent.merge(side(true), side(false)).bookmark shouldBe true
        BookmarkIntent.merge(side(false), side(true)).bookmark shouldBe true
        BookmarkIntent.merge(side(false), side(false)).bookmark shouldBe false
    }

    @Test
    fun `a deliberate unbookmark made after bookmark wins`() {
        val merged = BookmarkIntent.merge(
            side(bookmark = true, modified = 100, bookmarkAt = 100),
            side(bookmark = false, modified = 200, unbookmarkAt = 200),
        )
        merged.bookmark shouldBe false
        merged.bookmarkAt shouldBe 100
        merged.unbookmarkAt shouldBe 200
    }

    @Test
    fun `re-bookmarking after a deliberate unbookmark wins`() {
        val merged = BookmarkIntent.merge(
            side(bookmark = true, modified = 300, bookmarkAt = 300),
            side(bookmark = false, modified = 200, unbookmarkAt = 200),
        )
        merged.bookmark shouldBe true
        merged.bookmarkAt shouldBe 300
        merged.unbookmarkAt shouldBe 200
    }

    @Test
    fun `a deliberate unbookmark beats a legacy bookmark without intent`() {
        BookmarkIntent.merge(
            side(bookmark = true, modified = 100),
            side(bookmark = false, modified = 200, unbookmarkAt = 200),
        ).bookmark shouldBe false
    }

    @Test
    fun `merge order does not matter`() {
        val sides = listOf(
            side(bookmark = true, modified = 100, bookmarkAt = 100),
            side(bookmark = false, modified = 200, unbookmarkAt = 200),
            side(bookmark = true, modified = 300, bookmarkAt = 300),
            side(bookmark = false, modified = 150, unbookmarkAt = 150),
        )
        fun fold(order: List<BookmarkIntent.Side>) = order.reduce { a, b ->
            val merged = BookmarkIntent.merge(a, b)
            BookmarkIntent.Side(
                merged.bookmark,
                maxOf(a.lastModifiedAt, b.lastModifiedAt),
                BookmarkIntent.withMerged("{}", merged),
            )
        }.bookmark

        val expected = fold(sides)
        expected shouldBe true
        fold(sides.reversed()) shouldBe expected
        fold(listOf(sides[2], sides[0], sides[3], sides[1])) shouldBe expected
    }

    @Test
    fun `mergeChapter preserves both ReadIntent and BookmarkIntent keys in memo`() {
        val existingMemo = BookmarkIntent.stamp(
            ReadIntent.stamp("{}", read = true, at = 100),
            bookmark = true,
            at = 100,
        )
        val incomingMemo = BookmarkIntent.stamp(
            ReadIntent.stamp("{}", read = false, at = 250),
            bookmark = false,
            at = 200,
        )
        val existing = AndroidBackupChapter(
            url = "c1",
            name = "Chapter 1",
            read = true,
            bookmark = true,
            lastPageRead = 12,
            lastModifiedAt = 100,
            memo = existingMemo.encodeToByteArray(),
        )
        val incoming = AndroidBackupChapter(
            url = "c1",
            name = "Chapter 1",
            read = false,
            bookmark = false,
            lastPageRead = 0,
            lastModifiedAt = 250,
            memo = incomingMemo.encodeToByteArray(),
        )

        val merged = SyncMergePolicy.mergeChapter(existing = existing, incoming = incoming)
        val mergedMemo = merged.memo.decodeToString()
        merged.read shouldBe false
        merged.bookmark shouldBe false
        ReadIntent.timeOf(mergedMemo, ReadIntent.READ_AT) shouldBe 100
        ReadIntent.timeOf(mergedMemo, ReadIntent.UNREAD_AT) shouldBe 250
        BookmarkIntent.timeOf(mergedMemo, BookmarkIntent.BOOKMARK_AT) shouldBe 100
        BookmarkIntent.timeOf(mergedMemo, BookmarkIntent.UNBOOKMARK_AT) shouldBe 200

        val reversed = SyncMergePolicy.mergeChapter(existing = incoming, incoming = existing)
        reversed.read shouldBe false
        reversed.bookmark shouldBe false
        BookmarkIntent.timeOf(reversed.memo.decodeToString(), BookmarkIntent.UNBOOKMARK_AT) shouldBe 200
    }
}
