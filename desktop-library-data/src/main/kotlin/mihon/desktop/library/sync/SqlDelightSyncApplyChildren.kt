package mihon.desktop.library.sync

import mihon.desktop.library.backup.BackupMergePolicy
import mihon.desktop.library.backup.memoJson
import mihon.desktop.library.backup.mergeWith
import mihon.desktop.library.backup.toChapterRecord
import mihon.desktop.library.backup.toTrackingRecord
import mihon.desktop.library.db.LibraryQueries
import mihon.desktop.library.db.toChapterRecord
import mihon.desktop.library.db.toTrackingRecord
import mihon.desktop.library.model.ChapterRecord
import mihon.sync.core.merge.SyncMergePolicy
import mihon.sync.core.model.AndroidBackupChapter
import mihon.sync.core.model.AndroidBackupManga
import mihon.sync.core.model.AndroidBackupTracking
import mihon.sync.core.model.Changeset
import mihon.sync.core.model.EntityType
import mihon.sync.engine.SyncOverriddenItem

internal fun applyMangaChapters(
    queries: LibraryQueries,
    changeset: Changeset,
    incomingManga: AndroidBackupManga,
    mangaId: Long,
    counters: SyncApplyCounters,
) {
    for (incomingChapter in incomingManga.chapters) {
        val chapterId = upsertOrMergeChapter(queries, changeset, incomingManga, mangaId, incomingChapter, counters)
        val hist = incomingManga.history.firstOrNull { it.url == incomingChapter.url } ?: continue
        val historyKey = TombstoneKeys.history(incomingManga.source, incomingManga.url, incomingChapter.url)
        val tombstoneAt = queries.selectTombstoneByKey(EntityType.HISTORY.name, historyKey).executeAsOneOrNull()
        if (tombstoneAt != null && hist.lastRead <= tombstoneAt) continue
        if (tombstoneAt != null) {
            queries.deleteTombstone(EntityType.HISTORY.name, historyKey)
        }
        queries.upsertHistory(chapterId, hist.lastRead, hist.readDuration)
        queries.touchChapterLastModified(last_modified_at = hist.lastRead, chapter_id = chapterId)
    }
}

private fun upsertOrMergeChapter(
    queries: LibraryQueries,
    changeset: Changeset,
    incomingManga: AndroidBackupManga,
    mangaId: Long,
    incomingChapter: AndroidBackupChapter,
    counters: SyncApplyCounters,
): Long {
    val existingChap = queries.selectChapterByIdentity(mangaId, incomingChapter.url)
        .executeAsOneOrNull()?.toChapterRecord()
    val incomingRecord = incomingChapter.toChapterRecord(mangaId, memoJson(incomingChapter.memo))
    val incomingDeviceId = SyncMergePolicy.extractDeviceIdFromMemoJson(incomingRecord.memoJson)
        .ifBlank { changeset.deviceId }
    if (existingChap == null) {
        val memoWithOrigin = SyncMergePolicy.injectDeviceIdIntoMemoJson(incomingRecord.memoJson, incomingDeviceId)
        insertChapterRow(queries, mangaId, incomingRecord, memoWithOrigin)
        counters.chapterInserted++
        return queries.lastInsertRowId().executeAsOne()
    }
    val existingDeviceId = SyncMergePolicy.extractDeviceIdFromMemoJson(existingChap.memoJson)
    val incomingWins = SyncMergePolicy.isIncomingWinner(
        existingWatermark = existingChap.lastModifiedAt,
        existingDeviceId = existingDeviceId,
        incomingWatermark = incomingRecord.lastModifiedAt,
        incomingDeviceId = incomingDeviceId,
    )
    if (incomingWins && existingChap.lastModifiedAt > 0) {
        counters.overriddenItems.add(
            SyncOverriddenItem(
                entityType = EntityType.CHAPTER,
                entityKey = "${incomingManga.source}:${incomingManga.url}::${incomingChapter.url}",
                localWatermark = existingChap.lastModifiedAt,
                remoteWatermark = incomingRecord.lastModifiedAt,
                reason = "Remote chapter status/progress is newer",
            ),
        )
    }
    val merged = BackupMergePolicy.mergeChapter(existingChap, incomingRecord, existingDeviceId, incomingDeviceId)
    val winnerDeviceId = if (incomingWins) incomingDeviceId else existingDeviceId
    val finalMemo = if (winnerDeviceId.isNotBlank()) {
        SyncMergePolicy.injectDeviceIdIntoMemoJson(merged.memoJson, winnerDeviceId)
    } else {
        merged.memoJson
    }
    updateChapterRow(queries, mangaId, merged, finalMemo, existingChap.id)
    counters.chapterMerged++
    return existingChap.id
}

private fun insertChapterRow(
    queries: LibraryQueries,
    mangaId: Long,
    record: ChapterRecord,
    memoJson: String,
) {
    queries.insertChapter(
        manga_id = mangaId,
        url = record.url,
        name = record.name,
        scanlator = record.scanlator,
        read = record.read,
        bookmark = record.bookmark,
        last_page_read = record.lastPageRead,
        date_fetch = record.dateFetch,
        date_upload = record.dateUpload,
        chapter_number = record.chapterNumber,
        source_order = record.sourceOrder,
        last_modified_at = record.lastModifiedAt,
        version = record.version,
        memo_json = memoJson,
    )
}

private fun updateChapterRow(
    queries: LibraryQueries,
    mangaId: Long,
    record: ChapterRecord,
    memoJson: String,
    id: Long,
) {
    queries.updateChapter(
        manga_id = mangaId,
        url = record.url,
        name = record.name,
        scanlator = record.scanlator,
        read = record.read,
        bookmark = record.bookmark,
        last_page_read = record.lastPageRead,
        date_fetch = record.dateFetch,
        date_upload = record.dateUpload,
        chapter_number = record.chapterNumber,
        source_order = record.sourceOrder,
        last_modified_at = record.lastModifiedAt,
        version = record.version,
        memo_json = memoJson,
        id = id,
    )
}

internal fun applyMangaTracking(
    queries: LibraryQueries,
    mangaId: Long,
    incomingManga: AndroidBackupManga,
    incomingMangaLastModifiedAt: Long,
    localDeviceId: String,
    incomingDeviceId: String,
) {
    for (incomingTrack: AndroidBackupTracking in incomingManga.tracking) {
        val trackerId = incomingTrack.syncId.toLong()
        val trackKey = TombstoneKeys.tracking(incomingManga.source, incomingManga.url, trackerId)
        val tombstoneAt = queries.selectTombstoneByKey(EntityType.TRACKING.name, trackKey).executeAsOneOrNull()
        if (tombstoneAt != null && incomingMangaLastModifiedAt <= tombstoneAt) continue
        if (tombstoneAt != null) {
            queries.deleteTombstone(EntityType.TRACKING.name, trackKey)
        }
        val existingTrack = queries.selectTrackingByIdentity(mangaId, trackerId)
            .executeAsOneOrNull()?.toTrackingRecord()
        val incomingRecord = incomingTrack.toTrackingRecord(mangaId)
        if (existingTrack == null) {
            queries.insertTracking(
                manga_id = mangaId,
                tracker_id = incomingRecord.trackerId,
                remote_id = incomingRecord.remoteId,
                library_id = incomingRecord.libraryId,
                title = incomingRecord.title,
                last_chapter_read = incomingRecord.lastChapterRead,
                total_chapters = incomingRecord.totalChapters,
                score = incomingRecord.score,
                status = incomingRecord.status,
                started_reading_date = incomingRecord.startedReadingDate,
                finished_reading_date = incomingRecord.finishedReadingDate,
                private = incomingRecord.private,
                tracking_url = incomingRecord.trackingUrl,
            )
        } else {
            val merged = existingTrack.mergeWith(incomingRecord, localDeviceId, incomingDeviceId)
            queries.updateTracking(
                remote_id = merged.remoteId,
                library_id = merged.libraryId,
                title = merged.title,
                last_chapter_read = merged.lastChapterRead,
                total_chapters = merged.totalChapters,
                score = merged.score,
                status = merged.status,
                started_reading_date = merged.startedReadingDate,
                finished_reading_date = merged.finishedReadingDate,
                private = merged.private,
                tracking_url = merged.trackingUrl,
                id = existingTrack.id,
            )
        }
    }
}
