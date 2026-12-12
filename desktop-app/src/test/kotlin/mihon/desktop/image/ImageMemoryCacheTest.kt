package mihon.desktop.image

import androidx.compose.ui.graphics.ImageBitmap
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class ImageMemoryCacheTest {
    private fun bitmap(width: Int, height: Int) = ImageBitmap(width, height)

    @Test
    fun `estimates bytes as width times height times four with a floor for empty images`() {
        assertEquals(10L * 20L * 4L, estimateImageBytes(bitmap(10, 20)))
        assertEquals(40L, estimateImageBytes(10, 0))
        assertEquals(4L, estimateImageBytes(0, 0))
    }

    @Test
    fun `evicts least recently used entries once the byte budget is exceeded`() {
        // Each 10x10 bitmap is 400 bytes; the budget fits two.
        val cache = ImageMemoryCache(maxBytes = 800L)
        val a = bitmap(10, 10)
        val b = bitmap(10, 10)
        val c = bitmap(10, 10)
        cache["a"] = a
        cache["b"] = b
        assertSame(a, cache["a"]) // touch a so b becomes the eldest
        cache["c"] = c

        assertNotNull(cache["a"])
        assertNull(cache["b"])
        assertNotNull(cache["c"])
        assertEquals(800L, cache.currentBytes)
    }

    @Test
    fun `the same bitmap under two keys is only counted once`() {
        val cache = ImageMemoryCache(maxBytes = 1_000L)
        val shared = bitmap(10, 10)
        cache["thumb"] = shared
        cache["request"] = shared
        assertEquals(400L, cache.currentBytes)
        cache.remove("thumb")
        assertEquals(400L, cache.currentBytes)
        cache.remove("request")
        assertEquals(0L, cache.currentBytes)
    }

    @Test
    fun `replacing an entry releases the old bitmap bytes`() {
        val cache = ImageMemoryCache(maxBytes = 10_000L)
        cache["k"] = bitmap(10, 10)
        cache["k"] = bitmap(20, 10)
        assertEquals(800L, cache.currentBytes)
        assertEquals(1, cache.size)
    }

    @Test
    fun `an oversized newest entry is kept while older entries are evicted`() {
        val cache = ImageMemoryCache(maxBytes = 500L)
        cache["small"] = bitmap(10, 10)
        val big = bitmap(30, 30)
        cache["big"] = big
        assertNull(cache["small"])
        assertSame(big, cache["big"])
        assertEquals(3_600L, cache.currentBytes)
    }

    @Test
    fun `removeKeys and clear keep byte accounting exact`() {
        val cache = ImageMemoryCache(maxBytes = 10_000L)
        cache["custom_1_5"] = bitmap(10, 10)
        cache["custom_2_5"] = bitmap(10, 10)
        cache.removeKeys { it is String && it.startsWith("custom_1_") }
        assertNull(cache["custom_1_5"])
        assertEquals(400L, cache.currentBytes)
        cache.clear()
        assertEquals(0L, cache.currentBytes)
        assertEquals(0, cache.size)
    }
}
