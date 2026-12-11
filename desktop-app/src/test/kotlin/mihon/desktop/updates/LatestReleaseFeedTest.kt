package mihon.desktop.updates

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class LatestReleaseFeedTest {
    private val repo = "1873412297-art/mihondesk"
    private val feedUrl = "https://github.com/$repo/releases/latest/download/latest.json"
    private val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
    private val hash = "a".repeat(64)

    private fun feed(
        version: String = "9.9.0",
        tag: String = "v$version",
        schema: Int = 1,
        name: String = "mihondesk-$version.msi",
    ) = """
        {"schemaVersion":$schema,"version":"$version","tag":"$tag","notes":"Notes $version",
         "assets":[{"name":"$name","size":1234,"sha256":"$hash"},
          {"name":"mihondesk-$version-windows-x64-portable.zip","size":99,"sha256":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"}]}
    """.trimIndent()

    private val apiJson = """
        {"tag_name":"v9.8.0","body":"api","assets":[
         {"name":"mihondesk-9.8.0.msi","browser_download_url":"https://github.com/$repo/releases/download/v9.8.0/mihondesk-9.8.0.msi","size":5},
         {"name":"SHA256SUMS.txt","browser_download_url":"https://github.com/$repo/releases/download/v9.8.0/SHA256SUMS.txt","size":1}]}
    """.trimIndent()

    @Test
    fun `the static latest json is used without touching the GitHub API`(): Unit = runBlocking {
        val requested = mutableListOf<String>()
        val service = DesktopAppUpdateService(
            currentVersion = "1.0.0",
            fetchText = {
                requested += it
                if (it == feedUrl) feed() else error("unexpected $it")
            },
        )
        val result = service.checkForUpdates()
        requested shouldBe listOf(feedUrl)
        result.shouldBeInstanceOf<UpdateCheckResult.UpdateAvailable>()
        result.release.tagName shouldBe "v9.9.0"
        result.release.releaseNotes shouldBe "Notes 9.9.0"
        result.release.htmlUrl shouldBe "https://github.com/$repo/releases/tag/v9.9.0"
        result.matchedAsset?.name shouldBe "mihondesk-9.9.0.msi"
        result.matchedAsset?.downloadUrl shouldBe
            "https://github.com/$repo/releases/download/v9.9.0/mihondesk-9.9.0.msi"
        result.matchedAsset?.size shouldBe 1234L
        result.release.assets.map { it.name } shouldContain "SHA256SUMS.txt"
    }

    @Test
    fun `an up to date latest json does not consult the API`(): Unit = runBlocking {
        val requested = mutableListOf<String>()
        val result = DesktopAppUpdateService(currentVersion = "9.9.0", fetchText = {
            requested += it
            feed()
        })
            .checkForUpdates()
        result shouldBe UpdateCheckResult.UpToDate("9.9.0")
        requested shouldBe listOf(feedUrl)
    }

    @Test
    fun `a release without latest json falls back to the GitHub API`(): Unit = runBlocking {
        val requested = mutableListOf<String>()
        val result = DesktopAppUpdateService(
            currentVersion = "1.0.0",
            fetchText = {
                requested += it
                if (it == feedUrl) throw java.io.FileNotFoundException(it) else apiJson
            },
        ).checkForUpdates()
        requested shouldBe listOf(feedUrl, apiUrl)
        result.shouldBeInstanceOf<UpdateCheckResult.UpdateAvailable>()
        result.release.tagName shouldBe "v9.8.0"
        result.matchedAsset?.name shouldBe "mihondesk-9.8.0.msi"
    }

    @Test
    fun `a rate limited API is never reached while latest json answers`(): Unit = runBlocking {
        val requested = mutableListOf<String>()
        val result = DesktopAppUpdateService(
            currentVersion = "1.0.0",
            fetchText = {
                requested += it
                if (it == apiUrl) throw UpdateRateLimitedException(120) else feed()
            },
        ).checkForUpdates()
        result.shouldBeInstanceOf<UpdateCheckResult.UpdateAvailable>()
        requested shouldNotContain apiUrl
    }

    @Test
    fun `when latest json and the API both fail the API rate limit is reported`(): Unit = runBlocking {
        val result = DesktopAppUpdateService(
            currentVersion = "1.0.0",
            fetchText = {
                if (it == feedUrl) throw java.io.IOException("connection reset")
                throw UpdateRateLimitedException(120)
            },
        ).checkForUpdates()
        result.shouldBeInstanceOf<UpdateCheckResult.CheckFailed>()
        result.retryAfterSeconds shouldBe 120L
    }

    @Test
    fun `an untrustworthy latest json is ignored in favour of the API`(): Unit = runBlocking {
        val bad = listOf(
            feed(schema = 2),
            feed(tag = "v9.9.1"),
            feed(name = "..%2Fevil.msi"),
            feed(name = "SHA256SUMS.txt"),
            feed(version = "9.9"),
            "{\"tag_name\":\"v9.9.0\"}",
            "not json",
        )
        for (text in bad) {
            val requested = mutableListOf<String>()
            val result = DesktopAppUpdateService(
                currentVersion = "1.0.0",
                fetchText = { url ->
                    requested += url
                    if (url == feedUrl) text else apiJson
                },
            ).checkForUpdates()
            requested shouldBe listOf(feedUrl, apiUrl)
            result.shouldBeInstanceOf<UpdateCheckResult.UpdateAvailable>()
            result.release.tagName shouldBe "v9.8.0"
        }
    }

    @Test
    fun `the checksum comes from SHA256SUMS and must agree with latest json`(): Unit = runBlocking {
        val sumsUrl = "https://github.com/$repo/releases/download/v9.9.0/SHA256SUMS.txt"
        var sums = "$hash  mihondesk-9.9.0.msi\r\n"
        val service = DesktopAppUpdateService(
            currentVersion = "1.0.0",
            fetchText = { if (it == sumsUrl) sums else feed() },
        )
        val update = service.checkForUpdates() as UpdateCheckResult.UpdateAvailable
        val asset = requireNotNull(update.matchedAsset)
        service.releaseChecksum(update.release, asset) shouldBe hash
        sums = "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc  mihondesk-9.9.0.msi\r\n"
        shouldThrow<IllegalArgumentException> { service.releaseChecksum(update.release, asset) }
    }

    @Test
    fun `the feed parser builds canonical download urls only`() {
        val release = LatestReleaseFeed.parse(feed(), repo)
        release.assets.map { it.downloadUrl }.forEach {
            it.startsWith("https://github.com/$repo/releases/download/v9.9.0/") shouldBe true
        }
        release.assets.single { it.name == "mihondesk-9.9.0.msi" }.sha256 shouldBe hash
        LatestReleaseFeed.url(repo) shouldBe feedUrl
    }
}
