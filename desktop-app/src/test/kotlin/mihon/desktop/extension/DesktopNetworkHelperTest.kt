package mihon.desktop.extension

import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import mihon.extension.ipc.BrokerHttpRequest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path

class DesktopNetworkHelperTest {

    private lateinit var server: HttpServer
    private lateinit var helper: DesktopNetworkHelper
    private var serverPort: Int = 0

    @BeforeEach
    fun setUp() {
        server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/test") { exchange ->
            val response = "Hello from mock server".toByteArray()
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        serverPort = server.address.port
        helper = DesktopNetworkHelper()
    }

    @AfterEach
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `spilled request bodies are read only from the configured broker temp area`(@TempDir tempDir: Path) {
        val brokerTemp = tempDir.resolve("broker-temp")
        Files.createDirectories(brokerTemp)
        val helper = DesktopNetworkHelper(brokerTempRoot = brokerTemp)

        val inside = Files.createTempFile(brokerTemp, "mihon-broker-", ".bin")
        Files.writeString(inside, "payload")
        helper.readSpilledBody(inside.toString()) shouldBe "payload".toByteArray()

        val wrongPrefix = Files.createTempFile(brokerTemp, "other-", ".bin")
        shouldThrow<IllegalArgumentException> { helper.readSpilledBody(wrongPrefix.toString()) }

        val outside = Files.createTempFile(tempDir, "mihon-broker-", ".bin")
        shouldThrow<IllegalArgumentException> { helper.readSpilledBody(outside.toString()) }
    }

    @Test
    fun `rejects request when domain is not in whitelist`() {
        runBlocking {
            val url = "http://127.0.0.1:" + serverPort + "/test"
            val req = BrokerHttpRequest(
                method = "GET",
                url = url,
            )

            val res = helper.executeBrokeredRequest(req)
            res.statusCode shouldBe 403
            res.error?.contains("Access denied") shouldBe true
        }
    }

    @Test
    fun `allows request when exact domain or wildcard is registered`() {
        runBlocking {
            helper.registerExtensionDomains("test.ext", listOf("127.0.0.1"))

            val url = "http://127.0.0.1:" + serverPort + "/test"
            val req = BrokerHttpRequest(
                method = "GET",
                url = url,
            )

            val res = helper.executeBrokeredRequest(req)
            res.statusCode shouldBe 200
            res.body shouldBe "Hello from mock server"

            // Unregister and ensure blocked
            helper.unregisterExtensionDomains("test.ext")
            val blockedRes = helper.executeBrokeredRequest(req)
            blockedRes.statusCode shouldBe 403
        }
    }

    @Test
    fun `wildcard domain matches subdomains`() {
        helper.registerExtensionDomains("test.wildcard", listOf("*.example.com"))
        helper.isDomainAllowed("example.com") shouldBe true
        helper.isDomainAllowed("api.example.com") shouldBe true
        helper.isDomainAllowed("v2.api.example.com") shouldBe true
        helper.isDomainAllowed("evil-example.com") shouldBe false
        helper.isDomainAllowed("notexample.com") shouldBe false
    }

    @Test
    fun `keeps manual session cookies off HTTP while applying custom user agent`() {
        var receivedCookie: String? = null
        var receivedUa: String? = null

        server.createContext("/header-check") { exchange ->
            receivedCookie = exchange.requestHeaders.getFirst("Cookie")
            receivedUa = exchange.requestHeaders.getFirst("User-Agent")
            val resp = "OK".toByteArray()
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }

        val tempCookieFile = java.nio.file.Files.createTempFile("cookies-test", ".json")
        try {
            val cookieStore = DesktopCookieStore(tempCookieFile)
            cookieStore.setCookies(
                domain = "127.0.0.1",
                cookies = mapOf("cf_clearance" to "cf123", "token" to "tok456"),
                customUserAgent = "MihonBypassUA/2.0",
            )

            val helperWithCookies = DesktopNetworkHelper(cookieStore = cookieStore)
            helperWithCookies.registerExtensionDomains("local", listOf("127.0.0.1"))

            runBlocking {
                val res = helperWithCookies.executeBrokeredRequest(
                    BrokerHttpRequest(
                        method = "GET",
                        url = "http://127.0.0.1:$serverPort/header-check",
                    ),
                )
                res.statusCode shouldBe 200
                receivedCookie shouldBe null
                receivedUa shouldBe "MihonBypassUA/2.0"
            }
        } finally {
            java.nio.file.Files.deleteIfExists(tempCookieFile)
        }
    }

    @Test
    fun `allows any domain when universal wildcard pattern is registered`() {
        helper.registerExtensionDomains("wildcard.ext", listOf("*"))
        helper.isDomainAllowed("img.everia.club") shouldBe true
        helper.isDomainAllowed("static.example.org") shouldBe true
        helper.isDomainAllowed("127.0.0.1") shouldBe true
    }

    @Test
    fun `addExtensionDomains merges domains without removing existing entries`() {
        helper.registerExtensionDomains("merge.ext", listOf("api.example.org"))
        helper.addExtensionDomains("merge.ext", listOf("cdn.example.net", "*.example.net"))

        helper.isDomainAllowed("api.example.org", "merge.ext") shouldBe true
        helper.isDomainAllowed("cdn.example.net", "merge.ext") shouldBe true
        helper.isDomainAllowed("img.example.net", "merge.ext") shouldBe true
    }

    @Test
    fun `source web view follows a login redirect the extension itself cannot call`() {
        val owner = "eu.kanade.tachiyomi.extension.zh.hipmh"
        val signin = "https://m.hipmh.com/api/auth/signin"
        val login = "https://oidc.idxbase.com/oauth2/auth"
        val requests = mutableListOf<okhttp3.Request>()
        DesktopNetworkHelper(
            policyProvider = { DesktopNetworkPolicy(domainPolicy = ExtensionDomainPolicy.STRICT) },
            client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                requests += request
                val redirect = if (request.url.toString() == signin) login else null
                okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(if (redirect == null) 200 else 302).message("fixture")
                    .apply { redirect?.let { header("Location", it) } }
                    .body("login form".toResponseBody()).build()
            }.build(),
        ).use { browsing ->
            browsing.registerExtensionDomains(owner, listOf("*.hipmh.com"))
            runBlocking {
                val page = browsing.executeBrokeredRequest(
                    BrokerHttpRequest("GET", signin, extensionId = owner),
                    browsing = true,
                )
                page.statusCode shouldBe 200
                page.finalUrl shouldBe login
                page.body shouldBe "login form"
                requests.map { it.url.toString() } shouldBe listOf(signin, login)
                browsing.executeBrokeredRequest(BrokerHttpRequest("GET", login, extensionId = owner))
                    .failureKind shouldBe mihon.extension.ipc.NetworkFailureKind.DOMAIN_DENIED
                browsing.isDomainAllowed("oidc.idxbase.com", owner) shouldBe false
            }
        }
    }

    @Test
    fun `replaces a bare Mozilla token and keeps a full browser user agent`() {
        val seen = mutableListOf<String?>()
        server.createContext("/ua") { exchange ->
            seen += exchange.requestHeaders.getFirst("User-Agent")
            val resp = "OK".toByteArray()
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        helper.registerExtensionDomains("ua.ext", listOf("127.0.0.1"))
        val url = "http://127.0.0.1:$serverPort/ua"
        val full = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/128.0.0.0"
        runBlocking {
            helper.executeBrokeredRequest(
                BrokerHttpRequest("GET", url, headers = mapOf("User-Agent" to "Mozilla/5.0"), extensionId = "ua.ext"),
            ).statusCode shouldBe 200
            helper.executeBrokeredRequest(
                BrokerHttpRequest("GET", url, headers = mapOf("User-Agent" to full), extensionId = "ua.ext"),
            ).statusCode shouldBe 200
        }
        seen shouldBe listOf(helper.userAgentFor(url), full)
    }

    @Test
    fun `smart mode allows undeclared public hosts while blocking private SSRF even with wildcard`(): Unit =
        runBlocking {
            val requests = mutableListOf<String>()
            DesktopNetworkHelper(
                policyProvider = { DesktopNetworkPolicy(domainPolicy = ExtensionDomainPolicy.SMART) },
                client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                    requests += chain.request().url.toString()
                    okhttp3.Response.Builder()
                        .request(chain.request())
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("public-ok".toResponseBody())
                        .build()
                }.build(),
            ).use { smart ->
                val ext = "smart.ext"
                smart.registerExtensionDomains(ext, listOf("*"))

                val pub = smart.executeBrokeredRequest(
                    BrokerHttpRequest("GET", "https://mirror.example.org/ch/1", extensionId = ext),
                )
                pub.statusCode shouldBe 200
                pub.body shouldBe "public-ok"
                smart.observedHosts(ext) shouldBe setOf("mirror.example.org")

                val ssrf = smart.executeBrokeredRequest(
                    BrokerHttpRequest("GET", "http://169.254.169.254/latest/meta-data/", extensionId = ext),
                )
                ssrf.statusCode shouldBe 403
                ssrf.failureKind shouldBe mihon.extension.ipc.NetworkFailureKind.DOMAIN_DENIED
                ssrf.error?.contains("private or local network") shouldBe true

                val loopback = smart.executeBrokeredRequest(
                    BrokerHttpRequest("GET", "http://127.0.0.1:$serverPort/test", extensionId = ext),
                )
                loopback.statusCode shouldBe 403
                loopback.failureKind shouldBe mihon.extension.ipc.NetworkFailureKind.DOMAIN_DENIED
                requests shouldBe listOf("https://mirror.example.org/ch/1")
            }
        }

    @Test
    fun `strict mode blocks undeclared public hosts and learns public redirect hosts`(): Unit = runBlocking {
        val ext = "strict.ext"
        val declaredUrl = "https://source.example.com/page"
        val redirectUrl = "https://cdn.example.net/img.jpg"
        DesktopNetworkHelper(
            policyProvider = { DesktopNetworkPolicy(domainPolicy = ExtensionDomainPolicy.STRICT) },
            client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                val reqUrl = chain.request().url.toString()
                val next = if (reqUrl == declaredUrl) redirectUrl else null
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(if (next != null) 302 else 200)
                    .message("OK")
                    .apply { next?.let { header("Location", it) } }
                    .body("cdn-ok".toResponseBody())
                    .build()
            }.build(),
        ).use { strict ->
            strict.registerExtensionDomains(ext, listOf("source.example.com"))

            val denied = strict.executeBrokeredRequest(BrokerHttpRequest("GET", redirectUrl, extensionId = ext))
            denied.statusCode shouldBe 403
            denied.failureKind shouldBe mihon.extension.ipc.NetworkFailureKind.DOMAIN_DENIED
            denied.error?.contains("STRICT policy") shouldBe true

            val followed = strict.executeBrokeredRequest(BrokerHttpRequest("GET", declaredUrl, extensionId = ext))
            followed.statusCode shouldBe 200
            followed.finalUrl shouldBe redirectUrl
            followed.body shouldBe "cdn-ok"

            val learned = strict.executeBrokeredRequest(BrokerHttpRequest("GET", redirectUrl, extensionId = ext))
            learned.statusCode shouldBe 200
        }
    }

    @Test
    fun `blocks redirect from public host to private network even in smart or browsing mode`(): Unit = runBlocking {
        val ext = "ssrf.redirect.ext"
        val publicUrl = "https://evil.example.com/redirect"
        val privateTarget = "http://127.0.0.1:$serverPort/test"
        DesktopNetworkHelper(
            policyProvider = { DesktopNetworkPolicy(domainPolicy = ExtensionDomainPolicy.SMART) },
            client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", privateTarget)
                    .body("".toResponseBody())
                    .build()
            }.build(),
        ).use { smart ->
            val res = smart.executeBrokeredRequest(BrokerHttpRequest("GET", publicUrl, extensionId = ext))
            res.statusCode shouldBe 403
            res.failureKind shouldBe mihon.extension.ipc.NetworkFailureKind.DOMAIN_DENIED

            val browsingRes = smart.executeBrokeredRequest(
                BrokerHttpRequest("GET", publicUrl, extensionId = ext),
                browsing = true,
            )
            browsingRes.statusCode shouldBe 403
            browsingRes.failureKind shouldBe mihon.extension.ipc.NetworkFailureKind.DOMAIN_DENIED
        }
    }

    @Test
    fun `persists ExtensionDomainPolicy in DesktopNetworkSettingsStore`(@TempDir tempDir: Path) {
        val prefs = mihon.desktop.preferences.DesktopPreferenceStore(tempDir.resolve("network.properties"))
        val store = DesktopNetworkSettingsStore(prefs)
        store.load().domainPolicy shouldBe ExtensionDomainPolicy.SMART

        store.save(DesktopNetworkPolicy(domainPolicy = ExtensionDomainPolicy.STRICT))
        store.load().domainPolicy shouldBe ExtensionDomainPolicy.STRICT
    }
}
