package mihon.desktop.image

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

class ImageLoadCoalescerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val coalescer = ImageLoadCoalescer<String, String?>(scope)

    @AfterEach
    fun tearDown() {
        scope.cancel()
    }

    private suspend fun awaitWaiters(key: String, count: Int) = withTimeout(5_000) {
        while (coalescer.waiterCount(key) < count) delay(2)
    }

    @Test
    fun `concurrent loads of one key share a single execution`() = runBlocking {
        val calls = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val block: suspend () -> String? = {
            calls.incrementAndGet()
            gate.await()
            "bitmap"
        }
        val a = async(Dispatchers.Default) { coalescer.load("k", block) }
        val b = async(Dispatchers.Default) { coalescer.load("k", block) }
        awaitWaiters("k", 2)
        gate.complete(Unit)
        assertEquals("bitmap", a.await())
        assertEquals("bitmap", b.await())
        assertEquals(1, calls.get())
        withTimeout(5_000) { while (coalescer.inFlightCount() > 0) delay(2) }
    }

    @Test
    fun `one waiter cancelling does not cancel the work another waiter still needs`() = runBlocking {
        val calls = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val block: suspend () -> String? = {
            calls.incrementAndGet()
            gate.await()
            "bitmap"
        }
        val leaving = async(Dispatchers.Default) { coalescer.load("k", block) }
        val staying = async(Dispatchers.Default) { coalescer.load("k", block) }
        awaitWaiters("k", 2)
        leaving.cancelAndJoin()
        gate.complete(Unit)
        assertEquals("bitmap", withTimeout(5_000) { staying.await() })
        assertEquals(1, calls.get())
    }

    @Test
    fun `the shared work is cancelled once every waiter has left`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val block: suspend () -> String? = {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        val a = async(Dispatchers.Default) { coalescer.load("k", block) }
        val b = async(Dispatchers.Default) { coalescer.load("k", block) }
        started.await()
        awaitWaiters("k", 2)
        a.cancelAndJoin()
        b.cancelAndJoin()
        withTimeout(5_000) { cancelled.await() }
        withTimeout(5_000) { while (coalescer.inFlightCount() > 0) delay(2) }
    }

    @Test
    fun `different keys and later calls run independently`() = runBlocking {
        val calls = AtomicInteger()
        val block: suspend () -> String? = { "v${calls.incrementAndGet()}" }
        coalescer.load("a", block)
        coalescer.load("b", block)
        coalescer.load("a", block)
        assertEquals(3, calls.get())
        assertTrue(coalescer.inFlightCount() == 0)
    }

    @Test
    fun `a failing load propagates to every waiter and frees the key`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val block: suspend () -> String? = {
            gate.await()
            error("boom")
        }
        val a = async(Dispatchers.Default) { runCatching { coalescer.load("k", block) } }
        val b = async(Dispatchers.Default) { runCatching { coalescer.load("k", block) } }
        awaitWaiters("k", 2)
        gate.complete(Unit)
        assertTrue(a.await().isFailure)
        assertTrue(b.await().isFailure)
        assertEquals("ok", coalescer.load("k") { "ok" })
    }
}
