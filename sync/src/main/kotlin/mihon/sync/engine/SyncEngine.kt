package mihon.sync.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mihon.sync.core.model.Changeset
import mihon.sync.core.model.EntityDelta
import mihon.sync.core.model.EntityType
import mihon.sync.core.model.MangaKey
import mihon.sync.core.model.Tombstone
import mihon.sync.core.model.mangaKey
import mihon.sync.transport.api.SyncCursorConflictException
import mihon.sync.transport.api.SyncTransport
import kotlin.math.abs

class SyncEngine(
    private val repository: SyncLocalRepository,
    private val transport: SyncTransport,
    private val stateStore: SyncStateStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onReport: (suspend (SyncReport) -> Unit)? = null,
) {
    companion object {
        // Initial push + gap-fill retry + fresh-cursor retry. Beyond this the local cursor
        // history has genuinely diverged from the server's and the failure must surface.
        const val MAX_PUSH_ATTEMPTS = 3
    }

    private val mutex = Mutex()

    private data class PrePullSnapshot(
        val lastPushWatermark: Long,
        val delta: EntityDelta,
        val tombstones: List<Tombstone>,
        val hasDirtyCategories: Boolean,
        val storedCategoriesFingerprint: String,
    ) {
        val hasLocalChanges: Boolean
            get() = delta.mangas.isNotEmpty() || hasDirtyCategories || tombstones.isNotEmpty()
        val dirtyMangaKeys: Set<MangaKey>
            get() = delta.mangas.map { it.mangaKey }.toSet()
        val dirtyTombstoneKeys: Set<Pair<EntityType, String>>
            get() = tombstones.map { it.entityType to it.entityKey }.toSet()
    }

    private data class PullStats(
        val remoteChangesets: List<Changeset>,
        val mangaInserted: Int,
        val mangaMerged: Int,
        val chapterInserted: Int,
        val chapterMerged: Int,
        val categoriesLinked: Int,
        val overriddenItems: List<SyncOverriddenItem>,
        val maxRemoteTimestamp: Long,
        val maxClockSkewMs: Long,
    )

    private data class PushPayload(
        val delta: EntityDelta,
        val tombstones: List<Tombstone>,
    ) {
        val isEmpty: Boolean get() = delta.isEmpty && tombstones.isEmpty()
    }

    /**
     * Pushes [changeset], self-healing cursor conflicts instead of failing permanently.
     *
     * The local clock is persisted before the push, so a crash in between leaves the next push
     * one cursor ahead of the server (gap 409). Recovery first retries with the cursor that
     * fills the server's expected gap — our last acked cursor + 1 — reusing the burned cursor
     * with the identical delta (the delta is still exported from the unchanged push watermark,
     * so no locally persisted change is lost). The server also answers an identical-payload
     * replay of an acked-but-unpersisted cursor with 204, which heals the crash-after-ack
     * window. If the gap cursor is taken with different content, a fresh cursor past the local
     * clock is tried as a last resort.
     */
    private suspend fun pushWithConflictRecovery(changeset: Changeset): Changeset {
        var attempt = 0
        var current = changeset
        while (true) {
            try {
                transport.push(current)
                return current
            } catch (conflict: SyncCursorConflictException) {
                attempt++
                if (attempt >= MAX_PUSH_ATTEMPTS) throw conflict
                // A server that names the cursor it accepts next is authoritative: our history may
                // have diverged arbitrarily far (e.g. its changeset store was recreated).
                val expected = conflict.expectedCursor?.takeIf { it > 0 && it != current.cursor }
                current = when {
                    expected != null -> changeset.copy(cursor = expected)
                    attempt == 1 -> changeset.copy(cursor = stateStore.getLastPushCursor() + 1)
                    else -> changeset.copy(cursor = stateStore.nextCursor())
                }
            }
        }
    }

    suspend fun syncNow(): SyncReport = mutex.withLock {
        val startedAt = clock()
        try {
            val deviceId = stateStore.getDeviceId()
            // Inspect local dirty state BEFORE Pull so freshly pulled peer rows are not echoed back.
            val prePull = capturePrePullSnapshot()

            // 1. PULL PHASE
            val pullStats = pullRemoteChangesets(deviceId, startedAt)

            // 2. PUSH PHASE
            val pushedChangeset = pushLocalChanges(deviceId, prePull, pullStats)

            val report = SyncReport(
                success = true,
                pulledChangesetCount = pullStats.remoteChangesets.size,
                mangaInserted = pullStats.mangaInserted,
                mangaMerged = pullStats.mangaMerged,
                chapterInserted = pullStats.chapterInserted,
                chapterMerged = pullStats.chapterMerged,
                categoriesLinked = pullStats.categoriesLinked,
                pushedChangeset = pushedChangeset,
                overriddenItems = pullStats.overriddenItems,
                durationMs = clock() - startedAt,
                maxRemoteClockSkewMs = pullStats.maxClockSkewMs,
            )
            onReport?.invoke(report)
            report
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val failureReport = SyncReport(
                success = false,
                pulledChangesetCount = 0,
                mangaInserted = 0,
                mangaMerged = 0,
                chapterInserted = 0,
                chapterMerged = 0,
                categoriesLinked = 0,
                pushedChangeset = null,
                errorMessage = e.message ?: e.toString(),
                durationMs = clock() - startedAt,
            )
            onReport?.invoke(failureReport)
            failureReport
        }
    }

    private suspend fun capturePrePullSnapshot(): PrePullSnapshot {
        val lastPushWatermark = stateStore.getLastPushWatermark()
        val prePullDelta = repository.exportDelta(sinceCursor = lastPushWatermark)
        val prePullTombstones = repository.exportTombstones(sinceCursor = lastPushWatermark)
        val prePullCatFp = repository.categoriesFingerprint()
        val storedCatFp = stateStore.getCategoriesFingerprint()
        val hasDirtyCategories = if (prePullCatFp != null) {
            prePullCatFp != storedCatFp
        } else {
            prePullDelta.categories.isNotEmpty()
        }
        return PrePullSnapshot(
            lastPushWatermark = lastPushWatermark,
            delta = prePullDelta,
            tombstones = prePullTombstones,
            hasDirtyCategories = hasDirtyCategories,
            storedCategoriesFingerprint = storedCatFp,
        )
    }

    private suspend fun pullRemoteChangesets(deviceId: String, startedAt: Long): PullStats {
        val peerWatermarks = stateStore.getAllPeerPullWatermarks()
        val remoteChangesets = transport.pull(sinceCursors = peerWatermarks, excludeDeviceId = deviceId)

        var totalMangaInserted = 0
        var totalMangaMerged = 0
        var totalChapterInserted = 0
        var totalChapterMerged = 0
        var totalCategoriesLinked = 0
        val overriddenItems = mutableListOf<SyncOverriddenItem>()

        val updatedPeerWatermarks = peerWatermarks.toMutableMap()
        for (cs in remoteChangesets) {
            val applyResult = repository.applyChangeset(cs)
            totalMangaInserted += applyResult.mangaInserted
            totalMangaMerged += applyResult.mangaMerged
            totalChapterInserted += applyResult.chapterInserted
            totalChapterMerged += applyResult.chapterMerged
            totalCategoriesLinked += applyResult.categoriesLinked
            overriddenItems.addAll(applyResult.overriddenItems)

            val prev = updatedPeerWatermarks[cs.deviceId] ?: 0L
            val updated = maxOf(prev, cs.cursor)
            updatedPeerWatermarks[cs.deviceId] = updated
            stateStore.setLastPullWatermark(cs.deviceId, updated)
        }

        return PullStats(
            remoteChangesets = remoteChangesets,
            mangaInserted = totalMangaInserted,
            mangaMerged = totalMangaMerged,
            chapterInserted = totalChapterInserted,
            chapterMerged = totalChapterMerged,
            categoriesLinked = totalCategoriesLinked,
            overriddenItems = overriddenItems,
            maxRemoteTimestamp = maxRemoteChangesetTimestamp(remoteChangesets),
            maxClockSkewMs = maxClockSkewMs(remoteChangesets, startedAt),
        )
    }

    private suspend fun pushLocalChanges(
        deviceId: String,
        prePull: PrePullSnapshot,
        pullStats: PullStats,
    ): Changeset? {
        val hasPulled = pullStats.remoteChangesets.isNotEmpty()
        if (!prePull.hasLocalChanges) {
            advanceWatermarkAfterPullOnly(prePull, pullStats)
            return null
        }

        val payload = buildPushPayload(prePull, hasPulled)
        if (payload.isEmpty) {
            advanceWatermarkAfterPullOnly(prePull, pullStats)
            return null
        }

        val newCursor = stateStore.nextCursor()
        val changeset = Changeset(
            deviceId = deviceId,
            baseSchema = 1,
            cursor = newCursor,
            producedAt = clock(),
            upserts = payload.delta,
            tombstones = payload.tombstones,
        )
        val pushed = pushWithConflictRecovery(changeset)

        val newWatermark = maxOf(
            prePull.lastPushWatermark,
            maxDeltaTimestamp(payload.delta),
            payload.tombstones.maxOfOrNull { it.deletedAt } ?: 0L,
            pullStats.maxRemoteTimestamp,
        )
        stateStore.setLastPushCursor(pushed.cursor)
        stateStore.setLastPushWatermark(newWatermark)
        persistCategoriesFingerprint(prePull.storedCategoriesFingerprint)
        return pushed
    }

    private suspend fun advanceWatermarkAfterPullOnly(prePull: PrePullSnapshot, pullStats: PullStats) {
        val updatedWatermark = maxOf(prePull.lastPushWatermark, pullStats.maxRemoteTimestamp)
        if (updatedWatermark > prePull.lastPushWatermark) {
            stateStore.setLastPushWatermark(updatedWatermark)
        }
        if (pullStats.remoteChangesets.isNotEmpty()) {
            persistCategoriesFingerprint(prePull.storedCategoriesFingerprint)
        }
    }

    private suspend fun buildPushPayload(prePull: PrePullSnapshot, hasPulled: Boolean): PushPayload {
        val rawDelta = if (hasPulled) {
            repository.exportDelta(sinceCursor = prePull.lastPushWatermark)
        } else {
            prePull.delta
        }
        val rawTombstones = if (hasPulled) {
            repository.exportTombstones(sinceCursor = prePull.lastPushWatermark)
        } else {
            prePull.tombstones
        }
        val pushMangas = if (hasPulled) {
            val dirtyKeys = prePull.dirtyMangaKeys
            rawDelta.mangas.filter { it.mangaKey in dirtyKeys }
        } else {
            rawDelta.mangas
        }
        val pushCategories = if (prePull.hasDirtyCategories || pushMangas.isNotEmpty()) {
            rawDelta.categories
        } else {
            emptyList()
        }
        val pushTombstones = if (hasPulled) {
            val dirtyTombstones = prePull.dirtyTombstoneKeys
            rawTombstones.filter { (it.entityType to it.entityKey) in dirtyTombstones }
        } else {
            rawTombstones
        }
        return PushPayload(
            delta = rawDelta.copy(mangas = pushMangas, categories = pushCategories),
            tombstones = pushTombstones,
        )
    }

    private suspend fun persistCategoriesFingerprint(storedCatFp: String) {
        val currentFp = repository.categoriesFingerprint()
        if (currentFp != null) {
            if (currentFp != storedCatFp) {
                stateStore.setCategoriesFingerprint(currentFp)
            }
        } else if (storedCatFp.isNotEmpty()) {
            stateStore.setCategoriesFingerprint("")
        }
    }

    private fun maxDeltaTimestamp(delta: EntityDelta): Long {
        val maxManga = delta.mangas.maxOfOrNull { m ->
            maxOf(
                m.lastModifiedAt,
                m.chapters.maxOfOrNull { it.lastModifiedAt } ?: 0L,
                m.history.maxOfOrNull { it.lastRead } ?: 0L,
            )
        } ?: 0L
        val maxCategory = delta.categories.maxOfOrNull { it.lastModifiedAt } ?: 0L
        return maxOf(maxManga, maxCategory)
    }

    private fun maxRemoteChangesetTimestamp(changesets: List<Changeset>): Long =
        changesets.maxOfOrNull { cs ->
            maxOf(
                maxDeltaTimestamp(cs.upserts),
                cs.tombstones.maxOfOrNull { it.deletedAt } ?: 0L,
            )
        } ?: 0L

    private fun maxClockSkewMs(remoteChangesets: List<Changeset>, localNowMs: Long): Long {
        var maxSkew = 0L
        for (changeset in remoteChangesets) {
            if (changeset.producedAt <= 0L) continue
            val skew = changeset.producedAt - localNowMs
            if (abs(skew) > abs(maxSkew)) {
                maxSkew = skew
            }
        }
        return maxSkew
    }
}
