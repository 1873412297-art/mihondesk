package mihon.desktop.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import mihon.desktop.library.repository.LibraryDatabaseCleaner
import mihon.desktop.library.repository.NonLibrarySourceCount
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.preferences.ThemeMode
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.desktop.security.DesktopAppLockController
import mihon.desktop.ui.UI_TEST_TIMEOUT
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class SettingsScreenTest {

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `clear database requires source selection and confirmation`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val store = DesktopPreferenceStore(tempDir.resolve("clear-ui.properties"))
        val removed = java.util.concurrent.atomic.AtomicInteger(0)
        val keptRead = java.util.concurrent.atomic.AtomicBoolean(false)
        val cleaner = object : LibraryDatabaseCleaner {
            override fun nonLibrarySourceCounts() = if (removed.get() == 0) {
                listOf(NonLibrarySourceCount(42L, "Example", 2))
            } else {
                emptyList()
            }

            override fun clearNonLibraryManga(sourceIds: Set<Long>, keepReadManga: Boolean): Int {
                sourceIds shouldBe setOf(42L)
                keptRead.set(keepReadManga)
                return removed.incrementAndGet()
            }
        }
        setContent {
            Box(Modifier.requiredSize(1024.dp, 768.dp)) {
                SettingsScreen(
                    preferenceStore = store,
                    readerSettingsStore = DesktopReaderSettingsStore(store),
                    databaseCleaner = cleaner,
                )
            }
        }
        onNodeWithTag("settings-section-Advanced").performScrollTo().performClick()
        // The pane loads the source counts through withContext(Dispatchers.IO).
        waitUntil(timeoutMillis = 30_000) {
            onAllNodes(
                androidx.compose.ui.test.hasTestTag("clear-database-source-42"),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag("clear-database-source-42").performScrollTo().performClick()
        removed.get() shouldBe 0
        onNodeWithTag("clear-database-button").performScrollTo().performClick()
        removed.get() shouldBe 0
        onNodeWithTag("clear-database-confirm").performClick()
        waitUntil(timeoutMillis = 30_000) { removed.get() == 1 }
        keptRead.get() shouldBe true
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings search finds an option and opens its section`() = runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
        val store = DesktopPreferenceStore(tempDir.resolve("search.properties"))
        setContent {
            Box(Modifier.requiredSize(1024.dp, 768.dp)) {
                SettingsScreen(preferenceStore = store, readerSettingsStore = DesktopReaderSettingsStore(store))
            }
        }

        onNodeWithTag("settings-search").performTextInput("download location")
        onNodeWithTag("settings-search-result-downloads-location").assertExists()
        onNodeWithTag("settings-search-result-downloads-location").performClick()
        onNodeWithTag("settings-search-pane").assertDoesNotExist()
        onNodeWithTag("download-storage-input").assertExists()

        onNodeWithTag("settings-search").performTextReplacement("nothingmatches123")
        onNodeWithTag("settings-search-empty").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `backup path draft cannot redirect automatic backups until validated and saved`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val store = DesktopPreferenceStore(tempDir.resolve("backup-path.properties"))
        setContent {
            Box(Modifier.requiredSize(1024.dp, 768.dp)) {
                SettingsScreen(preferenceStore = store, readerSettingsStore = DesktopReaderSettingsStore(store))
            }
        }
        onNodeWithTag("settings-section-Backup").performScrollTo().performClick()
        onNodeWithTag("backup-storage-input").performScrollTo().performTextReplacement("relative-folder")
        store.load().backupStoragePath shouldBe ""
        onNodeWithTag("backup-storage-save").performScrollTo().performClick()
        waitUntil(timeoutMillis = 30_000) {
            onAllNodes(androidx.compose.ui.test.hasTestTag("backup-storage-error")).fetchSemanticsNodes().isNotEmpty()
        }
        store.load().backupStoragePath shouldBe ""
        val target = tempDir.resolve("备份 folder")
        onNodeWithTag("backup-storage-input").performScrollTo().performTextReplacement(target.toString())
        runOnIdle {
            store.updatePreferences { it.copy(lastAutoBackupEpochMillis = 123L, desktopNotificationsEnabled = false) }
        }
        onNodeWithTag("backup-storage-save").performScrollTo().performClick()
        waitUntil(timeoutMillis = 30_000) { store.load().backupStoragePath == target.toString() }
        onNodeWithTag("backup-storage-saved").assertExists()
        store.load().lastAutoBackupEpochMillis shouldBe 123L
        store.load().desktopNotificationsEnabled shouldBe false
        java.nio.file.Files.isDirectory(target) shouldBe true
        java.nio.file.Files.list(target).use { it.count() } shouldBe 0L
        onNodeWithTag("backup-storage-default").performScrollTo().performClick()
        store.load().backupStoragePath shouldBe target.toString()
        onNodeWithTag("backup-storage-save").performScrollTo().performClick()
        waitUntil(timeoutMillis = 30_000) { store.load().backupStoragePath.isEmpty() }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `download path draft is validated before save and preserves other settings`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val store = DesktopPreferenceStore(tempDir.resolve("path-draft.properties"))
        setContent {
            Box(Modifier.requiredSize(1024.dp, 768.dp)) {
                SettingsScreen(preferenceStore = store, readerSettingsStore = DesktopReaderSettingsStore(store))
            }
        }
        onNodeWithTag("settings-section-Downloads").performClick()
        onNodeWithTag("download-storage-input").performTextReplacement("relative-folder")
        store.load().downloadStoragePath shouldBe ""
        onNodeWithTag("download-storage-save").performClick()
        waitUntil(timeoutMillis = 30_000) {
            onAllNodes(androidx.compose.ui.test.hasTestTag("download-storage-error")).fetchSemanticsNodes().isNotEmpty()
        }
        store.load().downloadStoragePath shouldBe ""
        val target = tempDir.resolve("new-downloads")
        onNodeWithTag("download-storage-input").performTextReplacement(target.toString())
        runOnIdle { store.updatePreferences { it.copy(desktopNotificationsEnabled = false) } }
        onNodeWithTag("download-storage-save").performClick()
        waitUntil(timeoutMillis = 30_000) { store.load().downloadStoragePath == target.toString() }
        onNodeWithTag("download-storage-saved").assertExists()
        store.load().desktopNotificationsEnabled shouldBe false
        java.nio.file.Files.isDirectory(target) shouldBe true
        java.nio.file.Files.list(target).use { it.count() } shouldBe 0L
        onNodeWithTag("download-storage-default").performClick()
        store.load().downloadStoragePath shouldBe target.toString()
        onNodeWithTag("download-storage-save").performClick()
        waitUntil(timeoutMillis = 30_000) { store.load().downloadStoragePath.isEmpty() }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `changing theme preserves settings changed while the pane was open`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val store = DesktopPreferenceStore(tempDir.resolve("concurrent.properties"))
        setContent {
            Box(Modifier.requiredSize(1024.dp, 768.dp)) {
                SettingsScreen(preferenceStore = store, readerSettingsStore = DesktopReaderSettingsStore(store))
            }
        }
        onNodeWithTag("settings-section-Appearance").performClick()
        runOnIdle {
            store.update {
                setProperty("library.filter_unread", "Include")
                setProperty("download.storage_path", "D:/new-downloads")
                setProperty("backup.last_epoch_millis", "123456")
                setProperty("notifications.desktop_enabled", "false")
            }
        }
        onNodeWithTag("theme-button-Dark").performClick()
        store.load().run {
            themeMode shouldBe ThemeMode.Dark
            libraryFilterUnread shouldBe "Include"
            downloadStoragePath shouldBe "D:/new-downloads"
            lastAutoBackupEpochMillis shouldBe 123456L
            desktopNotificationsEnabled shouldBe false
        }
    }

    @TempDir
    lateinit var tempDir: Path

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings screen displays sections and switches panes`() = runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
        val prefStore = DesktopPreferenceStore(tempDir.resolve("preferences.properties"))
        val readerSettingsStore = DesktopReaderSettingsStore(prefStore)

        var exportBackupClicked = false
        var importBackupClicked = false

        setContent {
            Box(modifier = Modifier.requiredSize(800.dp, 600.dp)) {
                SettingsScreen(
                    preferenceStore = prefStore,
                    readerSettingsStore = readerSettingsStore,
                    diagnosticService = null,
                    onImportBackup = { importBackupClicked = true },
                    onExportBackup = { exportBackupClicked = true },
                )
            }
        }

        onNodeWithTag("settings-screen").assertExists()
        onNodeWithTag("settings-section-General").assertExists()
        onNodeWithText("Application Info").assertExists()

        // Switch to Appearance
        onNodeWithTag("settings-section-Appearance").performClick()
        onNodeWithText("Theme Mode").assertExists()
        onNodeWithTag("theme-button-Dark").performClick()
        prefStore.load().themeMode shouldBe ThemeMode.Dark

        // Switch to Backup
        onNodeWithTag("settings-section-Backup").performScrollTo().performClick()
        onNodeWithText("Cross-Platform Backup Exchange").assertExists()
        onNodeWithTag("settings-export-backup-button").performClick()
        exportBackupClicked shouldBe true
        onNodeWithTag("settings-import-backup-button").performClick()
        importBackupClicked shouldBe true

        // Switch to Advanced
        onNodeWithTag("settings-section-Advanced").performScrollTo().performClick()
        onNodeWithText("Database & System Diagnostics").assertExists()
        onNodeWithTag("check-integrity-button").assertExists()
        onNodeWithTag("export-diagnostic-bundle-button").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `about screen displays application info`() = runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
        setContent {
            Box(modifier = Modifier.requiredSize(800.dp, 600.dp)) {
                AboutScreen()
            }
        }

        onNodeWithTag("about-screen").assertExists()
        onNodeWithText("About Mihondesk").assertExists()
        onNodeWithText("Licensed under the Apache License, Version 2.0.").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings screen allows selecting Simplified Chinese and saves preference`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val prefStore = DesktopPreferenceStore(tempDir.resolve("preferences.properties"))
        val readerSettingsStore = DesktopReaderSettingsStore(prefStore)

        setContent {
            Box(modifier = Modifier.requiredSize(800.dp, 600.dp)) {
                SettingsScreen(
                    preferenceStore = prefStore,
                    readerSettingsStore = readerSettingsStore,
                    diagnosticService = null,
                )
            }
        }

        onNodeWithTag("language-button-SimplifiedChinese").assertExists()
        onNodeWithTag("language-button-SimplifiedChinese").performClick()
        prefStore.load().language shouldBe mihon.desktop.i18n.AppLanguage.SimplifiedChinese
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `about screen renders in Simplified Chinese when Chinese strings are provided`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        setContent {
            mihon.desktop.i18n.ProvideDesktopStrings(mihon.desktop.i18n.AppLanguage.SimplifiedChinese) {
                Box(modifier = Modifier.requiredSize(800.dp, 600.dp)) {
                    AboutScreen()
                }
            }
        }

        onNodeWithTag("about-screen").assertExists()
        onNodeWithText("关于 Mihondesk").assertExists()
        onNodeWithText("开源许可证").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings screen displays downloads and tracking panes and updates preferences`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val prefStore = DesktopPreferenceStore(tempDir.resolve("preferences-down-track.properties"))
        val readerSettingsStore = DesktopReaderSettingsStore(prefStore)
        val trackerStore = mihon.desktop.track.DesktopTrackerStore(prefStore)
        val trackerManager = mihon.desktop.track.DesktopTrackerManager(store = trackerStore)
        val activeDownloads = tempDir.resolve("active-downloads")

        setContent {
            Box(modifier = Modifier.requiredSize(800.dp, 600.dp)) {
                SettingsScreen(
                    preferenceStore = prefStore,
                    readerSettingsStore = readerSettingsStore,
                    diagnosticService = null,
                    trackerManager = trackerManager,
                    downloadsDir = activeDownloads,
                )
            }
        }

        // Switch to Downloads pane
        onNodeWithTag("settings-section-Downloads").performClick()
        onNodeWithTag("download-storage-input").assertExists()
        onNodeWithTag("download-storage-choose").assertExists()
        onNodeWithText("Currently used: $activeDownloads").assertExists()
        onNodeWithTag("parallel-downloads-5").performClick()
        prefStore.load().downloadParallelCount shouldBe 5
        onNodeWithTag("parallel-pages-3").performClick()
        prefStore.load().downloadPageParallelCount shouldBe 3
        onNodeWithTag("download-ahead-2").performScrollTo().performClick()
        prefStore.load().downloadAhead shouldBe 2
        onNodeWithTag("delete-downloaded-read-switch").performScrollTo().performClick()
        prefStore.load().deleteDownloadedRead shouldBe true
        onNodeWithTag("save-downloaded-chapter-as-cbz-checkbox").performScrollTo().performClick()
        prefStore.load().saveChapterAsCbz shouldBe true
        onNodeWithTag("split-tall-images-checkbox").performScrollTo().performClick()
        prefStore.load().splitTallImages shouldBe true

        // Switch to Tracking pane
        onNodeWithTag("settings-section-Tracking").performClick()
        onNodeWithTag("tracker-setting-card-1").assertExists() // MAL
        onNodeWithTag("tracker-login-1").assertExists()
        onNodeWithTag("tracker-setting-card-2").assertExists() // AniList
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings screen allows toggling incognito mode and configuring automated backups`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val prefStore = DesktopPreferenceStore(tempDir.resolve("preferences-incognito-backup.properties"))
        val readerSettingsStore = DesktopReaderSettingsStore(prefStore)

        setContent {
            Box(modifier = Modifier.requiredSize(900.dp, 700.dp)) {
                SettingsScreen(
                    preferenceStore = prefStore,
                    readerSettingsStore = readerSettingsStore,
                )
            }
        }

        // Toggle incognito mode in General pane
        onNodeWithTag("incognito-switch").performScrollTo().performClick()
        prefStore.load().incognitoMode shouldBe true

        // Switch to Backup pane
        onNodeWithTag("settings-section-Backup").performScrollTo().performClick()
        onNodeWithTag("backup-interval-24").performScrollTo().performClick()
        prefStore.load().backupIntervalHours shouldBe 24

        onNodeWithTag("backup-retention-5").performScrollTo().performClick()
        prefStore.load().backupRetentionCount shouldBe 5
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings screen allows configuring library update and opening cookie manager`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val prefStore = DesktopPreferenceStore(tempDir.resolve("preferences-library-update.properties"))
        val readerSettingsStore = DesktopReaderSettingsStore(prefStore)
        var cookieManagerOpened = false

        setContent {
            Box(modifier = Modifier.requiredSize(900.dp, 700.dp)) {
                SettingsScreen(
                    preferenceStore = prefStore,
                    readerSettingsStore = readerSettingsStore,
                    onOpenCookieManager = { cookieManagerOpened = true },
                )
            }
        }

        // Switch to Library pane
        onNodeWithTag("settings-section-Library").performClick()
        onNodeWithTag("update-interval-12").performClick()
        prefStore.load().libraryUpdateIntervalHours shouldBe 12

        onNodeWithTag("skip-completed-switch").performClick()
        prefStore.load().libraryUpdateSkipCompleted shouldBe false

        onNodeWithTag("skip-started-switch").performScrollTo().performClick()
        prefStore.load().libraryUpdateSkipStarted shouldBe true

        onNodeWithTag("update-include-categories").performScrollTo().performTextInput("2,7")
        prefStore.load().libraryUpdateCategories shouldBe setOf(2L, 7L)

        onNodeWithTag("update-exclude-categories").performScrollTo().performTextInput("9")
        prefStore.load().libraryUpdateCategoriesExclude shouldBe setOf(9L)

        onNodeWithTag("desktop-notifications-hide-content-switch").performScrollTo().performClick()
        prefStore.load().desktopNotificationsHideContent shouldBe true

        onNodeWithTag("auto-download-new-switch").performClick()
        prefStore.load().autoDownloadNewChapters shouldBe true

        // Switch to Advanced pane
        onNodeWithTag("settings-section-Advanced").performScrollTo().performClick()
        onNodeWithTag("open-cookie-manager-button").performScrollTo().performClick()
        cookieManagerOpened shouldBe true
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings screen configures app lock security controls`() = runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
        val prefStore = DesktopPreferenceStore(tempDir.resolve("preferences-security.properties"))
        val readerSettingsStore = DesktopReaderSettingsStore(prefStore)
        val appLockController = DesktopAppLockController(prefStore, clock = { 0L })

        setContent {
            Box(modifier = Modifier.requiredSize(900.dp, 800.dp)) {
                SettingsScreen(
                    preferenceStore = prefStore,
                    readerSettingsStore = readerSettingsStore,
                    appLockController = appLockController,
                )
            }
        }

        onNodeWithTag("settings-section-Security").performClick()
        onNodeWithTag("security-status-text").assertExists()
        onNodeWithTag("security-enable-switch").assertExists()

        // Set a PIN and enable the lock.
        onNodeWithTag("security-pin-field").performScrollTo().performTextInput("1234")
        onNodeWithTag("security-pin-confirm-field").performScrollTo().performTextInput("1234")
        onNodeWithTag("security-enable-button").performScrollTo().performClick()

        val enabled = prefStore.load()
        enabled.appLockEnabled shouldBe true
        enabled.appLockPinHash.isNotBlank() shouldBe true
        enabled.appLockPinHash shouldNotBe "1234"
        enabled.appLockPinSalt.isNotBlank() shouldBe true
        enabled.appLockPinIterations shouldBe mihon.desktop.security.PinHasher.DEFAULT_ITERATIONS

        // Configure lock behavior.
        onNodeWithTag("security-lock-on-startup-switch").performScrollTo().performClick()
        prefStore.load().appLockOnStartup shouldBe false
        onNodeWithTag("security-timeout-1").performScrollTo().performClick()
        prefStore.load().appLockIdleTimeoutMinutes shouldBe 1

        // Change the PIN.
        onNodeWithTag("security-current-pin-field").performScrollTo().performTextInput("1234")
        onNodeWithTag("security-new-pin-field").performScrollTo().performTextInput("5678")
        onNodeWithTag("security-new-pin-confirm-field").performScrollTo().performTextInput("5678")
        onNodeWithTag("security-change-pin-button").performScrollTo().performClick()
        appLockController.verifyPin("5678") shouldBe true
        appLockController.verifyPin("1234") shouldBe false

        // Manual lock from settings.
        onNodeWithTag("security-lock-now-button").performScrollTo().performClick()
        appLockController.isLocked.value shouldBe true
        appLockController.unlock("5678") shouldBe mihon.desktop.security.UnlockResult.Success

        // Disable button requires current PIN verification; wrong PIN keeps the lock enabled.
        onNodeWithTag("security-disable-button").performScrollTo().performClick()
        onNodeWithTag(DISABLE_LOCK_PIN_FIELD_TEST_TAG).performTextInput("0000")
        onNodeWithTag(DISABLE_LOCK_CONFIRM_BUTTON_TEST_TAG).performClick()
        onNodeWithTag(DISABLE_LOCK_ERROR_TEST_TAG).assertExists()
        prefStore.load().appLockEnabled shouldBe true
        onNodeWithTag(DISABLE_LOCK_CANCEL_BUTTON_TEST_TAG).performClick()

        // Toggling the enable switch off also requires current PIN verification.
        onNodeWithTag("security-enable-switch").performScrollTo().performClick()
        onNodeWithTag(DISABLE_LOCK_PIN_FIELD_TEST_TAG).performTextInput("5678")
        onNodeWithTag(DISABLE_LOCK_CONFIRM_BUTTON_TEST_TAG).performClick()
        prefStore.load().appLockEnabled shouldBe false
        prefStore.load().appLockPinHash shouldBe ""
        prefStore.load().appLockPinSalt shouldBe ""
        prefStore.load().appLockPinIterations shouldBe 0
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `disable lock dialog supports system identity verification fallback`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val prefStore = DesktopPreferenceStore(tempDir.resolve("preferences-security-sysauth.properties"))
        val readerSettingsStore = DesktopReaderSettingsStore(prefStore)
        var authResult: mihon.desktop.security.SystemAuthResult = mihon.desktop.security.SystemAuthResult.Failed
        val appLockController = DesktopAppLockController(
            preferenceStore = prefStore,
            clock = { 0L },
            systemAuthenticator = mihon.desktop.security.SystemUserAuthenticator { _, _ -> authResult },
        )
        appLockController.enableWithPin("1234")

        setContent {
            Box(modifier = Modifier.requiredSize(900.dp, 800.dp)) {
                SettingsScreen(
                    preferenceStore = prefStore,
                    readerSettingsStore = readerSettingsStore,
                    appLockController = appLockController,
                )
            }
        }

        onNodeWithTag("settings-section-Security").performClick()
        onNodeWithTag("security-disable-button").performScrollTo().performClick()
        onNodeWithTag(DISABLE_LOCK_SYSTEM_AUTH_BUTTON_TEST_TAG).performClick()
        waitForIdle()
        onNodeWithTag(DISABLE_LOCK_ERROR_TEST_TAG).assertExists()
        prefStore.load().appLockEnabled shouldBe true

        authResult = mihon.desktop.security.SystemAuthResult.Verified
        onNodeWithTag(DISABLE_LOCK_SYSTEM_AUTH_BUTTON_TEST_TAG).performClick()
        waitForIdle()
        prefStore.load().appLockEnabled shouldBe false
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `general settings handles nsfw switch, reset hidden sources, and reshow onboarding`(
        @TempDir tempDir: Path,
    ) = runComposeUiTest(testTimeout = UI_TEST_TIMEOUT) {
        val prefStore = DesktopPreferenceStore(tempDir.resolve("prefs.properties"))
        prefStore.updatePreferences {
            it.copy(
                showNsfwSources = false,
                hiddenSourceIds = setOf(101L, 102L),
            )
        }
        var onboardingTriggered = false

        setContent {
            Box(Modifier.requiredSize(1024.dp, 768.dp)) {
                SettingsScreen(
                    preferenceStore = prefStore,
                    readerSettingsStore = DesktopReaderSettingsStore(prefStore),
                    onOpenOnboarding = { onboardingTriggered = true },
                )
            }
        }

        onNodeWithTag("settings-show-nsfw-switch").performScrollTo().performClick()
        prefStore.load().showNsfwSources shouldBe true

        onNodeWithTag("settings-reset-hidden-sources").performScrollTo().performClick()
        prefStore.load().hiddenSourceIds shouldBe emptySet()

        onNodeWithTag("settings-reshow-onboarding-btn").performScrollTo().performClick()
        onboardingTriggered shouldBe true
    }
}
