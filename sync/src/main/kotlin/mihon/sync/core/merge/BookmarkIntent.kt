package mihon.sync.core.merge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Bookmark state of one chapter across devices: "keep a bookmark unless someone deliberately
 * removed it later".
 *
 * Mirrors [ReadIntent]'s CRDT design using the chapter's memo JSON keys [BOOKMARK_AT] and
 * [UNBOOKMARK_AT]. Both timestamps only ever grow, so merging them with max() converges in any
 * order. The chapter stays bookmarked when its newest bookmark is newer than its newest deliberate
 * unbookmark.
 *
 * Legacy data without these keys falls back to OR semantics (`existing.bookmark || incoming.bookmark`):
 * a bookmarked chapter counts from at least its modification time (or 1), and with no recorded
 * unbookmark anywhere, bookmarked on either side remains bookmarked.
 */
object BookmarkIntent {
    const val BOOKMARK_AT = "sync_bookmark_at"
    const val UNBOOKMARK_AT = "sync_unbookmark_at"

    /** One side of a merge: the chapter's bookmark flag, modification time, and memo JSON. */
    data class Side(val bookmark: Boolean, val lastModifiedAt: Long, val memoJson: String?)

    /**
     * [bookmarkAt] and [unbookmarkAt] are the newest times either side *recorded*; only those go
     * back into the memo so merging legacy data without intents leaves its memo untouched.
     */
    data class Merged(val bookmark: Boolean, val bookmarkAt: Long, val unbookmarkAt: Long)

    fun merge(a: Side, b: Side): Merged {
        val newestBookmark = maxOf(effectiveBookmarkAt(a), effectiveBookmarkAt(b))
        val unbookmarkAt = maxOf(timeOf(a.memoJson, UNBOOKMARK_AT), timeOf(b.memoJson, UNBOOKMARK_AT))
        return Merged(
            bookmark = newestBookmark > 0 && newestBookmark > unbookmarkAt,
            bookmarkAt = maxOf(timeOf(a.memoJson, BOOKMARK_AT), timeOf(b.memoJson, BOOKMARK_AT)),
            unbookmarkAt = unbookmarkAt,
        )
    }

    /** The time this side last saw the chapter bookmarked; 0 when it never did. */
    fun effectiveBookmarkAt(side: Side): Long {
        val recorded = timeOf(side.memoJson, BOOKMARK_AT)
        return if (side.bookmark) maxOf(recorded, side.lastModifiedAt, 1L) else recorded
    }

    /** Records a deliberate bookmark/unbookmark made at [at]; times only ever grow. */
    fun stamp(memoJson: String?, bookmark: Boolean, at: Long): String {
        val key = if (bookmark) BOOKMARK_AT else UNBOOKMARK_AT
        return withTimes(memoJson, mapOf(key to maxOf(timeOf(memoJson, key), at)))
    }

    /** Writes merged times into [memoJson]; returns it unchanged when it already holds them. */
    fun withMerged(memoJson: String?, merged: Merged): String {
        if (timeOf(memoJson, BOOKMARK_AT) == merged.bookmarkAt &&
            timeOf(memoJson, UNBOOKMARK_AT) == merged.unbookmarkAt
        ) {
            return memoJson ?: "{}"
        }
        return withTimes(memoJson, mapOf(BOOKMARK_AT to merged.bookmarkAt, UNBOOKMARK_AT to merged.unbookmarkAt))
    }

    fun timeOf(memoJson: String?, key: String): Long {
        if (memoJson.isNullOrBlank()) return 0L
        return try {
            Json.decodeFromString<JsonObject>(memoJson)[key]?.jsonPrimitive?.longOrNull ?: 0L
        } catch (_: IllegalArgumentException) {
            0L // Unreadable memo: no recorded intent, which falls back to the bookmark flag.
        }
    }

    private fun withTimes(memoJson: String?, times: Map<String, Long>): String {
        val root = try {
            if (memoJson.isNullOrBlank()) JsonObject(emptyMap()) else Json.decodeFromString<JsonObject>(memoJson)
        } catch (_: IllegalArgumentException) {
            JsonObject(emptyMap()) // An unreadable memo is replaced rather than kept half-written.
        }
        val updated = root.toMutableMap()
        times.forEach { (key, time) -> if (time > 0) updated[key] = JsonPrimitive(time) }
        return JsonObject(updated).toString()
    }
}
