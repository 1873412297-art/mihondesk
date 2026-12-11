package mihon.desktop.updates

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import mihon.desktop.logging.DesktopLogger

/**
 * The static \`latest.json\` every release attaches (written by scripts/stage-release-upload.ps1, the DMG
 * entry merged by the macOS release job). It is read through github.com's
 * \`releases/latest/download/\` redirect, which is not metered like the anonymous REST API.
 *
 * Schema 1: {"schemaVersion":1,"version":"X.Y.Z","tag":"vX.Y.Z","notes":"…",
 * "assets":[{"name":"…","size":N,"sha256":"…"}]} where assets are exactly the SHA256SUMS.txt entries; the
 * portable app-layer asset adds "runtimeSha256" (see [RuntimeFingerprint]), an optional field older readers skip.
 * Download URLs are never read from the file: they are rebuilt in the canonical form the updater trusts.
 */
object LatestReleaseFeed {
    const val SCHEMA_VERSION = 1
    const val FILE_NAME = "latest.json"
    private const val CHECKSUMS = "SHA256SUMS.txt"
    private val json = Json { ignoreUnknownKeys = true }
    private val version = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")
    private val safeName = Regex("[a-zA-Z0-9._-]+")
    private val sha256 = Regex("[a-fA-F0-9]{64}")

    fun url(repository: String): String = "https://github.com/$repository/releases/latest/download/$FILE_NAME"

    /**
     * The static latest.json first (no API quota); the REST API only when it is missing (releases before
     * it existed answer 404), unreadable or untrustworthy. A rate-limited API then surfaces its retry delay.
     */
    suspend fun fetchLatest(repository: String, fetchText: suspend (String) -> String): AppReleaseInfo {
        val feed = try {
            parse(fetchText(url(repository)), repository)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DesktopLogger.debug("AppUpdate", "latest.json unavailable; falling back to the GitHub API", e)
            null
        }
        return feed ?: DesktopAppUpdateService.parseReleaseJson(
            fetchText("https://api.github.com/repos/$repository/releases/latest"),
        )
    }

    fun parse(text: String, repository: String): AppReleaseInfo {
        val root = json.parseToJsonElement(text).jsonObject
        require(root["schemaVersion"]?.jsonPrimitive?.intOrNull == SCHEMA_VERSION) { "Unsupported latest.json schema" }
        val releaseVersion = root.string("version")
        require(version.matches(releaseVersion)) { "Unsupported release version" }
        val tag = root.string("tag")
        require(tag == "v$releaseVersion") { "latest.json tag does not match its version" }
        val download = "https://github.com/$repository/releases/download/$tag/"
        val assets = requireNotNull(root["assets"]).jsonArray.map { item ->
            val asset = item.jsonObject
            val name = asset.string("name")
            require(safeName.matches(name) && name != CHECKSUMS && name != FILE_NAME) { "Unsupported asset name" }
            val size = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L
            require(size > 0) { "Asset size is missing" }
            val digest = asset.string("sha256")
            require(sha256.matches(digest)) { "Asset checksum is missing" }
            // Additive, optional: only the portable app-layer asset carries it; older readers ignore it.
            val runtime = asset["runtimeSha256"]?.jsonPrimitive?.contentOrNull?.lowercase()?.takeIf(sha256::matches)
            AppReleaseAsset(
                name = name,
                downloadUrl = download + name,
                size = size,
                sha256 = digest.lowercase(),
                runtimeSha256 = runtime.orEmpty(),
            )
        }
        require(assets.isNotEmpty() && assets.distinctBy { it.name }.size == assets.size) { "Bad asset list" }
        return AppReleaseInfo(
            version = releaseVersion,
            tagName = tag,
            releaseNotes = root["notes"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            htmlUrl = "https://github.com/$repository/releases/tag/$tag",
            // SHA256SUMS.txt stays the single checksum source; latest.json only has to agree with it.
            assets = assets + AppReleaseAsset(name = CHECKSUMS, downloadUrl = download + CHECKSUMS),
        )
    }

    private fun JsonObject.string(key: String): String =
        requireNotNull(this[key]?.jsonPrimitive?.contentOrNull) { "latest.json is missing $key" }
}
