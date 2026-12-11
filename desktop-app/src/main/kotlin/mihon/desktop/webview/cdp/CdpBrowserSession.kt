package mihon.desktop.webview.cdp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Cookie
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One system Edge/Chrome process driven over DevTools: one page target, flattened session.
 * [closed] turns true when the user closes the browser, the process dies, or the app closes it.
 */
internal class CdpBrowserSession internal constructor(
    private val connection: CdpConnection,
    private val pageSessionId: String,
    val headless: Boolean,
    private val process: AutoCloseable?,
) : AutoCloseable {
    private val closing = AtomicBoolean(false)
    private val closedState = MutableStateFlow(false)
    val closed: StateFlow<Boolean> = closedState

    init {
        connection.onClose { close() }
    }

    suspend fun page(
        method: String,
        params: JsonObject = JsonObject(emptyMap()),
        timeout: Long = DEFAULT_TIMEOUT,
    ): JsonObject = connection.call(method, params, pageSessionId, timeout)

    /** Starts loading [url] without waiting: a visible page may sit on a human check for minutes. */
    suspend fun startNavigation(url: String) {
        page("Page.navigate", buildJsonObject { put("url", url) })
    }

    /** The UA the page really sends; HeadlessChrome is renamed because sites block it. */
    suspend fun userAgent(): String =
        browserUserAgent(connection.call("Browser.getVersion")["userAgent"]?.jsonPrimitive?.contentOrNull.orEmpty())

    suspend fun overrideUserAgent(userAgent: String) {
        page("Network.setUserAgentOverride", buildJsonObject { put("userAgent", userAgent) })
    }

    suspend fun setExtraHeaders(headers: Map<String, String>) {
        page(
            "Network.setExtraHTTPHeaders",
            buildJsonObject { put("headers", buildJsonObject { headers.forEach { (k, v) -> put(k, v) } }) },
        )
    }

    suspend fun setCookies(cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val params = buildJsonArray { cookies.forEach { add(CdpCookies.toParam(it)) } }
        page("Network.setCookies", buildJsonObject { put("cookies", params) })
    }

    /** Every cookie in this browser's private profile, including httpOnly ones. */
    suspend fun cookies(): List<JsonObject> =
        (connection.call("Storage.getCookies")["cookies"] as? JsonArray).orEmpty().map { it.jsonObject }

    suspend fun navigate(url: String, timeoutMillis: Long) {
        val loaded = CompletableDeferred<Unit>()
        val remove = connection.addListener { event ->
            if (event.sessionId == pageSessionId && event.method == "Page.loadEventFired") loaded.complete(Unit)
        }
        try {
            val result = page("Page.navigate", buildJsonObject { put("url", url) })
            result["errorText"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)?.let {
                error("Browser could not open $url: $it")
            }
            withTimeoutOrNull(timeoutMillis) { loaded.await() }
                ?: error("Browser page did not load within $timeoutMillis ms")
        } finally {
            remove()
        }
    }

    /** Returns the value JSON-encoded, like Android's evaluateJavascript callback. */
    suspend fun evaluate(script: String, timeoutMillis: Long): String {
        val result = page(
            "Runtime.evaluate",
            buildJsonObject {
                put("expression", script)
                put("awaitPromise", true)
                put("returnByValue", true)
                put("userGesture", true)
            },
            timeoutMillis,
        )
        (result["exceptionDetails"] as? JsonObject)?.let { details ->
            val description = (details["exception"] as? JsonObject)?.get("description")?.jsonPrimitive?.contentOrNull
            error("JavaScript failed: ${description ?: details["text"]?.jsonPrimitive?.contentOrNull ?: "error"}")
        }
        return (result["result"] as? JsonObject)?.get("value")?.toString() ?: "null"
    }

    override fun close() {
        if (!closing.compareAndSet(false, true)) return
        runCatching { connection.close() }
        runCatching { process?.close() }
        closedState.value = true
    }

    companion object {
        const val DEFAULT_TIMEOUT = CdpConnection.DEFAULT_TIMEOUT_MILLIS

        /** Launches the browser, connects, and attaches to its first page. Cleans up on any failure. */
        suspend fun start(command: List<String>, profile: Path, headless: Boolean): CdpBrowserSession {
            val process = withContext(Dispatchers.IO) { CdpBrowserProcess.launch(command, profile) }
            var connection: CdpConnection? = null
            try {
                connection = CdpConnection.open(process.endpoint)
                val session = attach(connection, headless, process)
                process.onExit { session.close() }
                return session
            } catch (failure: Throwable) {
                runCatching { connection?.close() }
                withContext(Dispatchers.IO) { process.close() }
                throw failure
            }
        }

        internal suspend fun attach(
            connection: CdpConnection,
            headless: Boolean,
            process: AutoCloseable?,
        ): CdpBrowserSession {
            val targets = (connection.call("Target.getTargets")["targetInfos"] as? JsonArray).orEmpty()
                .map { it.jsonObject }
            val targetId = targets.firstOrNull { it["type"]?.jsonPrimitive?.contentOrNull == "page" }
                ?.get("targetId")?.jsonPrimitive?.contentOrNull
                ?: connection.call("Target.createTarget", buildJsonObject { put("url", "about:blank") })["targetId"]
                    ?.jsonPrimitive?.contentOrNull
                ?: error("Browser did not create a page")
            val sessionId = connection.call(
                "Target.attachToTarget",
                buildJsonObject {
                    put("targetId", targetId)
                    put("flatten", true)
                },
            )["sessionId"]?.jsonPrimitive?.contentOrNull ?: error("Browser did not attach to its page")
            val session = CdpBrowserSession(connection, sessionId, headless, process)
            session.page("Page.enable")
            session.page("Network.enable")
            return session
        }
    }
}
