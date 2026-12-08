package mihon.desktop.library.db

import mihon.desktop.library.model.ChapterRecord
import mihon.sync.core.merge.BookmarkIntent
import mihon.sync.core.merge.ReadIntent

/**
 * Called for every chapter write made by the app (detail page, batch actions, update feed,
 * backup import). When the read or bookmark flag flips, records when it happened in the memo so
 * sync can tell a deliberate unread/unbookmark from a device that simply has not seen the flag
 * yet ([ReadIntent], [BookmarkIntent]), and bumps lastModifiedAt so the change is exported at all.
 *
 * Sync's own apply path writes merged rows directly and never comes through here.
 */
internal fun ChapterRecord.stampSyncIntents(stored: ChapterRecord?, now: Long): ChapterRecord {
    if (stored == null) return this
    val readChanged = stored.read != read
    val bookmarkChanged = stored.bookmark != bookmark
    if (!readChanged && !bookmarkChanged) return this
    var updatedMemo = memoJson
    if (readChanged) {
        updatedMemo = ReadIntent.stamp(updatedMemo, read, now)
    }
    if (bookmarkChanged) {
        updatedMemo = BookmarkIntent.stamp(updatedMemo, bookmark, now)
    }
    return copy(
        memoJson = updatedMemo,
        lastModifiedAt = maxOf(lastModifiedAt, now),
    )
}
