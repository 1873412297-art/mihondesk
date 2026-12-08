package mihon.companion.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import mihon.companion.CompanionLog
import java.io.File

enum class InstallLaunchResult {
    Launched,
    NeedsInstallPermission,
    Failed,
}

/** Launches Android's system package installer for a verified APK stored under `cache/updates/`. */
class ApkInstaller(private val context: Context) {
    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun install(apkFile: File): InstallLaunchResult {
        if (!apkFile.isFile) {
            CompanionLog.warn("Update", "Cannot install missing APK: ${apkFile.name}")
            return InstallLaunchResult.Failed
        }
        if (!canInstallPackages()) {
            openUnknownSourcesSettings()
            return InstallLaunchResult.NeedsInstallPermission
        }
        return try {
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            InstallLaunchResult.Launched
        } catch (error: Exception) {
            CompanionLog.warn("Update", "Failed to launch APK installer", error)
            InstallLaunchResult.Failed
        }
    }

    fun openUnknownSourcesSettings(): Boolean = try {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (error: Exception) {
        CompanionLog.warn("Update", "Failed to open install permission settings", error)
        false
    }

    fun openReleasePage(url: String): Boolean {
        if (!url.startsWith("https://github.com/")) return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (error: Exception) {
            CompanionLog.warn("Update", "Failed to open release page", error)
            false
        }
    }

    companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}
