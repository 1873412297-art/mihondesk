package mihon.companion

import android.content.Context
import android.content.pm.ApplicationInfo
import kotlinx.coroutines.Dispatchers
import mihon.companion.data.FileSyncStateStore
import mihon.companion.data.LibraryStore
import mihon.companion.mihonfolder.MihonAutoImporter
import mihon.companion.mihonfolder.SafMihonBackupSource
import mihon.companion.sync.AuthRetryingSnapshotStore
import mihon.companion.sync.CompanionSyncService
import mihon.companion.sync.DriveAuthorizer
import mihon.companion.sync.DriveTokenSource
import mihon.companion.sync.LibraryRefresher
import mihon.companion.sync.SyncScheduler
import mihon.companion.update.ApkInstaller
import mihon.companion.update.CompanionUpdateManager
import mihon.companion.update.CompanionUpdateService
import mihon.sync.transport.gdrive.DriveRestSnapshotStore
import mihon.sync.transport.gdrive.GoogleDriveTransport
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Composition root: wires storage, the Mihon folder, Google authorization and the shared Drive transport. */
class CompanionRuntime(
    val library: LibraryStore,
    val sync: CompanionSyncService,
    val authorizer: DriveAuthorizer,
    val scheduler: SyncScheduler,
    val mihonFolder: MihonAutoImporter,
    val mihonSource: SafMihonBackupSource,
    val refresher: LibraryRefresher,
    val signature: AppSignature,
    val updates: CompanionUpdateManager,
) {
    companion object {
        fun create(context: Context): CompanionRuntime {
            val dir = File(context.filesDir, "library")
            // A first sync uploads the whole library (several MB). OkHttp's default 10 s write
            // timeout cut such uploads off on slow links, so allow minutes per transfer.
            val http = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.MINUTES)
                .readTimeout(2, TimeUnit.MINUTES)
                .build()
            val library = LibraryStore(File(dir, "library.pb"), Dispatchers.IO)
            val authorizer = DriveAuthorizer(context.applicationContext)
            val tokens = DriveTokenSource(authorizer)
            val sync = CompanionSyncService(
                library = library,
                stateStore = FileSyncStateStore(File(dir, "sync-state.json")),
                tokens = tokens,
                transportFactory = {
                    val drive = DriveRestSnapshotStore(http, tokens::accessToken)
                    GoogleDriveTransport(AuthRetryingSnapshotStore(drive, tokens::invalidate))
                },
            )
            val mihonSource = SafMihonBackupSource(context.applicationContext)
            val mihonFolder = MihonAutoImporter(
                store = library,
                source = mihonSource,
                stateFile = File(dir, "mihon-folder.json"),
                deviceId = sync::deviceId,
                io = Dispatchers.IO,
            )
            val appContext = context.applicationContext
            val currentVersion = runCatching {
                appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
            }.getOrNull().orEmpty().ifBlank { "0.0.0" }
            val isDebugBuild = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val updateService = CompanionUpdateService(
                currentVersion = currentVersion,
                preferDebugAsset = isDebugBuild,
                httpClient = http,
            )
            val updates = CompanionUpdateManager(
                service = updateService,
                installer = ApkInstaller(appContext),
                cacheDirectory = File(appContext.cacheDir, "updates"),
                prefsFile = File(dir, "update-state.json"),
            )
            return CompanionRuntime(
                library = library,
                sync = sync,
                authorizer = authorizer,
                scheduler = SyncScheduler(appContext),
                mihonFolder = mihonFolder,
                mihonSource = mihonSource,
                refresher = LibraryRefresher(mihonFolder, sync),
                signature = AppSignature.of(context),
                updates = updates,
            )
        }
    }
}
