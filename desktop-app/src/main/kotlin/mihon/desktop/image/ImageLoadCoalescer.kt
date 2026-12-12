package mihon.desktop.image

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Coalesces concurrent loads of the same key into one shared job running in [scope].
 * A waiter that is cancelled only stops waiting; the shared job is cancelled when its last waiter
 * leaves, and the key is freed as soon as the job completes.
 */
internal class ImageLoadCoalescer<K : Any, V>(private val scope: CoroutineScope) {
    private class Entry<V>(val deferred: Deferred<V>) {
        var waiters = 0
    }

    private val lock = Any()
    private val entries = HashMap<K, Entry<V>>()

    suspend fun load(key: K, block: suspend () -> V): V {
        val entry = synchronized(lock) {
            val existing = entries[key]?.takeIf { !it.deferred.isCompleted }
            val target = existing ?: Entry(scope.async(start = CoroutineStart.LAZY) { block() }).also { created ->
                entries[key] = created
                created.deferred.invokeOnCompletion {
                    synchronized(lock) { if (entries[key] === created) entries.remove(key) }
                }
            }
            target.waiters++
            target
        }
        entry.deferred.start()
        try {
            return entry.deferred.await()
        } finally {
            val abandoned = synchronized(lock) {
                entry.waiters--
                val last = entry.waiters == 0 && !entry.deferred.isCompleted
                if (last && entries[key] === entry) entries.remove(key)
                last
            }
            if (abandoned) entry.deferred.cancel()
        }
    }

    fun inFlightCount(): Int = synchronized(lock) { entries.values.count { !it.deferred.isCompleted } }

    fun waiterCount(key: K): Int = synchronized(lock) { entries[key]?.waiters ?: 0 }
}
