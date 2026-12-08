package mihon.sync.engine

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import mihon.sync.core.merge.SyncMergePolicy
import mihon.sync.core.model.AndroidBackupCategory
import mihon.sync.core.model.AndroidBackupChapter
import mihon.sync.core.model.AndroidBackupManga
import mihon.sync.core.model.Changeset
import mihon.sync.core.model.EntityDelta
import mihon.sync.core.model.MangaKey
import mihon.sync.core.model.Tombstone
import mihon.sync.core.model.categoryKey
import mihon.sync.core.model.mangaKey
import mihon.sync.transport.api.SyncTransport
import org.junit.jupiter.api.Test

class SyncEngineEchoAndSkewTest {
    private class InMemoryTransport(
        val remote: MutableList<Changeset> = mutableListOf(),
    ) : SyncTransport {
        val pushed = mutableListOf<Changeset>()

        override suspend fun push(changeset: Changeset) {
            pushed += changeset
        }

        override suspend fun pull(sinceCursors: Map<String, Long>, excludeDeviceId: String?): List<Changeset> =
            remote.filter { it.deviceId != excludeDeviceId && it.cursor > (sinceCursors[it.deviceId] ?: 0L) }

        override suspend fun headCursor(excludeDeviceId: String?): Long =
            remote.filter { it.deviceId != excludeDeviceId }.maxOfOrNull { it.cursor } ?: 0L
    }

    /**
     * Stateful local repo that behaves like SQLite: `applyChangeset` writes incoming rows with
     * their remote `lastModifiedAt` timestamps, and `exportDelta(sinceCursor)` returns every row
     * whose timestamp is strictly greater than `sinceCursor` plus all categories.
     */
    private class StatefulLocalRepository : SyncLocalRepository {
        val mangas = linkedMapOf<MangaKey, AndroidBackupManga>()
        val categories = linkedMapOf<String, AndroidBackupCategory>()

        override suspend fun categoriesFingerprint(): String? =
            if (categories.isEmpty()) {
                null
            } else {
                categories.values.sortedBy { it.categoryKey.toKeyString() }
                    .joinToString("\n") { "${it.categoryKey.toKeyString()}|${it.order}|${it.flags}" }
            }

        override suspend fun exportDelta(sinceCursor: Long): EntityDelta {
            val dirtyMangas = mangas.values.filter { m ->
                m.lastModifiedAt > sinceCursor || m.chapters.any { it.lastModifiedAt > sinceCursor }
            }
            return EntityDelta(mangas = dirtyMangas, categories = categories.values.toList())
        }

        override suspend fun exportTombstones(sinceCursor: Long): List<Tombstone> = emptyList()

        override suspend fun applyChangeset(changeset: Changeset): SyncApplyResult {
            var inserted = 0
            var merged = 0
            for (cat in changeset.upserts.categories) {
                categories[cat.categoryKey.toKeyString()] = cat
            }
            for (incoming in changeset.upserts.mangas) {
                val existing = mangas[incoming.mangaKey]
                if (existing == null) {
                    mangas[incoming.mangaKey] = incoming
                    inserted++
                } else {
                    mangas[incoming.mangaKey] =
                        SyncMergePolicy.mergeManga(existing, "local", incoming, changeset.deviceId)
                    merged++
                }
            }
            return SyncApplyResult(mangaInserted = inserted, mangaMerged = merged)
        }
    }

    @Test
    fun `pull-only sync does not echo pulled peer rows back and stays clean on next sync`(): Unit = runBlocking {
        val repo = StatefulLocalRepository()
        val state = InMemorySyncStateStore("desktop")
        val transport = InMemoryTransport(
            remote = mutableListOf(
                Changeset(
                    deviceId = "phone",
                    cursor = 1L,
                    producedAt = 5_000L,
                    upserts = EntityDelta(
                        mangas = listOf(
                            AndroidBackupManga(
                                source = 1L,
                                url = "/peer/m1",
                                title = "Peer Manga",
                                lastModifiedAt = 5_000L,
                                chapters = listOf(
                                    AndroidBackupChapter(
                                        url = "/c1",
                                        name = "Ch 1",
                                        read = true,
                                        lastModifiedAt = 5_200L,
                                    ),
                                ),
                            ),
                        ),
                        categories = listOf(AndroidBackupCategory(name = "Action", order = 0, lastModifiedAt = 4_900L)),
                    ),
                ),
            ),
        )
        val engine = SyncEngine(repo, transport, state, clock = { 5_500L })

        val first = engine.syncNow()
        first.success shouldBe true
        first.pulledChangesetCount shouldBe 1
        first.mangaInserted shouldBe 1
        first.pushedChangeset shouldBe null
        transport.pushed shouldBe emptyList()
        state.getLastPushWatermark() shouldBe 5_200L

        // Second sync with no new local edits must still not push the pulled rows.
        val second = engine.syncNow()
        second.success shouldBe true
        second.pulledChangesetCount shouldBe 0
        second.pushedChangeset shouldBe null
        transport.pushed shouldBe emptyList()
    }

    @Test
    fun `sync pushes only locally edited manga when both sides edited different manga`(): Unit = runBlocking {
        val repo = StatefulLocalRepository()
        val localManga = AndroidBackupManga(source = 1L, url = "/local/m1", title = "Local", lastModifiedAt = 2_000L)
        repo.mangas[localManga.mangaKey] = localManga

        val state = InMemorySyncStateStore("desktop")
        val peerManga = AndroidBackupManga(source = 1L, url = "/peer/m2", title = "Peer", lastModifiedAt = 3_500L)
        val transport = InMemoryTransport(
            remote = mutableListOf(
                Changeset(
                    deviceId = "phone",
                    cursor = 1L,
                    producedAt = 3_500L,
                    upserts = EntityDelta(mangas = listOf(peerManga)),
                ),
            ),
        )
        val engine = SyncEngine(repo, transport, state, clock = { 4_000L })

        val report = engine.syncNow()
        report.success shouldBe true
        report.pulledChangesetCount shouldBe 1
        report.pushedChangeset?.upserts?.mangas?.map { it.url } shouldBe listOf("/local/m1")
        state.getLastPushWatermark() shouldBe 3_500L

        // Follow-up sync without edits must not echo `/peer/m2`.
        val followUp = engine.syncNow()
        followUp.pushedChangeset shouldBe null
        transport.pushed.size shouldBe 1
    }

    @Test
    fun `SyncReport reports signed maxRemoteClockSkewMs of largest-magnitude peer skew`(): Unit = runBlocking {
        val repo = StatefulLocalRepository()
        val state = InMemorySyncStateStore("desktop")
        val localNow = 10_000_000L
        val transport = InMemoryTransport(
            remote = mutableListOf(
                Changeset(
                    deviceId = "peer-ahead",
                    cursor = 1L,
                    producedAt = localNow + 120_000L,
                    upserts = EntityDelta(),
                ),
                Changeset(
                    deviceId = "peer-behind",
                    cursor = 1L,
                    producedAt = localNow - 600_000L,
                    upserts = EntityDelta(),
                ),
                Changeset(deviceId = "peer-legacy", cursor = 1L, producedAt = 0L, upserts = EntityDelta()),
            ),
        )

        val report = SyncEngine(repo, transport, state, clock = { localNow }).syncNow()
        report.success shouldBe true
        report.maxRemoteClockSkewMs shouldBe -600_000L

        val aheadOnlyTransport = InMemoryTransport(
            remote = mutableListOf(
                Changeset(
                    deviceId = "peer-far-ahead",
                    cursor = 1L,
                    producedAt = localNow + 900_000L,
                    upserts = EntityDelta(),
                ),
            ),
        )
        val aheadReport = SyncEngine(repo, aheadOnlyTransport, InMemorySyncStateStore("desktop"), clock = {
            localNow
        }).syncNow()
        aheadReport.success shouldBe true
        aheadReport.maxRemoteClockSkewMs shouldBe 900_000L
    }
}
