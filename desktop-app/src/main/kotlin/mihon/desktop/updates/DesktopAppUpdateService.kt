package mihon.desktop.updates

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mihon.desktop.platform.DistributionMode
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

@Serializable
data class AppReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long = 0,
    val contentType: String = "",
    /** Published digest from latest.json; empty when the release was read from the GitHub API. */
    val sha256: String = "",
    /** latest.json's runtime fingerprint for the portable app-layer asset; empty for every other asset. */
    val runtimeSha256: String = "",
)

@Serializable
data class AppReleaseInfo(
    val version: String,
    val tagName: String,
    val releaseNotes: String = "",
    val htmlUrl: String = "",
    val publishedAt: String = "",
    val assets: List<AppReleaseAsset> = emptyList(),
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(
        val release: AppReleaseInfo,
        val currentVersion: String,
        val matchedAsset: AppReleaseAsset?,
    ) : UpdateCheckResult

    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class CheckFailed(val message: String, val retryAfterSeconds: Long? = null) : UpdateCheckResult
}

/** GitHub refused the request because the anonymous API quota is exhausted. */
class UpdateRateLimitedException(val retryAfterSeconds: Long) :
    java.io.IOException("GitHub rate limit reached; retry after $retryAfterSeconds s")

class DesktopAppUpdateService(
    val currentVersion: String = CURRENT_VERSION,
    val distributionMode: DistributionMode = DistributionMode.Installed,
    val repository: String = DEFAULT_REPO,
    private val fetchText: suspend (String) -> String = ::defaultFetchText,
    private val downloadStream: suspend (String) -> InputStream = ::defaultDownloadStream,
    /** Reopens a download URL at a byte offset; null when the server does not honour the Range request. */
    private val resumeStream: suspend (String, Long) -> InputStream? = ::defaultResumeStream,
    /** Fingerprint of the local portable runtime/ (see [RuntimeFingerprint]); hashed only when a release needs it. */
    private val localRuntimeSha256: suspend () -> String? = { null },
) {
    suspend fun checkForUpdates(): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val release = LatestReleaseFeed.fetchLatest(repository, fetchText)
            if (isNewerVersion(release.version, currentVersion)) {
                val candidates = release.assets.filter {
                    it.name.startsWith("mihondesk-${release.version}.", ignoreCase = true) ||
                        it.name.startsWith("mihondesk-${release.version}-", ignoreCase = true) ||
                        it.name.startsWith("MihonW-${release.version}.") ||
                        it.name.startsWith("MihonW-${release.version}-")
                }
                val layered = distributionMode == DistributionMode.Portable && candidates.offersPortableAppLayer()
                val local = if (layered) runCatching { localRuntimeSha256() }.getOrNull() else null
                val matchedAsset =
                    if (layered) selectPortableAsset(candidates, local) else findBestAsset(candidates, distributionMode)
                UpdateCheckResult.UpdateAvailable(release, currentVersion, matchedAsset)
            } else {
                UpdateCheckResult.UpToDate(currentVersion)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UpdateRateLimitedException) {
            UpdateCheckResult.CheckFailed(e.message ?: "Rate limited", e.retryAfterSeconds)
        } catch (e: Exception) {
            UpdateCheckResult.CheckFailed(e.message ?: "Failed to check for updates")
        }
    }

    suspend fun downloadAsset(
        asset: AppReleaseAsset,
        destination: Path,
        expectedSha256: String? = null,
        onProgress: suspend (Long, Long) -> Unit = { _, _ -> },
        onPublishing: suspend () -> Unit = {},
    ): Boolean = withContext(Dispatchers.IO) {
        if (expectedSha256 == null || !SHA256.matches(expectedSha256)) return@withContext false
        // The partial file is keyed by the verified checksum, so bytes from another release never mix in.
        val tempFile: Path = partialFile(destination, expectedSha256)
        var keepPartial = false
        var streaming = false
        var received = 0L
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var reported = 0L
            val existing = if (Files.isRegularFile(tempFile)) Files.size(tempFile) else 0L
            val resumed = if (existing > 0 && asset.size > 0 && existing < asset.size) {
                resumeStream(asset.downloadUrl, existing)
            } else {
                null
            }
            val append = resumed != null
            if (append) {
                Files.newInputStream(tempFile).use { previous ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = previous.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                received = existing
            }
            streaming = true
            (resumed ?: downloadStream(asset.downloadUrl)).use { input ->
                val options = if (append) {
                    arrayOf(java.nio.file.StandardOpenOption.APPEND)
                } else {
                    arrayOf(
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                        java.nio.file.StandardOpenOption.WRITE,
                    )
                }
                Files.newOutputStream(tempFile, *options).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        require(asset.size <= 0 || received <= asset.size) { "Download size mismatch" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        val now = System.nanoTime()
                        if (now - reported >= 100_000_000) {
                            onProgress(received, asset.size)
                            reported = now
                        }
                    }
                }
            }
            streaming = false
            require(asset.size <= 0 || received == asset.size) { "Download size mismatch" }
            require(
                digest.digest().joinToString("") {
                    "%02x".format(it)
                }.equals(expectedSha256, true),
            ) { "Checksum mismatch" }
            onProgress(received, asset.size)
            currentCoroutineContext().ensureActive()
            onPublishing()
            currentCoroutineContext().ensureActive()
            // Windows can briefly deny replacement while another process inspects an EXE.
            // Keep the original intact; retries add at most one second of backoff.
            for (attempt in 0..4) {
                try {
                    Files.move(
                        tempFile,
                        destination,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                    break
                } catch (error: java.nio.file.FileSystemException) {
                    if (attempt == 4 || error is java.nio.file.AtomicMoveNotSupportedException ||
                        error is java.nio.file.NoSuchFileException
                    ) {
                        throw error
                    }
                    delay((attempt + 1) * 100L)
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.io.IOException) {
            // A dropped connection keeps the verified-so-far prefix so the next attempt can resume with Range.
            keepPartial = streaming && asset.size > 0 &&
                runCatching { Files.size(tempFile) in 1 until asset.size }.getOrDefault(false)
            false
        } catch (_: Exception) {
            false
        } finally {
            // Best-effort cleanup; a failure here is not actionable.
            if (!keepPartial) runCatching { Files.deleteIfExists(tempFile) }
        }
    }

    /** Require one unambiguous checksum belonging to the selected official release asset. */
    suspend fun releaseChecksum(release: AppReleaseInfo, asset: AppReleaseAsset): String = withContext(Dispatchers.IO) {
        require(asset in release.assets && trustedAsset(release, asset)) { "Unsupported release asset" }
        require(asset.size > 0) { "Release asset size is missing" }
        val manifest = release.assets.single { it.name == "SHA256SUMS.txt" }
        require(trustedAsset(release, manifest)) { "Unsupported checksum location" }
        val matches = fetchText(manifest.downloadUrl).lineSequence().mapNotNull { line ->
            val match = Regex("^([a-fA-F0-9]{64}) [ *](.+)$").matchEntire(line.trimEnd()) ?: return@mapNotNull null
            if (match.groupValues[2] == asset.name) match.groupValues[1] else null
        }.toList()
        require(matches.size == 1) { "Missing or ambiguous checksum" }
        require(asset.sha256.isEmpty() || asset.sha256.equals(matches.single(), true)) { "Checksum mismatch" }
        matches.single()
    }

    private fun trustedAsset(release: AppReleaseInfo, asset: AppReleaseAsset): Boolean {
        if (!Regex("[a-zA-Z0-9._-]+").matches(asset.name)) return false
        if (!Regex("v?[0-9]+\\.[0-9]+\\.[0-9]+").matches(release.tagName)) return false
        return asset.downloadUrl == "https://github.com/$repository/releases/download/${release.tagName}/${asset.name}"
    }

    companion object {
        val CURRENT_VERSION: String = requireNotNull(
            DesktopAppUpdateService::class.java.getResourceAsStream("/mihon-desktop-version.txt"),
        ) { "Desktop version resource is missing" }.bufferedReader().use { it.readText().trim() }
        const val DEFAULT_REPO = "1873412297-art/mihondesk"

        private val json = Json { ignoreUnknownKeys = true }
        private val SHA256 = Regex("[a-fA-F0-9]{64}")

        /** Stable sibling path used to resume an interrupted download of the same verified package. */
        fun partialFile(destination: Path, expectedSha256: String): Path {
            val absolute = destination.toAbsolutePath()
            return absolute.resolveSibling(
                ".${absolute.fileName}.${expectedSha256.take(16).lowercase()}.partial",
            )
        }

        /**
         * Seconds to wait before GitHub accepts another request, or null when [status] is not a rate limit.
         * GitHub answers 403 or 429 and sends either `retry-after` or an exhausted quota with its reset epoch.
         */
        fun rateLimitRetryAfterSeconds(
            status: Int,
            header: (String) -> String?,
            nowEpochSeconds: Long = System.currentTimeMillis() / 1000,
        ): Long? {
            if (status != 403 && status != 429) return null
            header("retry-after")?.trim()?.toLongOrNull()?.let { return it.coerceAtLeast(1) }
            val remaining = header("x-ratelimit-remaining")?.trim()
            val reset = header("x-ratelimit-reset")?.trim()?.toLongOrNull()
            if (remaining == "0" && reset != null) return (reset - nowEpochSeconds).coerceAtLeast(1)
            if (remaining == "0" || status == 429) return 60
            return null
        }

        fun parseReleaseJson(jsonText: String): AppReleaseInfo {
            val element = json.parseToJsonElement(jsonText).jsonObject
            require(
                element["draft"]?.jsonPrimitive?.content != "true" &&
                    element["prerelease"]?.jsonPrimitive?.content != "true",
            )
            val tagName = element["tag_name"]?.jsonPrimitive?.content ?: ""
            val version = tagName.removePrefix("v").trim()
            parseVersionParts(tagName)
            val releaseNotes = element["body"]?.jsonPrimitive?.content ?: ""
            val htmlUrl = element["html_url"]?.jsonPrimitive?.content ?: ""
            val publishedAt = element["published_at"]?.jsonPrimitive?.content ?: ""

            val assets = element["assets"]?.jsonArray?.map { item ->
                val obj = item.jsonObject
                AppReleaseAsset(
                    name = obj["name"]?.jsonPrimitive?.content ?: "",
                    downloadUrl = obj["browser_download_url"]?.jsonPrimitive?.content ?: "",
                    size = obj["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
                    contentType = obj["content_type"]?.jsonPrimitive?.content ?: "",
                )
            } ?: emptyList()

            return AppReleaseInfo(
                version = version,
                tagName = tagName,
                releaseNotes = releaseNotes,
                htmlUrl = htmlUrl,
                publishedAt = publishedAt,
                assets = assets,
            )
        }

        fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
            val remoteParts = parseVersionParts(remoteVersion)
            val currentParts = parseVersionParts(currentVersion)
            val maxLength = maxOf(remoteParts.size, currentParts.size)

            for (i in 0 until maxLength) {
                val remote = remoteParts.getOrElse(i) { 0 }
                val current = currentParts.getOrElse(i) { 0 }
                if (remote > current) return true
                if (remote < current) return false
            }
            return false
        }

        private fun parseVersionParts(v: String): List<Int> {
            require(Regex("v?[0-9]+\\.[0-9]+\\.[0-9]+").matches(v)) { "Unsupported release version" }
            return v.removePrefix("v").split('.').map { it.toInt() }
        }

        fun findBestAsset(assets: List<AppReleaseAsset>, mode: DistributionMode): AppReleaseAsset? = when (mode) {
            DistributionMode.Portable -> selectPortableAsset(assets, localRuntimeSha256 = null)
            DistributionMode.Installed -> selectInstalledAsset(assets)
        }

        fun verifySha256(file: Path, expectedHash: String): Boolean {
            if (!Files.exists(file)) return false
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(file).use { input ->
                val buffer = ByteArray(8192)
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    digest.update(buffer, 0, bytesRead)
                }
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            return actualHash.equals(expectedHash.trim(), ignoreCase = true)
        }

        private fun defaultFetchText(url: String): String {
            val connection = java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection
            connection.setRequestProperty("User-Agent", "Mihondesk/$CURRENT_VERSION")
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            try {
                rateLimitRetryAfterSeconds(connection.responseCode, connection::getHeaderField)?.let {
                    throw UpdateRateLimitedException(it)
                }
                return connection.inputStream.use { input ->
                    val bytes = input.readNBytes(2 * 1024 * 1024 + 1)
                    require(bytes.size <= 2 * 1024 * 1024) { "Release metadata too large" }
                    bytes.toString(Charsets.UTF_8)
                }
            } finally {
                connection.disconnect()
            }
        }

        private fun defaultDownloadStream(url: String): InputStream {
            val connection = java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection
            connection.setRequestProperty("User-Agent", "Mihondesk/$CURRENT_VERSION")
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            return try {
                closingStream(connection)
            } catch (error: Exception) {
                connection.disconnect()
                throw error
            }
        }

        private fun defaultResumeStream(url: String, offset: Long): InputStream? {
            val connection = java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection
            connection.setRequestProperty("User-Agent", "Mihondesk/$CURRENT_VERSION")
            connection.setRequestProperty("Range", "bytes=$offset-")
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            return try {
                val range = connection.getHeaderField("Content-Range").orEmpty()
                if (connection.responseCode != 206 || !range.startsWith("bytes $offset-")) {
                    connection.disconnect()
                    return null
                }
                closingStream(connection)
            } catch (error: Exception) {
                connection.disconnect()
                null
            }
        }

        private fun closingStream(connection: java.net.HttpURLConnection): InputStream =
            object : java.io.FilterInputStream(connection.inputStream) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        connection.disconnect()
                    }
                }
            }
    }
}
