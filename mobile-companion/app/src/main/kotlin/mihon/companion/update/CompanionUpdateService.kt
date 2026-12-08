package mihon.companion.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

data class CompanionApkAsset(
    val name: String,
    val version: String,
    val downloadUrl: String,
    val size: Long = 0L,
    val sha256: String? = null,
    val isDebug: Boolean = false,
)

data class CompanionRelease(
    val version: String,
    val tagName: String,
    val htmlUrl: String,
    val releaseNotes: String,
    val publishedAt: String,
    val asset: CompanionApkAsset,
)

sealed interface CompanionUpdateCheckResult {
    data class UpdateAvailable(val release: CompanionRelease, val currentVersion: String) : CompanionUpdateCheckResult
    data class UpToDate(val currentVersion: String) : CompanionUpdateCheckResult
    data class CheckFailed(val message: String, val retryAfterSeconds: Long? = null) : CompanionUpdateCheckResult
}

class UpdateRateLimitedException(val retryAfterSeconds: Long) :
    IOException("GitHub rate limit reached; retry after $retryAfterSeconds s")

/**
 * Checks GitHub Releases for newer Mihondesk Companion APKs and downloads them with SHA-256
 * verification and ZIP/APK integrity checks.
 */
class CompanionUpdateService(
    val currentVersion: String,
    val preferDebugAsset: Boolean = false,
    val repository: String = DEFAULT_REPOSITORY,
    private val fetchText: suspend (String) -> String,
    private val openStream: suspend (String) -> InputStream,
) {
    constructor(
        currentVersion: String,
        preferDebugAsset: Boolean,
        httpClient: OkHttpClient,
        repository: String = DEFAULT_REPOSITORY,
    ) : this(
        currentVersion = currentVersion,
        preferDebugAsset = preferDebugAsset,
        repository = repository,
        fetchText = { url -> httpGetText(httpClient, url, currentVersion) },
        openStream = { url -> httpOpenStream(httpClient, url, currentVersion) },
    )

    suspend fun checkForUpdates(): CompanionUpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val url = "https://api.github.com/repos/$repository/releases?per_page=10"
            val releasesJson = fetchText(url)
            val best = findLatestCompanionRelease(releasesJson, preferDebugAsset, repository)
            if (best != null && compareVersions(best.version, currentVersion) > 0) {
                CompanionUpdateCheckResult.UpdateAvailable(best, currentVersion)
            } else {
                CompanionUpdateCheckResult.UpToDate(currentVersion)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (limited: UpdateRateLimitedException) {
            CompanionUpdateCheckResult.CheckFailed(limited.message ?: "Rate limited", limited.retryAfterSeconds)
        } catch (error: Exception) {
            CompanionUpdateCheckResult.CheckFailed(error.message ?: "Failed to check for updates")
        }
    }

    suspend fun downloadApk(
        asset: CompanionApkAsset,
        destination: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        require(isTrustedDownloadUrl(asset.downloadUrl, repository)) {
            "Untrusted APK download URL: ${asset.downloadUrl}"
        }
        destination.parentFile?.mkdirs()
        if (isVerifiedCachedApk(destination, asset)) {
            onProgress(destination.length(), destination.length())
            return@withContext destination
        }

        val partial = File(destination.parentFile, "${destination.name}.part")
        try {
            streamToPartial(asset, partial, onProgress)
            require(hasZipMagic(partial)) { "Downloaded file is not a valid APK archive" }
            replaceFile(partial, destination)
            pruneOldDownloads(destination)
            destination
        } catch (error: Throwable) {
            partial.delete()
            throw error
        }
    }

    private suspend fun streamToPartial(
        asset: CompanionApkAsset,
        partial: File,
        onProgress: (Long, Long) -> Unit,
    ) {
        val digest = MessageDigest.getInstance("SHA-256")
        var downloaded = 0L
        var lastReportNs = 0L
        openStream(asset.downloadUrl).use { input ->
            partial.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    downloaded += count
                    require(asset.size <= 0L || downloaded <= asset.size) { "Downloaded APK exceeded expected size" }
                    val now = System.nanoTime()
                    if (now - lastReportNs >= PROGRESS_INTERVAL_NS) {
                        onProgress(downloaded, asset.size)
                        lastReportNs = now
                    }
                }
            }
        }
        require(downloaded > 0L) { "Downloaded APK is empty" }
        require(asset.size <= 0L || downloaded == asset.size) {
            "Downloaded APK size mismatch ($downloaded != ${asset.size})"
        }
        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
        val expectedSha = asset.sha256
        if (expectedSha != null) {
            require(actualSha.equals(expectedSha, ignoreCase = true)) {
                "APK SHA-256 verification failed"
            }
        }
        onProgress(downloaded, if (asset.size > 0L) asset.size else downloaded)
    }

    private fun isVerifiedCachedApk(file: File, asset: CompanionApkAsset): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        if (asset.size > 0L && file.length() != asset.size) return false
        if (!hasZipMagic(file)) return false
        val expected = asset.sha256 ?: return false
        return sha256OfFile(file).equals(expected, ignoreCase = true)
    }

    private fun replaceFile(source: File, destination: File) {
        if (destination.exists() && !destination.delete()) {
            throw IOException("Could not replace previous APK at ${destination.name}")
        }
        if (!source.renameTo(destination)) {
            source.copyTo(destination, overwrite = true)
            source.delete()
        }
    }

    private fun pruneOldDownloads(keep: File) {
        val dir = keep.parentFile ?: return
        dir.listFiles().orEmpty().forEach { candidate ->
            if (candidate.isFile && candidate.name != keep.name &&
                (candidate.name.endsWith(".apk") || candidate.name.endsWith(".part"))
            ) {
                candidate.delete()
            }
        }
    }

    companion object {
        const val DEFAULT_REPOSITORY = "1873412297-art/mihondesk"
        private const val PROGRESS_INTERVAL_NS = 100_000_000L
        private const val NOTES_BEGIN = "<!-- companion-notes:begin -->"
        private const val NOTES_END = "<!-- companion-notes:end -->"
        private val APK_NAME_REGEX = Regex(
            "^mihondesk-companion-(\\d+\\.\\d+\\.\\d+)(?:-(debug))?\\.apk$",
            RegexOption.IGNORE_CASE,
        )
        private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")
        private val json = Json { ignoreUnknownKeys = true }

        fun findLatestCompanionRelease(
            releasesJson: String,
            preferDebugAsset: Boolean,
            repository: String = DEFAULT_REPOSITORY,
        ): CompanionRelease? {
            val array = json.parseToJsonElement(releasesJson) as? JsonArray ?: return null
            var best: CompanionRelease? = null
            for (element in array) {
                val obj = element.jsonObject
                if (obj["draft"]?.jsonPrimitive?.booleanOrNull == true) continue
                if (obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true) continue
                val candidate = parseReleaseCandidate(obj, preferDebugAsset, repository) ?: continue
                if (best == null || compareVersions(candidate.version, best.version) > 0) {
                    best = candidate
                }
            }
            return best
        }

        private fun parseReleaseCandidate(
            releaseObj: JsonObject,
            preferDebugAsset: Boolean,
            repository: String,
        ): CompanionRelease? {
            val body = releaseObj["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val assets = releaseObj["assets"]?.jsonArray.orEmpty().mapNotNull { item ->
                parseApkAsset(item.jsonObject, body, repository)
            }
            if (assets.isEmpty()) return null
            val highestVersion = assets.map { it.version }.reduce { acc, v ->
                if (compareVersions(v, acc) > 0) v else acc
            }
            val matching = assets.filter { compareVersions(it.version, highestVersion) == 0 }
            val chosen = matching.firstOrNull { it.isDebug == preferDebugAsset } ?: matching.first()
            return CompanionRelease(
                version = chosen.version,
                tagName = releaseObj["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                htmlUrl = releaseObj["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                releaseNotes = extractCompanionNotes(body),
                publishedAt = releaseObj["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                asset = chosen,
            )
        }

        private fun parseApkAsset(
            assetObj: JsonObject,
            releaseBody: String,
            repository: String,
        ): CompanionApkAsset? {
            val name = assetObj["name"]?.jsonPrimitive?.contentOrNull ?: return null
            val match = APK_NAME_REGEX.matchEntire(name) ?: return null
            val downloadUrl = assetObj["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return null
            if (!isTrustedDownloadUrl(downloadUrl, repository)) return null
            val version = match.groupValues[1]
            val isDebug = match.groupValues[2].equals("debug", ignoreCase = true)
            val size = assetObj["size"]?.jsonPrimitive?.longOrNull ?: 0L
            val digestField = assetObj["digest"]?.jsonPrimitive?.contentOrNull
                ?.removePrefix("sha256:")
                ?.takeIf { SHA256_REGEX.matches(it) }
                ?.lowercase()
            val sha256 = digestField ?: extractSha256FromBody(releaseBody, name)
            return CompanionApkAsset(name, version, downloadUrl, size, sha256, isDebug)
        }

        fun compareVersions(a: String, b: String): Int {
            val left = parseVersionParts(a)
            val right = parseVersionParts(b)
            val count = maxOf(left.size, right.size)
            for (i in 0 until count) {
                val cmp = left.getOrElse(i) { 0 }.compareTo(right.getOrElse(i) { 0 })
                if (cmp != 0) return cmp
            }
            return 0
        }

        private fun parseVersionParts(version: String): List<Int> =
            version.trim().removePrefix("v").removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
                .split('.')
                .map { it.toIntOrNull() ?: 0 }

        fun isTrustedDownloadUrl(url: String, repository: String = DEFAULT_REPOSITORY): Boolean =
            url.startsWith("https://github.com/$repository/releases/download/")

        fun extractSha256FromBody(body: String, assetName: String): String? {
            val regex = Regex("(?m)^([a-fA-F0-9]{64})\\s+\\*?${Regex.escape(assetName)}\\s*$")
            return regex.find(body)?.groupValues?.get(1)?.lowercase()
        }

        fun extractCompanionNotes(body: String): String {
            val section = if (NOTES_BEGIN in body && NOTES_END in body) {
                body.substringAfter(NOTES_BEGIN).substringBefore(NOTES_END)
            } else {
                body
            }
            return section
                .substringBefore("**SHA-256**")
                .trim()
        }

        fun sha256OfFile(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun hasZipMagic(file: File): Boolean {
            if (!file.isFile || file.length() < 4L) return false
            val header = ByteArray(4)
            file.inputStream().use { if (it.read(header) < 4) return false }
            return header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
        }

        private fun httpGetText(client: OkHttpClient, url: String, currentVersion: String): String {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Mihondesk-Companion/$currentVersion")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code == 403 || response.code == 429) {
                    val retryAfter = parseRetryAfterSeconds(
                        response.header("Retry-After"),
                        response.header("X-RateLimit-Reset"),
                    )
                    if (retryAfter != null) throw UpdateRateLimitedException(retryAfter)
                }
                if (!response.isSuccessful) {
                    throw IOException("GitHub API returned HTTP ${response.code}")
                }
                return response.body?.string() ?: throw IOException("Empty response from GitHub API")
            }
        }

        private fun httpOpenStream(client: OkHttpClient, url: String, currentVersion: String): InputStream {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mihondesk-Companion/$currentVersion")
                .build()
            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                throw IOException("APK download failed with HTTP $code")
            }
            return response.body?.byteStream() ?: run {
                response.close()
                throw IOException("Empty APK response body")
            }
        }

        private fun parseRetryAfterSeconds(retryHeader: String?, resetHeader: String?): Long? {
            retryHeader?.trim()?.toLongOrNull()?.let { return it.coerceAtLeast(1L) }
            val resetEpochSeconds = resetHeader?.trim()?.toLongOrNull() ?: return null
            val nowSeconds = System.currentTimeMillis() / 1000L
            return (resetEpochSeconds - nowSeconds).coerceAtLeast(1L)
        }
    }
}
