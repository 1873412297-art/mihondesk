package mihon.desktop.library.sync

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import mihon.desktop.library.db.DesktopLibraryDatabaseFactory
import mihon.desktop.library.model.CategoryRecord
import mihon.desktop.library.model.ChapterRecord
import mihon.desktop.library.model.HistoryRecord
import mihon.desktop.library.model.MangaRecord
import mihon.desktop.library.model.TrackingRecord
import mihon.sync.core.merge.BookmarkIntent
import mihon.sync.core.merge.CategoryIntent
import mihon.sync.core.merge.ReadIntent
import mihon.sync.core.model.AndroidBackupCategory
import mihon.sync.core.model.AndroidBackupChapter
import mihon.sync.core.model.AndroidBackupManga
import mihon.sync.core.model.Changeset
import mihon.sync.core.model.EntityDelta
import mihon.sync.core.model.EntityType
import mihon.sync.core.model.Tombstone
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class SqlDelightSyncPipelineTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `category tombstone exports, applies, respects newer local edits, and clears on revival`(): Unit = runBlocking {
        DesktopLibraryDatabaseFactory.open(tempDir.resolve("cat-tombstone.db")).use { repo ->
            val syncRepo = SqlDelightSyncLocalRepository(repo.database)
            val catId = repo.upsertCategory(CategoryRecord(name = "Action"))
            val mangaId = repo.insertManga(MangaRecord(sourceId = 10, url = "/m", title = "M", lastModifiedAt = 100L))
            repo.setMangaCategories(mangaId, listOf(catId))
            val beforeDelete = repo.findManga(10, "/m")!!.lastModifiedAt

            repo.deleteCategory(catId)

            val tombstones = syncRepo.exportTombstones(sinceCursor = 0L)
            tombstones.size shouldBe 1
            tombstones.single().entityType shouldBe EntityType.CATEGORY
            tombstones.single().entityKey shouldBe "action"
            (repo.findManga(10, "/m")!!.lastModifiedAt >= beforeDelete) shouldBe true

            // Recreating the category clears the older tombstone.
            val revivedId = repo.upsertCategory(CategoryRecord(name = "Action"))
            syncRepo.exportTombstones(sinceCursor = 0L).shouldBeEmpty()

            // Stale remote tombstone does not delete a newer local category.
            syncRepo.applyChangeset(tombstoneChangeset(Tombstone(EntityType.CATEGORY, "action", deletedAt = 1L)))
            repo.categoriesSnapshot().map { it.id } shouldContainExactly listOf(revivedId)

            // Newer remote tombstone deletes the matching category.
            val futureTs = System.currentTimeMillis() + 60_000L
            syncRepo.applyChangeset(tombstoneChangeset(Tombstone(EntityType.CATEGORY, "action", deletedAt = futureTs)))
            repo.categoriesSnapshot().shouldBeEmpty()
        }
    }

    @Test
    fun `history delete and clearAll record tombstones, apply cleanly, and clear on revival`(): Unit = runBlocking {
        DesktopLibraryDatabaseFactory.open(tempDir.resolve("hist-tombstone.db")).use { repo ->
            val syncRepo = SqlDelightSyncLocalRepository(repo.database)
            val mangaId = repo.insertManga(MangaRecord(sourceId = 5, url = "/m", title = "M"))
            val ch1 = repo.insertChapter(ChapterRecord(mangaId = mangaId, url = "/c1", name = "C1"))
            val ch2 = repo.insertChapter(ChapterRecord(mangaId = mangaId, url = "/c2", name = "C2"))
            repo.upsertHistory(HistoryRecord(ch1, lastRead = 100L, readDuration = 10L))
            repo.upsertHistory(HistoryRecord(ch2, lastRead = 200L, readDuration = 20L))

            repo.deleteHistory(ch1)
            syncRepo.exportTombstones(0L).map { it.entityKey } shouldContainExactly listOf("5:/m::/c1")

            // Re-upserting history revives it and clears its tombstone.
            repo.upsertHistory(HistoryRecord(ch1, lastRead = 300L, readDuration = 30L))
            syncRepo.exportTombstones(0L).shouldBeEmpty()

            // Stale tombstone ignored when local history is newer; newer tombstone deletes it.
            syncRepo.applyChangeset(tombstoneChangeset(Tombstone(EntityType.HISTORY, "5:/m::/c1", deletedAt = 250L)))
            repo.historySnapshot().size shouldBe 2
            syncRepo.applyChangeset(tombstoneChangeset(Tombstone(EntityType.HISTORY, "5:/m::/c1", deletedAt = 400L)))
            repo.historySnapshot().map { it.chapterId } shouldContainExactly listOf(ch2)

            // clearAllHistory records tombstones for remaining rows.
            repo.clearAllHistory()
            syncRepo.exportTombstones(0L).map { it.entityKey } shouldContainExactly listOf("5:/m::/c2")
        }
    }

    @Test
    fun `tracking insert bumps manga timestamp, delete records tombstone, and apply deletes tracking`(): Unit =
        runBlocking {
            DesktopLibraryDatabaseFactory.open(tempDir.resolve("track-tombstone.db")).use { repo ->
                val syncRepo = SqlDelightSyncLocalRepository(repo.database)
                val mangaId = repo.insertManga(MangaRecord(sourceId = 7, url = "/m", title = "M", lastModifiedAt = 50L))
                repo.insertTracking(TrackingRecord(mangaId = mangaId, trackerId = 1, remoteId = 100, title = "M"))
                (repo.findManga(7, "/m")!!.lastModifiedAt > 50L) shouldBe true

                repo.deleteTracking(mangaId, 1L)
                val tombstones = syncRepo.exportTombstones(0L)
                tombstones.single().entityType shouldBe EntityType.TRACKING
                tombstones.single().entityKey shouldBe "7:/m::1"

                // Revival clears tombstone.
                repo.insertTracking(TrackingRecord(mangaId = mangaId, trackerId = 1, remoteId = 101, title = "M"))
                syncRepo.exportTombstones(0L).shouldBeEmpty()

                // Applying incoming tracking tombstone deletes local row.
                syncRepo.applyChangeset(tombstoneChangeset(Tombstone(EntityType.TRACKING, "7:/m::1", deletedAt = 999L)))
                repo.trackingSnapshot(mangaId).shouldBeEmpty()
            }
        }

    @Test
    fun `setMangaCategories uses LWW so older peer chapter reads do not overwrite local categories`(): Unit =
        runBlocking {
            DesktopLibraryDatabaseFactory.open(tempDir.resolve("cat-lww.db")).use { repo ->
                val syncRepo = SqlDelightSyncLocalRepository(repo.database)
                val actionId = repo.upsertCategory(CategoryRecord(name = "Action"))
                val sciFiId = repo.upsertCategory(CategoryRecord(name = "Sci-Fi"))
                val mangaId = repo.insertManga(
                    MangaRecord(sourceId = 10, url = "/m", title = "M", lastModifiedAt = 100L),
                )

                repo.setMangaCategories(mangaId, listOf(actionId))
                val updated = repo.findManga(10, "/m")!!
                (updated.lastModifiedAt > 100L) shouldBe true
                val localCatTs = CategoryIntent.timeOf(updated.memoJson)
                (localCatTs > 100L) shouldBe true

                // Peer only read a chapter (manga metadata & category timestamp are older than localCatTs).
                val olderPeerChangeset = Changeset(
                    deviceId = "peer",
                    cursor = 1L,
                    producedAt = localCatTs,
                    upserts = EntityDelta(
                        categories = listOf(
                            AndroidBackupCategory(name = "Action", order = 0, lastModifiedAt = 10L),
                            AndroidBackupCategory(name = "Sci-Fi", order = 1, lastModifiedAt = 10L),
                        ),
                        mangas = listOf(
                            AndroidBackupManga(
                                source = 10,
                                url = "/m",
                                title = "M",
                                lastModifiedAt = 100L,
                                categories = listOf(1L),
                                chapters = listOf(
                                    AndroidBackupChapter(
                                        url = "/c1",
                                        name = "C1",
                                        read = true,
                                        lastModifiedAt = localCatTs + 50L,
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
                syncRepo.applyChangeset(olderPeerChangeset)
                repo.mangaSnapshot(mangaId)!!.categories.map { it.id } shouldContainExactly listOf(actionId)
                repo.findChapter(mangaId, "/c1")!!.read shouldBe true

                // Newer peer category assignment + category reorder both apply cleanly.
                val newerTs = localCatTs + 10_000L
                val newerPeerChangeset = Changeset(
                    deviceId = "peer",
                    cursor = 2L,
                    producedAt = newerTs,
                    upserts = EntityDelta(
                        categories = listOf(
                            AndroidBackupCategory(name = "Action", order = 5, lastModifiedAt = newerTs),
                            AndroidBackupCategory(name = "Sci-Fi", order = 0, lastModifiedAt = newerTs),
                        ),
                        mangas = listOf(
                            AndroidBackupManga(
                                source = 10,
                                url = "/m",
                                title = "M",
                                lastModifiedAt = newerTs,
                                categories = listOf(0L),
                                memo = CategoryIntent.stamp("{}", newerTs).encodeToByteArray(),
                            ),
                        ),
                    ),
                )
                syncRepo.applyChangeset(newerPeerChangeset)
                repo.mangaSnapshot(mangaId)!!.categories.map { it.id } shouldContainExactly listOf(sciFiId)
                repo.categoriesSnapshot().map { it.name to it.sortOrder } shouldContainExactly
                    listOf("Sci-Fi" to 0L, "Action" to 5L)
            }
        }

    @Test
    fun `unbookmarking and unread page-reset sync cleanly across peers`(): Unit = runBlocking {
        DesktopLibraryDatabaseFactory.open(tempDir.resolve("bookmark-unread.db")).use { repo ->
            val syncRepo = SqlDelightSyncLocalRepository(repo.database)
            val mangaId = repo.insertManga(MangaRecord(sourceId = 10, url = "/m", title = "M", lastModifiedAt = 100L))
            repo.insertChapter(
                ChapterRecord(
                    mangaId = mangaId,
                    url = "/c1",
                    name = "C1",
                    read = true,
                    bookmark = true,
                    lastPageRead = 25L,
                    lastModifiedAt = 100L,
                ),
            )
            val chapter = repo.findChapter(mangaId, "/c1")!!

            // Unbookmark locally stamps BookmarkIntent and bumps lastModifiedAt.
            repo.updateChapter(chapter.copy(bookmark = false))
            val unbookmarked = repo.findChapter(mangaId, "/c1")!!
            unbookmarked.bookmark shouldBe false
            (BookmarkIntent.timeOf(unbookmarked.memoJson, BookmarkIntent.UNBOOKMARK_AT) > 100L) shouldBe true

            // Peer with older bookmark=true does not re-bookmark it.
            val stalePeerBookmark = Changeset(
                deviceId = "peer",
                cursor = 1L,
                producedAt = 200L,
                upserts = EntityDelta(
                    mangas = listOf(
                        AndroidBackupManga(
                            source = 10,
                            url = "/m",
                            chapters = listOf(
                                AndroidBackupChapter(
                                    url = "/c1",
                                    name = "C1",
                                    read = true,
                                    bookmark = true,
                                    lastPageRead = 25L,
                                    lastModifiedAt = 150L,
                                ),
                            ),
                        ),
                    ),
                ),
            )
            syncRepo.applyChangeset(stalePeerBookmark)
            repo.findChapter(mangaId, "/c1")!!.bookmark shouldBe false

            // Deliberate unread with page reset to 0 from newer peer resets lastPageRead to 0.
            val unreadAt = unbookmarked.lastModifiedAt + 5_000L
            val peerUnreadReset = Changeset(
                deviceId = "peer",
                cursor = 2L,
                producedAt = unreadAt,
                upserts = EntityDelta(
                    mangas = listOf(
                        AndroidBackupManga(
                            source = 10,
                            url = "/m",
                            chapters = listOf(
                                AndroidBackupChapter(
                                    url = "/c1",
                                    name = "C1",
                                    read = false,
                                    bookmark = false,
                                    lastPageRead = 0L,
                                    lastModifiedAt = unreadAt,
                                    memo = ReadIntent.stamp("{}", read = false, at = unreadAt).encodeToByteArray(),
                                ),
                            ),
                        ),
                    ),
                ),
            )
            syncRepo.applyChangeset(peerUnreadReset)
            val afterUnread = repo.findChapter(mangaId, "/c1")!!
            afterUnread.read shouldBe false
            afterUnread.lastPageRead shouldBe 0L
        }
    }

    @Test
    fun `exportDelta skips unchanged chapters when sinceCursor is positive and exports all when zero`(): Unit =
        runBlocking {
            DesktopLibraryDatabaseFactory.open(tempDir.resolve("delta-chapters.db")).use { repo ->
                val syncRepo = SqlDelightSyncLocalRepository(repo.database)
                val mangaId = repo.insertManga(
                    MangaRecord(sourceId = 10, url = "/m", title = "Long Manga", lastModifiedAt = 500L),
                )
                repo.insertChapter(ChapterRecord(mangaId = mangaId, url = "/c1", name = "C1", lastModifiedAt = 100L))
                repo.insertChapter(ChapterRecord(mangaId = mangaId, url = "/c2", name = "C2", lastModifiedAt = 200L))
                repo.insertChapter(ChapterRecord(mangaId = mangaId, url = "/c3", name = "C3", lastModifiedAt = 600L))

                val full = syncRepo.exportDelta(sinceCursor = 0L)
                full.mangas.single().chapters.map { it.url }.toSet() shouldBe setOf("/c1", "/c2", "/c3")

                val incremental = syncRepo.exportDelta(sinceCursor = 300L)
                incremental.mangas.single().chapters.map { it.url } shouldContainExactly listOf("/c3")
            }
        }

    private fun tombstoneChangeset(vararg tombstones: Tombstone): Changeset = Changeset(
        deviceId = "remote",
        cursor = 1L,
        producedAt = 1L,
        upserts = EntityDelta(),
        tombstones = tombstones.toList(),
    )
}
