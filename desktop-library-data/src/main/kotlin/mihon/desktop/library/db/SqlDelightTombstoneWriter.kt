package mihon.desktop.library.db

import mihon.desktop.library.sync.TombstoneKeys
import mihon.sync.core.merge.CategoryIntent
import mihon.sync.core.model.EntityType

internal fun touchMangaCategories(queries: LibraryQueries, mangaId: Long, now: Long) {
    val manga = queries.selectMangaById(mangaId).executeAsOneOrNull() ?: return
    val updatedMemo = CategoryIntent.stamp(manga.memo_json, now)
    queries.updateMangaMemoAndLastModified(
        memo_json = updatedMemo,
        last_modified_at = now,
        manga_id = mangaId,
    )
}

internal fun clearCategoryTombstone(queries: LibraryQueries, name: String) {
    queries.deleteTombstone(
        entity_type = EntityType.CATEGORY.name,
        entity_key = TombstoneKeys.category(name),
    )
}

internal fun deleteCategoryWithTombstone(queries: LibraryQueries, categoryId: Long, now: Long) {
    val category = queries.selectCategoryById(categoryId).executeAsOneOrNull()
    val affectedMangaIds = queries.selectMangaIdsForCategory(categoryId).executeAsList()
    queries.deleteCategory(categoryId)
    if (category != null) {
        queries.upsertTombstone(
            entity_type = EntityType.CATEGORY.name,
            entity_key = TombstoneKeys.category(category.name),
            deleted_at = now,
        )
    }
    affectedMangaIds.forEach { mangaId ->
        touchMangaCategories(queries, mangaId, now)
    }
}

internal fun clearHistoryTombstone(queries: LibraryQueries, chapterId: Long) {
    val identity = queries.selectChapterIdentityById(chapterId).executeAsOneOrNull() ?: return
    queries.deleteTombstone(
        entity_type = EntityType.HISTORY.name,
        entity_key = TombstoneKeys.history(identity.source_id, identity.manga_url, identity.chapter_url),
    )
}

internal fun deleteHistoryWithTombstone(queries: LibraryQueries, chapterId: Long, now: Long) {
    val identity = queries.selectHistoryIdentityByChapterId(chapterId).executeAsOneOrNull()
    queries.deleteHistoryByChapterId(chapterId)
    if (identity != null) {
        queries.upsertTombstone(
            entity_type = EntityType.HISTORY.name,
            entity_key = TombstoneKeys.history(identity.source_id, identity.manga_url, identity.chapter_url),
            deleted_at = now,
        )
    }
}

internal fun clearAllHistoryWithTombstone(queries: LibraryQueries, now: Long) {
    val identities = queries.selectAllHistoryIdentities().executeAsList()
    queries.clearAllHistory()
    identities.forEach { identity ->
        queries.upsertTombstone(
            entity_type = EntityType.HISTORY.name,
            entity_key = TombstoneKeys.history(identity.source_id, identity.manga_url, identity.chapter_url),
            deleted_at = now,
        )
    }
}

internal fun touchTrackingUpsert(queries: LibraryQueries, mangaId: Long, trackerId: Long, now: Long) {
    queries.touchMangaLastModified(last_modified_at = now, manga_id = mangaId)
    val manga = queries.selectMangaById(mangaId).executeAsOneOrNull() ?: return
    if (manga.source_id != 0L) {
        queries.deleteTombstone(
            entity_type = EntityType.TRACKING.name,
            entity_key = TombstoneKeys.tracking(manga.source_id, manga.url, trackerId),
        )
    }
}

internal fun deleteTrackingWithTombstone(queries: LibraryQueries, mangaId: Long, trackerId: Long, now: Long) {
    val existing = queries.selectTrackingByIdentity(mangaId, trackerId).executeAsOneOrNull()
    val manga = queries.selectMangaById(mangaId).executeAsOneOrNull()
    queries.deleteTracking(mangaId, trackerId)
    queries.touchMangaLastModified(last_modified_at = now, manga_id = mangaId)
    if (existing != null && manga != null && manga.source_id != 0L) {
        queries.upsertTombstone(
            entity_type = EntityType.TRACKING.name,
            entity_key = TombstoneKeys.tracking(manga.source_id, manga.url, trackerId),
            deleted_at = now,
        )
    }
}
