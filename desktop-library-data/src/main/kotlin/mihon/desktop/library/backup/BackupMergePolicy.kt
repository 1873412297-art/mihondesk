package mihon.desktop.library.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import mihon.desktop.library.model.ChapterRecord
import mihon.desktop.library.model.HistoryRecord
import mihon.desktop.library.model.MangaRecord
import mihon.desktop.library.model.TrackingRecord
import mihon.sync.core.merge.BookmarkIntent
import mihon.sync.core.merge.CategoryIntent
import mihon.sync.core.merge.ReadIntent
import mihon.sync.core.merge.SyncMergePolicy
import mihon.sync.core.merge.earliestNonzero
import mihon.sync.core.merge.maxNullable
import mihon.sync.core.merge.selectedNullableString
import mihon.sync.core.merge.selectedString
import mihon.sync.core.merge.trackingIncomingWins

object BackupMergePolicy {
    fun mergeManga(
        existing: MangaRecord,
        incoming: MangaRecord,
        existingDeviceId: String = "",
        incomingDeviceId: String = "",
    ): MangaRecord {
        val effExistingDeviceId = existingDeviceId.ifBlank {
            SyncMergePolicy.extractDeviceIdFromMemoJson(existing.memoJson)
        }
        val effIncomingDeviceId = incomingDeviceId.ifBlank {
            SyncMergePolicy.extractDeviceIdFromMemoJson(incoming.memoJson)
        }
        val incomingWins = SyncMergePolicy.isIncomingWinner(
            existingWatermark = existing.lastModifiedAt,
            existingDeviceId = effExistingDeviceId,
            incomingWatermark = incoming.lastModifiedAt,
            incomingDeviceId = effIncomingDeviceId,
        )
        val selected = if (incomingWins) incoming else existing

        // LWW for favorite based on favoriteModifiedAt with deviceId tie-breaking
        val existingFavTime = existing.favoriteModifiedAt ?: 0L
        val incomingFavTime = incoming.favoriteModifiedAt ?: 0L
        val incomingFavWins = if (existingFavTime != incomingFavTime) {
            SyncMergePolicy.isIncomingWinner(
                existingWatermark = existingFavTime,
                existingDeviceId = effExistingDeviceId,
                incomingWatermark = incomingFavTime,
                incomingDeviceId = effIncomingDeviceId,
            )
        } else if (existingFavTime > 0L) {
            effIncomingDeviceId > effExistingDeviceId
        } else {
            incomingWins
        }
        val mergedFavorite = if (incomingFavWins) incoming.favorite else existing.favorite
        val mergedFavoriteModifiedAt = SyncMergePolicy.maxNullable(
            existing.favoriteModifiedAt,
            incoming.favoriteModifiedAt,
        )

        return existing.copy(
            title = SyncMergePolicy.selectedString(existing.title, incoming.title, incomingWins),
            artist = SyncMergePolicy.selectedNullableString(existing.artist, incoming.artist, incomingWins),
            author = SyncMergePolicy.selectedNullableString(existing.author, incoming.author, incomingWins),
            description = SyncMergePolicy.selectedNullableString(
                existing.description,
                incoming.description,
                incomingWins,
            ),
            genreJson = unionJsonStringSets(existing.genreJson, incoming.genreJson),
            status = selected.status,
            thumbnailUrl = SyncMergePolicy.selectedNullableString(
                existing.thumbnailUrl,
                incoming.thumbnailUrl,
                incomingWins,
            ),
            favorite = mergedFavorite,
            dateAdded = selected.dateAdded,
            viewerFlags = selected.viewerFlags,
            chapterFlags = selected.chapterFlags,
            updateStrategy = SyncMergePolicy.selectedString(
                existing.updateStrategy,
                incoming.updateStrategy,
                incomingWins,
            ),
            lastModifiedAt = maxOf(existing.lastModifiedAt, incoming.lastModifiedAt),
            favoriteModifiedAt = mergedFavoriteModifiedAt,
            excludedScanlatorsJson = unionJsonStringSets(
                existing.excludedScanlatorsJson,
                incoming.excludedScanlatorsJson,
            ),
            version = maxOf(existing.version, incoming.version),
            notes = SyncMergePolicy.selectedString(existing.notes, incoming.notes, incomingWins),
            initialized = selected.initialized,
            memoJson = CategoryIntent.withMerged(
                targetMemoJson = SyncMergePolicy.selectedString(existing.memoJson, incoming.memoJson, incomingWins),
                existingMemoJson = existing.memoJson,
                incomingMemoJson = incoming.memoJson,
            ),
        )
    }

    fun mergeChapter(
        existing: ChapterRecord,
        incoming: ChapterRecord,
        existingDeviceId: String = "",
        incomingDeviceId: String = "",
    ): ChapterRecord {
        val effExistingDeviceId = existingDeviceId.ifBlank {
            SyncMergePolicy.extractDeviceIdFromMemoJson(existing.memoJson)
        }
        val effIncomingDeviceId = incomingDeviceId.ifBlank {
            SyncMergePolicy.extractDeviceIdFromMemoJson(incoming.memoJson)
        }
        val incomingWins = SyncMergePolicy.isIncomingWinner(
            existingWatermark = existing.lastModifiedAt,
            existingDeviceId = effExistingDeviceId,
            incomingWatermark = incoming.lastModifiedAt,
            incomingDeviceId = effIncomingDeviceId,
        )
        val selected = if (incomingWins) incoming else existing
        val existingReadSide = ReadIntent.Side(existing.read, existing.lastModifiedAt, existing.memoJson)
        val incomingReadSide = ReadIntent.Side(incoming.read, incoming.lastModifiedAt, incoming.memoJson)
        val readState = ReadIntent.merge(existingReadSide, incomingReadSide)
        val bookmarkState = BookmarkIntent.merge(
            BookmarkIntent.Side(existing.bookmark, existing.lastModifiedAt, existing.memoJson),
            BookmarkIntent.Side(incoming.bookmark, incoming.lastModifiedAt, incoming.memoJson),
        )
        val mergedLastPageRead = ReadIntent.resolveLastPageRead(
            existing = existingReadSide,
            existingLastPageRead = existing.lastPageRead,
            incoming = incomingReadSide,
            incomingLastPageRead = incoming.lastPageRead,
            merged = readState,
        )
        val baseMemo = SyncMergePolicy.selectedString(existing.memoJson, incoming.memoJson, incomingWins)
        val mergedMemo = BookmarkIntent.withMerged(ReadIntent.withMerged(baseMemo, readState), bookmarkState)
        return existing.copy(
            name = SyncMergePolicy.selectedString(existing.name, incoming.name, incomingWins),
            scanlator = SyncMergePolicy.selectedNullableString(existing.scanlator, incoming.scanlator, incomingWins),
            read = readState.read,
            bookmark = bookmarkState.bookmark,
            lastPageRead = mergedLastPageRead,
            dateFetch = maxOf(existing.dateFetch, incoming.dateFetch),
            dateUpload = maxOf(existing.dateUpload, incoming.dateUpload),
            chapterNumber = selected.chapterNumber,
            sourceOrder = selected.sourceOrder,
            lastModifiedAt = maxOf(existing.lastModifiedAt, incoming.lastModifiedAt),
            version = maxOf(existing.version, incoming.version),
            memoJson = mergedMemo,
        )
    }

    fun mergeHistory(existing: HistoryRecord, incoming: HistoryRecord): HistoryRecord = existing.copy(
        lastRead = maxOf(existing.lastRead, incoming.lastRead),
        readDuration = maxOf(existing.readDuration, incoming.readDuration),
    )

    fun mergeTracking(
        existing: TrackingRecord,
        incoming: TrackingRecord,
        existingDeviceId: String = "",
        incomingDeviceId: String = "",
    ): TrackingRecord {
        val incomingWins = trackingIncomingWins(
            existingLastChapterRead = existing.lastChapterRead,
            existingDeviceId = existingDeviceId,
            incomingLastChapterRead = incoming.lastChapterRead,
            incomingDeviceId = incomingDeviceId,
        )
        val selected = if (incomingWins) incoming else existing
        return existing.copy(
            remoteId = selected.remoteId,
            libraryId = selected.libraryId,
            title = SyncMergePolicy.selectedString(existing.title, incoming.title, incomingWins),
            lastChapterRead = maxOf(existing.lastChapterRead, incoming.lastChapterRead),
            totalChapters = maxOf(existing.totalChapters, incoming.totalChapters),
            score = selected.score,
            status = selected.status,
            startedReadingDate = SyncMergePolicy.earliestNonzero(
                existing.startedReadingDate,
                incoming.startedReadingDate,
            ),
            finishedReadingDate = maxOf(existing.finishedReadingDate, incoming.finishedReadingDate),
            private = selected.private,
            trackingUrl = SyncMergePolicy.selectedString(existing.trackingUrl, incoming.trackingUrl, incomingWins),
        )
    }

    /** A backup may advance progress, but the installed track retains its remote entry identity. */
    fun mergeRestoredTracking(existing: TrackingRecord, incoming: TrackingRecord): TrackingRecord =
        if (incoming.lastChapterRead > existing.lastChapterRead) {
            existing.copy(lastChapterRead = incoming.lastChapterRead)
        } else {
            existing
        }

    private fun unionJsonStringSets(existing: String, incoming: String): String {
        val values = buildSet {
            addAll(Json.decodeFromString<List<String>>(existing))
            addAll(Json.decodeFromString<List<String>>(incoming))
        }.sortedWith(SyncMergePolicy.UNICODE_CODE_POINT_COMPARATOR)
        return JsonArray(values.map(::JsonPrimitive)).toString()
    }
}

/** Sync apply call sites already hold both device ids; this keeps their merge call compact. */
internal fun TrackingRecord.mergeWith(
    incoming: TrackingRecord,
    existingDeviceId: String,
    incomingDeviceId: String,
): TrackingRecord = BackupMergePolicy.mergeTracking(this, incoming, existingDeviceId, incomingDeviceId)
