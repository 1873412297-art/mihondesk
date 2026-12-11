package mihon.desktop.webview.cdp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import mihon.extension.network.withTlsFallback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal class CdpException(message: String) : IllegalStateException(message)

internal data class CdpEvent(val method: String, val params: JsonObject, val sessionId: String?)

/** JSON-RPC over the browser's DevTools WebSocket, with flattened target sessions. */
internal class CdpConnection(private val transport: (String) -> Boolean) : AutoCloseable {
    private val nextId = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JsonObject>>()
    private val listeners = CopyOnWriteArrayList<(CdpEvent) -> Unit>()
    private val closeListeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile var isClosed = false
        private set
    internal var onCloseRequested: () -> Unit = {}

    suspend fun call(
        method: String,
        params: JsonObject = JsonObject(emptyMap()),
        sessionId: String? = null,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ): JsonObject {
        check(!isClosed) { "Browser connection is closed" }
        val id = nextId.getAndIncrement()
        val result = CompletableDeferred<JsonObject>()
        pending[id] = result
        try {
            val message = buildJsonObject {
                put("id", id)
                put("method", method)
                put("params", params)
                sessionId?.let { put("sessionId", it) }
            }
            check(transport(message.toString())) { "Browser connection rejected $method" }
            return withTimeoutOrNull(timeoutMillis) { result.await() }
                ?: throw IllegalStateException("Browser call $method timed out after $timeoutMillis ms")
        } finally {
            pending.remove(id)
        }
    }

    fun addListener(listener: (CdpEvent) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    fun onClose(listener: () -> Unit) {
        closeListeners += listener
        if (isClosed) listener()
    }

    fun onMessage(text: String) {
        val message = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val id = message["id"]?.jsonPrimitive?.longOrNull
        if (id != null) {
            val waiter = pending.remove(id) ?: return
            val error = message["error"] as? JsonObject
            if (error != null) {
                val detail = error["message"]?.jsonPrimitive?.contentOrNull ?: error.toString()
                waiter.completeExceptionally(CdpException("DevTools error: $detail"))
            } else {
                waiter.complete(message["result"] as? JsonObject ?: JsonObject(emptyMap()))
            }
            return
        }
        val method = message["method"]?.jsonPrimitive?.contentOrNull ?: return
        val event = CdpEvent(
            method,
            message["params"] as? JsonObject ?: JsonObject(emptyMap()),
            message["sessionId"]?.jsonPrimitive?.contentOrNull,
        )
        listeners.forEach { runCatching { it(event) } }
    }

    fun onClosed(reason: String) {
        if (isClosed) return
        isClosed = true
        val failure = IllegalStateException("Browser connection closed: $reason")
        pending.values.forEach { it.completeExceptionally(failure) }
        pending.clear()
        closeListeners.forEach { runCatching { it() } }
    }

    override fun close() {
        runCatching { onCloseRequested() }
        onClosed("closed by app")
    }

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 15_000L

        /** Loopback only, and never through the app's or the system's proxy. */
        private val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .proxy(Proxy.NO_PROXY)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(PING_SECONDS, TimeUnit.SECONDS)
                .withTlsFallback()
        }

        fun open(endpoint: DevToolsEndpoint): CdpConnection {
            lateinit var socket: WebSocket
            val connection = CdpConnection { socket.send(it) }
            socket = client.newWebSocket(
                Request.Builder().url(endpoint.webSocketUrl).build(),
                object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) = connection.onMessage(text)
                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) =
                        connection.onClosed("socket closed ($code)")
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(NORMAL_CLOSE, null)
                    }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                        connection.onClosed(t.message ?: "socket failure")
                },
            )
            connection.onCloseRequested = { socket.close(NORMAL_CLOSE, null) }
            return connection
        }

        private const val NORMAL_CLOSE = 1000
        private const val PING_SECONDS = 20L
    }
}
