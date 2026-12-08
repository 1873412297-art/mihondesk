package mihon.sync.core.merge

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Tracks when a manga's category assignment was last modified, stored in the manga's memo JSON
 * under [CATEGORIES_AT].
 *
 * Separating category-assignment timestamps from `manga.lastModifiedAt` lets sync merge category
 * membership by Last-Write-Wins without unrelated edits (such as reading a chapter) clobbering
 * newer category assignments.
 */
object CategoryIntent {
    const val CATEGORIES_AT = "sync_categories_at"

    /** Reads the recorded category-assignment timestamp from [memoJson], or 0 when absent/unreadable. */
    fun timeOf(memoJson: String?): Long {
        if (memoJson.isNullOrBlank()) return 0L
        return try {
            Json.decodeFromString<JsonObject>(memoJson)[CATEGORIES_AT]?.jsonPrimitive?.longOrNull ?: 0L
        } catch (_: IllegalArgumentException) {
            0L // Unreadable memo falls back to manga.lastModifiedAt at the call site.
        }
    }

    /**
     * Effective category-assignment timestamp: the recorded [CATEGORIES_AT] when present,
     * falling back to [fallbackLastModifiedAt] for legacy data written without [CATEGORIES_AT].
     */
    fun effectiveTime(memoJson: String?, fallbackLastModifiedAt: Long): Long {
        val recorded = timeOf(memoJson)
        return if (recorded > 0L) recorded else fallbackLastModifiedAt
    }

    /** Records a category-assignment update at [at] in [memoJson]; timestamps only ever grow. */
    fun stamp(memoJson: String?, at: Long): String {
        val next = maxOf(timeOf(memoJson), at)
        if (next <= 0L) return memoJson ?: "{}"
        val root = try {
            if (memoJson.isNullOrBlank()) JsonObject(emptyMap()) else Json.decodeFromString<JsonObject>(memoJson)
        } catch (_: IllegalArgumentException) {
            JsonObject(emptyMap()) // Replace unreadable memo rather than keeping corrupted JSON.
        }
        val updated = root.toMutableMap()
        updated[CATEGORIES_AT] = JsonPrimitive(next)
        return JsonObject(updated).toString()
    }

    /**
     * Preserves the newest [CATEGORIES_AT] from [existingMemoJson] and [incomingMemoJson] inside
     * [targetMemoJson]; returns [targetMemoJson] unchanged when neither side recorded one.
     */
    fun withMerged(targetMemoJson: String?, existingMemoJson: String?, incomingMemoJson: String?): String {
        val mergedAt = maxOf(timeOf(existingMemoJson), timeOf(incomingMemoJson))
        if (mergedAt <= 0L || timeOf(targetMemoJson) == mergedAt) {
            return targetMemoJson ?: "{}"
        }
        return stamp(targetMemoJson, mergedAt)
    }
}
