package mihon.desktop.webview.cdp

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList

class CdpConnectionTest {
    @Test
    fun `calls carry ids and session ids and resolve with their own result`() = runBlocking {
        val sent = CopyOnWriteArrayList<String>()
        lateinit var connection: CdpConnection
        connection = CdpConnection { text ->
            sent += text
            val message = Json.parseToJsonElement(text).jsonObject
            val id = message["id"]!!.jsonPrimitive.long
            val method = message["method"]!!.jsonPrimitive.content
            connection.onMessage("""{"id":$id,"result":{"echo":"$method"}}""")
            true
        }
        val result = connection.call("Page.enable", sessionId = "S1")
        assertEquals("Page.enable", result["echo"]!!.jsonPrimitive.content)
        val first = Json.parseToJsonElement(sent.single()).jsonObject
        assertEquals("S1", first["sessionId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `protocol errors timeouts and socket close fail the call clearly`() = runBlocking {
        lateinit var connection: CdpConnection
        connection = CdpConnection { text ->
            val id = Json.parseToJsonElement(text).jsonObject["id"]!!.jsonPrimitive.long
            if (text.contains("Bad.method")) {
                connection.onMessage("""{"id":$id,"error":{"code":-32601,"message":"not found"}}""")
            }
            true
        }
        val error = runCatching { connection.call("Bad.method") }.exceptionOrNull()
        assertTrue(error is CdpException && error.message!!.contains("not found"), "got $error")
        val timeout = runCatching { connection.call("Slow.method", timeoutMillis = 50) }.exceptionOrNull()
        assertTrue(timeout is IllegalStateException && timeout.message!!.contains("timed out"), "got $timeout")
        connection.onClosed("gone")
        val closed = runCatching { connection.call("Any.method") }.exceptionOrNull()
        assertTrue(closed is IllegalStateException, "got $closed")
        assertTrue(connection.isClosed)
    }

    @Test
    fun `events reach listeners with their session id`() {
        val connection = CdpConnection { true }
        val seen = CopyOnWriteArrayList<CdpEvent>()
        val remove = connection.addListener { seen += it }
        connection.onMessage(
            buildJsonObject {
                put("method", "Page.loadEventFired")
                put("sessionId", "S9")
                put("params", buildJsonObject { put("timestamp", 1.0) })
            }.toString(),
        )
        remove()
        connection.onMessage("""{"method":"Page.loadEventFired","params":{}}""")
        assertEquals(1, seen.size)
        assertEquals("S9", seen.single().sessionId)
    }
}
