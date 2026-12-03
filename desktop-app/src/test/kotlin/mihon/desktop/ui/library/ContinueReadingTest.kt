package mihon.desktop.ui.library

import io.kotest.matchers.shouldBe
import mihon.desktop.library.model.LibraryChapter
import mihon.desktop.library.model.LibraryManga
import org.junit.jupiter.api.Test

class ContinueReadingTest {

    @Test
    fun `next chapter is the first unread one in reading order`() {
        val chapters = listOf(
            chapter(id = 3, number = 3.0, read = false),
            chapter(id = 1, number = 1.0, read = true),
            chapter(id = 2, number = 2.0, read = false),
        )

        nextChapterToRead(chapters)?.id shouldBe 2L
    }

    @Test
    fun `source order breaks ties between equal chapter numbers`() {
        val chapters = listOf(
            chapter(id = 11, number = 5.0, read = false, sourceOrder = 2),
            chapter(id = 10, number = 5.0, read = false, sourceOrder = 1),
        )

        nextChapterToRead(chapters)?.id shouldBe 10L
    }

    @Test
    fun `fully read manga reopens the last chapter and empty manga has none`() {
        val chapters = listOf(chapter(id = 1, number = 1.0, read = true), chapter(id = 2, number = 2.0, read = true))

        nextChapterToRead(chapters)?.id shouldBe 2L
        nextChapterToRead(emptyList()) shouldBe null
    }

    @Test
    fun `newest-first source order advances from read chapters 1 and 2 to chapter 3`() {
        val chapters = listOf(
            chapter(id = 5, number = 5.0, read = false, sourceOrder = 0),
            chapter(id = 4, number = 4.0, read = false, sourceOrder = 1),
            chapter(id = 3, number = 3.0, read = false, sourceOrder = 2),
            chapter(id = 2, number = 2.0, read = true, sourceOrder = 3),
            chapter(id = 1, number = 1.0, read = true, sourceOrder = 4),
        )

        chaptersInReadingOrder(chapters).map { it.id } shouldBe listOf(1L, 2L, 3L, 4L, 5L)
        nextChapterToRead(chapters)?.id shouldBe 3L
    }

    @Test
    fun `unnumbered extras stay anchored at their relative chronological slots`() {
        // Newest-first source: Ch 4 (0), Bonus (1), Ch 3 (2), Extra (3), Ch 2 (4), Ch 1 (5)
        // Chronological reading order: Ch 1, Ch 2, Extra, Ch 3, Bonus, Ch 4
        val chapters = listOf(
            chapter(id = 4, number = 4.0, read = false, sourceOrder = 0),
            chapter(id = 99, number = -1.0, read = false, sourceOrder = 1),
            chapter(id = 3, number = 3.0, read = false, sourceOrder = 2),
            chapter(id = 98, number = -1.0, read = false, sourceOrder = 3),
            chapter(id = 2, number = 2.0, read = true, sourceOrder = 4),
            chapter(id = 1, number = 1.0, read = true, sourceOrder = 5),
        )

        chaptersInReadingOrder(chapters).map { it.id } shouldBe listOf(1L, 2L, 98L, 3L, 99L, 4L)
        nextChapterToRead(chapters)?.id shouldBe 98L
    }

    @Test
    fun `all unnumbered chapters default to newest-first Mihon source order`() {
        val chapters = listOf(
            chapter(id = 3, number = -1.0, read = false, sourceOrder = 0),
            chapter(id = 2, number = -1.0, read = false, sourceOrder = 1),
            chapter(id = 1, number = -1.0, read = true, sourceOrder = 2),
        )

        chaptersInReadingOrder(chapters).map { it.id } shouldBe listOf(1L, 2L, 3L)
        nextChapterToRead(chapters)?.id shouldBe 2L
    }

    @Test
    fun `partially read unread chapter takes priority and picks most recently modified`() {
        val chapters = listOf(
            chapter(id = 3, number = 3.0, read = false, sourceOrder = 0, lastPageRead = 4L, lastModifiedAt = 100L),
            chapter(id = 2, number = 2.0, read = false, sourceOrder = 1, lastPageRead = 8L, lastModifiedAt = 250L),
            chapter(id = 1, number = 1.0, read = false, sourceOrder = 2, lastPageRead = 0L, lastModifiedAt = 300L),
        )

        nextChapterToRead(chapters)?.id shouldBe 2L
    }

    @Test
    fun `button only shows outside selection mode for manga with unread chapters`() {
        showsContinueReading(manga(unread = 3), isSelectionMode = false) shouldBe true
        showsContinueReading(manga(unread = 3), isSelectionMode = true) shouldBe false
        showsContinueReading(manga(unread = 0), isSelectionMode = false) shouldBe false
    }

    private fun manga(unread: Long) = LibraryManga(
        id = 1,
        sourceId = 1,
        url = "/m",
        title = "Manga",
        thumbnailUrl = null,
        chapterCount = 5,
        unreadCount = unread,
    )

    private fun chapter(
        id: Long,
        number: Double,
        read: Boolean,
        sourceOrder: Long = id,
        lastPageRead: Long = 0L,
        lastModifiedAt: Long = 0L,
    ) = LibraryChapter(
        id = id,
        mangaId = 1,
        url = "/c/$id",
        name = "Chapter $id",
        scanlator = null,
        read = read,
        bookmark = false,
        lastPageRead = lastPageRead,
        dateFetch = 0,
        dateUpload = 0,
        chapterNumber = number,
        sourceOrder = sourceOrder,
        lastModifiedAt = lastModifiedAt,
        version = 0,
        memoJson = "{}",
    )
}
