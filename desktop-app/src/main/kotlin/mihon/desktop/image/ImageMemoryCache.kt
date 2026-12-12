package mihon.desktop.image

import androidx.compose.ui.graphics.ImageBitmap
import java.nio.file.Path
import java.util.IdentityHashMap
import java.util.LinkedHashMap

/** Default decoded-bitmap budget: about 200 480 px grid thumbnails, enough for several shelves of covers. */
const val DEFAULT_MEMORY_CACHE_BYTES: Long = 128L * 1024L * 1024L

internal fun estimateImageBytes(width: Int, height: Int): Long =
    width.coerceAtLeast(1).toLong() * height.coerceAtLeast(1).toLong() * 4L

internal fun estimateImageBytes(bitmap: ImageBitmap): Long = estimateImageBytes(bitmap.width, bitmap.height)

/**
 * Request-level memory identity. Built without any I/O or hashing so it is safe to compute on the
 * UI thread. Headers and the error callback do not change which image a request resolves to, so
 * they are deliberately left out (the disk cache ignores them too).
 */
internal data class ImageMemoryKey(
    val uri: String?,
    val mangaId: Long?,
    val localMangaPath: Path?,
    val maxThumbnailSize: Int?,
)

internal fun ImageRequest.memoryKey(): ImageMemoryKey = ImageMemoryKey(
    uri = uri?.trim()?.takeIf { it.isNotEmpty() },
    mangaId = mangaId,
    localMangaPath = localMangaPath,
    maxThumbnailSize = maxThumbnailSize?.takeIf { it > 0 },
)

/**
 * Thread-safe LRU of decoded bitmaps bounded by an estimated byte budget instead of an entry count.
 * A bitmap stored under several keys (request key plus internal thumb_/uri_ keys) is counted once.
 */
internal class ImageMemoryCache(val maxBytes: Long) {
    private val entries = LinkedHashMap<Any, ImageBitmap>(64, 0.75f, true)
    private val references = IdentityHashMap<ImageBitmap, Int>()
    private var bytes = 0L

    val currentBytes: Long get() = synchronized(this) { bytes }
    val size: Int get() = synchronized(this) { entries.size }

    operator fun get(key: Any): ImageBitmap? = synchronized(this) { entries[key] }

    operator fun set(key: Any, value: ImageBitmap) {
        synchronized(this) {
            val previous = entries.put(key, value)
            if (previous !== value) {
                retain(value)
                previous?.let(::release)
            }
            trimKeeping(key)
        }
    }

    fun remove(key: Any): ImageBitmap? = synchronized(this) { entries.remove(key)?.also(::release) }

    fun removeKeys(predicate: (Any) -> Boolean) {
        synchronized(this) {
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (predicate(entry.key)) {
                    iterator.remove()
                    release(entry.value)
                }
            }
        }
    }

    fun clear() {
        synchronized(this) {
            entries.clear()
            references.clear()
            bytes = 0L
        }
    }

    private fun retain(bitmap: ImageBitmap) {
        val count = references[bitmap] ?: 0
        if (count == 0) bytes += estimateImageBytes(bitmap)
        references[bitmap] = count + 1
    }

    private fun release(bitmap: ImageBitmap) {
        val count = references[bitmap] ?: return
        if (count <= 1) {
            references.remove(bitmap)
            bytes -= estimateImageBytes(bitmap)
        } else {
            references[bitmap] = count - 1
        }
    }

    /** Evicts eldest entries until within budget; the entry just written is never evicted. */
    private fun trimKeeping(newest: Any) {
        val iterator = entries.entries.iterator()
        while (bytes > maxBytes && iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key == newest) continue
            iterator.remove()
            release(entry.value)
        }
    }
}
