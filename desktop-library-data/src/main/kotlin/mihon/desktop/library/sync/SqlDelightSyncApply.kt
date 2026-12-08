package mihon.desktop.library.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.desktop.library.backup.BackupMergePolicy
import mihon.desktop.library.backup.memoJson
import mihon.desktop.library.backup.toMangaRecord
import mihon.desktop.library.db.LibraryQueries
import mihon.desktop.library.db.toMangaRecord
import mihon.desktop.library.model.MangaRecord
import mihon.sync.core.merge.CategoryIntent
import mihon.sync.core.merge.SyncMergePolicy
import mihon.sync.core.model.AndroidBackupCategory
import mihon.sync.core.model.AndroidBackupManga
import mihon.sync.core.model.Changeset
import mihon.sync.core.model.EntityType
import mihon.sync.engine.SyncApplyResult
import mihon.sync.engine.SyncOverriddenItem

internal suspend fun SqlDelightSyncLocalRepository.applyChangesetInternal(
    changeset: Changeset,
): SyncApplyResult = withContext(Dispatchers.IO) {
    val localDeviceId = localDeviceId()
    database.transactionWithResult {
        val counters = SyncApplyCounters()
        val databaseCategoryIdByName = applyCategories(queries, changeset.upserts.categories)
        val incomingCategoryByOrder = changeset.upserts.categories.associateBy { it.order }

        for (incomingManga in changeset.upserts.mangas) {
            if (incomingManga.source == 0L) continue // skip LocalSource
            applyMangaTree(
                queries = queries,
                changeset = changeset,
                incomingManga = incomingManga,
                localDeviceId = localDeviceId,
                incomingCategoryByOrder = incomingCategoryByOrder,
                databaseCategoryIdByName = databaseCategoryIdByName,
                counters = counters,
            )
        }

        applyTombstones(queries, changeset.tombstones)
        counters.toResult()
    }
}

internal class SyncApplyCounters {
    var mangaInserted = 0
    var mangaMerged = 0
    var chapterInserted = 0
    var chapterMerged = 0
    var categoriesLinked = 0
    val overriddenItems = mutableListOf<SyncOverriddenItem>()

    fun toResult() = SyncApplyResult(
        mangaInserted = mangaInserted,
        mangaMerged = mangaMerged,
        chapterInserted = chapterInserted,
        chapterMerged = chapterMerged,
        categoriesLinked = categoriesLinked,
        overriddenItems = overriddenItems,
    )
}

private fun applyCategories(
    queries: LibraryQueries,
    incomingCategories: List<AndroidBackupCategory>,
): MutableMap<String, Long> {
    val existingByName = queries.selectAllCategories().executeAsList()
        .associateBy { TombstoneKeys.category(it.name) }
    val categoryTimestamps = queries.selectCategoryTimestamps().executeAsList()
        .associate { it.category_id to it.last_modified_at }
    val databaseCategoryIdByName = existingByName.mapValuesTo(mutableMapOf()) { it.value.id }

    for (cat in incomingCategories) {
        val key = TombstoneKeys.category(cat.name)
        val existing = existingByName[key]
        if (existing == null) {
            val tombstoneAt = queries.selectTombstoneByKey(EntityType.CATEGORY.name, key).executeAsOneOrNull()
            if (tombstoneAt != null && cat.lastModifiedAt <= tombstoneAt) continue
            if (tombstoneAt != null) {
                queries.deleteTombstone(EntityType.CATEGORY.name, key)
            }
            // A category new to this device takes the next free position here, not the peer's.
            queries.insertCategory(cat.name, cat.flags)
            val newId = queries.selectCategoryByName(cat.name).executeAsOne().id
            queries.touchCategoryTimestamp(newId, cat.lastModifiedAt)
            databaseCategoryIdByName[key] = newId
        } else {
            val existingTimestamp = categoryTimestamps[existing.id] ?: 0L
            if (cat.lastModifiedAt > existingTimestamp) {
                if (existing.flags != cat.flags) queries.updateCategoryFlags(cat.flags, existing.id)
                if (existing.sort_order != cat.order) queries.updateCategoryOrder(cat.order, existing.id)
                queries.touchCategoryTimestamp(existing.id, cat.lastModifiedAt)
            } else if (existingTimestamp == 0L && cat.lastModifiedAt == 0L && existing.flags != cat.flags) {
                queries.updateCategoryFlags(cat.flags, existing.id)
            }
        }
    }
    return databaseCategoryIdByName
}

private fun applyMangaTree(
    queries: LibraryQueries,
    changeset: Changeset,
    incomingManga: AndroidBackupManga,
    localDeviceId: String,
    incomingCategoryByOrder: Map<Long, AndroidBackupCategory>,
    databaseCategoryIdByName: Map<String, Long>,
    counters: SyncApplyCounters,
) {
    val existing = queries.selectMangaByIdentity(incomingManga.source, incomingManga.url)
        .executeAsOneOrNull()?.toMangaRecord()
    val incomingRecord = incomingManga.toMangaRecord(memoJson(incomingManga.memo))
    val incomingDeviceId = SyncMergePolicy.extractDeviceIdFromMemoJson(incomingRecord.memoJson)
        .ifBlank { changeset.deviceId }
    val mangaId = upsertOrMergeManga(queries, existing, incomingRecord, incomingDeviceId, counters)

    applyMangaCategories(
        queries = queries,
        mangaId = mangaId,
        existing = existing,
        incomingRecord = incomingRecord,
        incomingDeviceId = incomingDeviceId,
        incomingCategoryOrders = incomingManga.categories,
        incomingCategoryByOrder = incomingCategoryByOrder,
        databaseCategoryIdByName = databaseCategoryIdByName,
        counters = counters,
    )
    applyMangaChapters(queries, changeset, incomingManga, mangaId, counters)
    applyMangaTracking(
        queries = queries,
        mangaId = mangaId,
        incomingManga = incomingManga,
        incomingMangaLastModifiedAt = incomingRecord.lastModifiedAt,
        localDeviceId = localDeviceId,
        incomingDeviceId = incomingDeviceId,
    )
}

private fun upsertOrMergeManga(
    queries: LibraryQueries,
    existing: MangaRecord?,
    incomingRecord: MangaRecord,
    incomingDeviceId: String,
    counters: SyncApplyCounters,
): Long {
    if (existing == null) {
        val memoWithOrigin = SyncMergePolicy.injectDeviceIdIntoMemoJson(incomingRecord.memoJson, incomingDeviceId)
        insertMangaRow(queries, incomingRecord, memoWithOrigin)
        counters.mangaInserted++
        return queries.lastInsertRowId().executeAsOne()
    }
    val existingDeviceId = SyncMergePolicy.extractDeviceIdFromMemoJson(existing.memoJson)
    val incomingWins = SyncMergePolicy.isIncomingWinner(
        existingWatermark = existing.lastModifiedAt,
        existingDeviceId = existingDeviceId,
        incomingWatermark = incomingRecord.lastModifiedAt,
        incomingDeviceId = incomingDeviceId,
    )
    if (incomingWins && existing.lastModifiedAt > 0) {
        counters.overriddenItems.add(
            SyncOverriddenItem(
                entityType = EntityType.MANGA,
                entityKey = TombstoneKeys.manga(incomingRecord.sourceId, incomingRecord.url),
                localWatermark = existing.lastModifiedAt,
                remoteWatermark = incomingRecord.lastModifiedAt,
                reason = "Remote manga metadata is newer",
            ),
        )
    }
    val merged = BackupMergePolicy.mergeManga(existing, incomingRecord, existingDeviceId, incomingDeviceId)
    val winnerDeviceId = if (incomingWins) incomingDeviceId else existingDeviceId
    val finalMemo = if (winnerDeviceId.isNotBlank()) {
        SyncMergePolicy.injectDeviceIdIntoMemoJson(merged.memoJson, winnerDeviceId)
    } else {
        merged.memoJson
    }
    updateMangaRow(queries, merged, finalMemo, existing.id)
    counters.mangaMerged++
    return existing.id
}

private fun insertMangaRow(queries: LibraryQueries, record: MangaRecord, memoJson: String) {
    queries.insertManga(
        source_id = record.sourceId,
        url = record.url,
        title = record.title,
        artist = record.artist,
        author = record.author,
        description = record.description,
        genre_json = record.genreJson,
        status = record.status,
        thumbnail_url = record.thumbnailUrl,
        favorite = record.favorite,
        date_added = record.dateAdded,
        viewer_flags = record.viewerFlags,
        chapter_flags = record.chapterFlags,
        update_strategy = record.updateStrategy,
        last_modified_at = record.lastModifiedAt,
        favorite_modified_at = record.favoriteModifiedAt,
        excluded_scanlators_json = record.excludedScanlatorsJson,
        version = record.version,
        notes = record.notes,
        initialized = record.initialized,
        memo_json = memoJson,
    )
}

private fun updateMangaRow(queries: LibraryQueries, record: MangaRecord, memoJson: String, id: Long) {
    queries.updateManga(
        source_id = record.sourceId,
        url = record.url,
        title = record.title,
        artist = record.artist,
        author = record.author,
        description = record.description,
        genre_json = record.genreJson,
        status = record.status,
        thumbnail_url = record.thumbnailUrl,
        favorite = record.favorite,
        date_added = record.dateAdded,
        viewer_flags = record.viewerFlags,
        chapter_flags = record.chapterFlags,
        update_strategy = record.updateStrategy,
        last_modified_at = record.lastModifiedAt,
        favorite_modified_at = record.favoriteModifiedAt,
        excluded_scanlators_json = record.excludedScanlatorsJson,
        version = record.version,
        notes = record.notes,
        initialized = record.initialized,
        memo_json = memoJson,
        id = id,
    )
}

private fun applyMangaCategories(
    queries: LibraryQueries,
    mangaId: Long,
    existing: MangaRecord?,
    incomingRecord: MangaRecord,
    incomingDeviceId: String,
    incomingCategoryOrders: List<Long>,
    incomingCategoryByOrder: Map<Long, AndroidBackupCategory>,
    databaseCategoryIdByName: Map<String, Long>,
    counters: SyncApplyCounters,
) {
    val shouldApply = if (existing == null) {
        true
    } else {
        val existingDeviceId = SyncMergePolicy.extractDeviceIdFromMemoJson(existing.memoJson)
        val existingCatTs = CategoryIntent.effectiveTime(existing.memoJson, existing.lastModifiedAt)
        val incomingCatTs = CategoryIntent.effectiveTime(incomingRecord.memoJson, incomingRecord.lastModifiedAt)
        SyncMergePolicy.isIncomingWinner(
            existingWatermark = existingCatTs,
            existingDeviceId = existingDeviceId,
            incomingWatermark = incomingCatTs,
            incomingDeviceId = incomingDeviceId,
        )
    }
    if (!shouldApply) return

    val targetCategoryIds = incomingCategoryOrders.mapNotNull { catOrder ->
        incomingCategoryByOrder[catOrder]?.let { cat ->
            databaseCategoryIdByName[TombstoneKeys.category(cat.name)]
        }
    }.toSet()
    val currentCategoryIds = queries.selectCategoriesForManga(mangaId).executeAsList().map { it.id }.toSet()
    if (targetCategoryIds != currentCategoryIds) {
        queries.clearCategoriesForManga(mangaId)
        targetCategoryIds.forEach { catId ->
            queries.linkMangaCategory(manga_id = mangaId, category_id = catId)
        }
        counters.categoriesLinked += (targetCategoryIds - currentCategoryIds).size
    }
}
