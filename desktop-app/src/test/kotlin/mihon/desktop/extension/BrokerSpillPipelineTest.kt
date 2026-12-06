package mihon.desktop.extension

import com.sun.net.httpserver.HttpServer
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import mihon.extension.ipc.BrokerHttpRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Path

class BrokerSpillPipelineTest {

    private lateinit var server: HttpServer
    private var port: Int = 0
    private val largePayload = ByteArray(300 * 1024) { (it % 251).toByte() }
    private val smallBinaryPayload = ByteArray(1024) { (it % 127).toByte() }
    private val smallTextPayload = """{"ok":true}""".toByteArray()

    @BeforeEach
    fun setUp() {
        server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/large.png") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, largePayload.size.toLong())
            exchange.responseBody.use { it.write(largePayload) }
        }
        server.createContext("/small.webp") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/webp")
            exchange.sendResponseHeaders(200, smallBinaryPayload.size.toLong())
            exchange.responseBody.use { it.write(smallBinaryPayload) }
        }
        server.createContext("/meta.json") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, smallTextPayload.size.toLong())
            exchange.responseBody.use { it.write(smallTextPayload) }
        }
        server.start()
        port = server.address.port
    }

    @AfterEach
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `executeBrokeredRequestToSpill writes large responses directly without base64`(@TempDir tempDir: Path): Unit =
        runBlocking {
            val helper = DesktopNetworkHelper()
            helper.registerExtensionDomains("test.ext", listOf("127.0.0.1"))
            try {
                val spillDir = tempDir.resolve("broker-responses").toFile()
                val large = helper.executeBrokeredRequestToSpill(
                    BrokerHttpRequest("GET", "http://127.0.0.1:$port/large.png", extensionId = "test.ext"),
                    spillDir,
                )
                large.statusCode shouldBe 200
                large.body.shouldBeNull()
                large.bodyBase64.shouldBeNull()
                val fileName = large.bodyFileName.shouldNotBeNull()
                File(spillDir, fileName).readBytes() shouldBe largePayload

                val smallBin = helper.executeBrokeredRequestToSpill(
                    BrokerHttpRequest("GET", "http://127.0.0.1:$port/small.webp", extensionId = "test.ext"),
                    spillDir,
                )
                smallBin.statusCode shouldBe 200
                smallBin.body.shouldBeNull()
                smallBin.bodyFileName.shouldBeNull()
                smallBin.bodyBase64.shouldNotBeNull()

                val smallJson = helper.executeBrokeredRequestToSpill(
                    BrokerHttpRequest("GET", "http://127.0.0.1:$port/meta.json", extensionId = "test.ext"),
                    spillDir,
                )
                smallJson.statusCode shouldBe 200
                smallJson.body shouldBe """{"ok":true}"""
                smallJson.bodyFileName.shouldBeNull()
            } finally {
                helper.close()
            }
        }
}
