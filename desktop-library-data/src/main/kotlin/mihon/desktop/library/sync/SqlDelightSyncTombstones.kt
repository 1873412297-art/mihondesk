package mihon.desktop.library.sync

import mihon.desktop.library.db.LibraryQueries
import mihon.desktop.library.db.toMangaRecord
import mihon.sync.core.model.EntityType
import mihon.sync.core.model.Tombstone
import java.util.Locale

internal object TombstoneKeys {
    fun category(name: String): String = name.lowercase(Locale.ROOT)

    fun manga(sourceId: Long, url: String): String = "$sourceId:$url"

    fun history(sourceId: Long, mangaUrl: String, chapterUrl: String): String =
        "$sourceId:$mangaUrl::$chapterUrl"

    fun tracking(sourceId: Long, mangaUrl: String, trackerId: Long): String =
        "$sourceId:$mangaUrl::$trackerId"
}

internal data class ParsedMangaKey(val sourceId: Long, val url: String)
internal data class ParsedHistoryKey(val sourceId: Long, val mangaUrl: String, val chapterUrl: String)
internal data class ParsedTrackingKey(val sourceId: Long, val mangaUrl: String, val trackerId: Long)

internal fun parseMangaKey(key: String): ParsedMangaKey? {
    val sep = key.indexOf(':')
    if (sep <= 0) return null
    val sourceId = key.substring(0, sep).toLongOrNull() ?: return null
    return ParsedMangaKey(sourceId, key.substring(sep + 1))
}

internal fun parseHistoryKey(key: String): ParsedHistoryKey? {
    val sep = key.lastIndexOf("::")
    if (sep <= 0) return null
    val manga = parseMangaKey(key.substring(0, sep)) ?: return null
    return ParsedHistoryKey(manga.sourceId, manga.url, key.substring(sep + 2))
}

internal fun parseTrackingKey(key: String): ParsedTrackingKey? {
    val sepIdx = key.lastIndexOf("::")
    val (prefix, suffix) = if (sepIdx > 0) {
        key.substring(0, sepIdx) to key.substring(sepIdx + 2)
    } else {
        val hashIdx = key.lastIndexOf('#')
        if (hashIdx <= 0) return null
        key.substring(0, hashIdx) to key.substring(hashIdx + 1)
    }
    val manga = parseMangaKey(prefix) ?: return null
    val trackerId = suffix.toLongOrNull() ?: return null
    return ParsedTrackingKey(manga.sourceId, manga.url, trackerId)
}

internal fun applyTombstones(queries: LibraryQueries, tombstones: List<Tombstone>) {
    if (tombstones.isEmpty()) return
    val categoryTimestamps = queries.selectCategoryTimestamps().executeAsList()
        .associate { it.category_id to it.last_modified_at }
    for (tombstone in tombstones) {
        when (tombstone.entityType) {
            EntityType.CATEGORY -> applyCategoryTombstone(queries, tombstone, categoryTimestamps)
            EntityType.MANGA -> applyMangaTombstone(queries, tombstone)
            EntityType.HISTORY -> applyHistoryTombstone(queries, tombstone)
            EntityType.TRACKING -> applyTrackingTombstone(queries, tombstone)
            EntityType.CHAPTER -> Unit
        }
    }
}

private fun applyCategoryTombstone(
    queries: LibraryQueries,
    tombstone: Tombstone,
    categoryTimestamps: Map<Long, Long>,
) {
    val category = queries.selectCategoryByName(tombstone.entityKey).executeAsOneOrNull() ?: return
    val localModifiedAt = categoryTimestamps[category.id] ?: 0L
    if (tombstone.deletedAt >= localModifiedAt) {
        queries.deleteCategory(category.id)
    }
}

private fun applyMangaTombstone(queries: LibraryQueries, tombstone: Tombstone) {
    val parsed = parseMangaKey(tombstone.entityKey) ?: return
    val manga = queries.selectMangaByIdentity(parsed.sourceId, parsed.url)
        .executeAsOneOrNull()?.toMangaRecord() ?: return
    if (tombstone.deletedAt < manga.lastModifiedAt) return
    val updatedModifiedAt = maxOf(manga.lastModifiedAt, tombstone.deletedAt)
    val updatedFavoriteAt = maxOf(manga.favoriteModifiedAt ?: 0L, tombstone.deletedAt)
    queries.updateManga(
        source_id = manga.sourceId,
        url = manga.url,
        title = manga.title,
        artist = manga.artist,
        author = manga.author,
        description = manga.description,
        genre_json = manga.genreJson,
        status = manga.status,
        thumbnail_url = manga.thumbnailUrl,
        favorite = false,
        date_added = manga.dateAdded,
        viewer_flags = manga.viewerFlags,
        chapter_flags = manga.chapterFlags,
        update_strategy = manga.updateStrategy,
        last_modified_at = updatedModifiedAt,
        favorite_modified_at = updatedFavoriteAt,
        excluded_scanlators_json = manga.excludedScanlatorsJson,
        version = manga.version,
        notes = manga.notes,
        initialized = manga.initialized,
        memo_json = manga.memoJson,
        id = manga.id,
    )
}

private fun applyHistoryTombstone(queries: LibraryQueries, tombstone: Tombstone) {
    val parsed = parseHistoryKey(tombstone.entityKey) ?: return
    val manga = queries.selectMangaByIdentity(parsed.sourceId, parsed.mangaUrl).executeAsOneOrNull() ?: return
    val chapter = queries.selectChapterByIdentity(manga.id, parsed.chapterUrl).executeAsOneOrNull() ?: return
    val history = queries.selectHistoryByChapter(chapter.id).executeAsOneOrNull() ?: return
    if (tombstone.deletedAt >= history.last_read) {
        queries.deleteHistoryByChapterId(chapter.id)
    }
}

private fun applyTrackingTombstone(queries: LibraryQueries, tombstone: Tombstone) {
    val parsed = parseTrackingKey(tombstone.entityKey) ?: return
    val manga = queries.selectMangaByIdentity(parsed.sourceId, parsed.mangaUrl).executeAsOneOrNull() ?: return
    queries.deleteTracking(manga.id, parsed.trackerId)
}
