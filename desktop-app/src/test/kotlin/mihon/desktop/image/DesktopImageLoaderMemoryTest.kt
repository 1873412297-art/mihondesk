package mihon.desktop.image

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.Color
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

class DesktopImageLoaderMemoryTest {
    @TempDir
    lateinit var tempDir: Path

    private fun writePng(path: Path, width: Int, height: Int, color: Color = Color.BLUE): Path {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            this.color = color
            fillRect(0, 0, width, height)
            dispose()
        }
        Files.createDirectories(path.parent)
        ImageIO.write(image, "png", path.toFile())
        return path
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path)) return
        Files.walk(path).use { stream -> stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
    }

    @Test
    fun `peekMemory misses before a load and returns the same bitmap after it`() = runBlocking {
        val cover = writePng(tempDir.resolve("src/cover.png"), 600, 900)
        val loader = DesktopImageLoader(tempDir.resolve("cache"))
        val request = ImageRequest(uri = cover.toString(), mangaId = 1L, maxThumbnailSize = 300)

        assertNull(loader.peekMemory(request))
        val loaded = loader.load(request)
        assertNotNull(loaded)
        assertSame(loaded, loader.peekMemory(request))
        // Equivalent request objects (new lambda, different headers) hit the same entry.
        assertSame(loaded, loader.peekMemory(request.copy(headers = mapOf("Referer" to "x"), onHttpError = {})))
        // A different thumbnail size is a different entry.
        assertNull(loader.peekMemory(request.copy(maxThumbnailSize = 200)))
    }

    @Test
    fun `a warm request is served from memory without touching the disk again`() = runBlocking {
        val cover = writePng(tempDir.resolve("src/cover.png"), 600, 900)
        val cache = tempDir.resolve("cache")
        val loader = DesktopImageLoader(cache)
        val request = ImageRequest(uri = cover.toString(), mangaId = 2L, maxThumbnailSize = 300)
        val warm = loader.load(request)
        assertEquals(300, warm!!.height)

        // Remove the source and every cache file: any disk access would now miss or fall back.
        deleteTree(tempDir.resolve("src"))
        deleteTree(cache.resolve(DesktopImageLoader.THUMBNAIL_DIR))

        assertSame(warm, loader.peekMemory(request))
        assertSame(warm, loader.load(request))
    }

    @Test
    fun `setting or removing a custom cover evicts that manga from memory`() = runBlocking {
        val cover = writePng(tempDir.resolve("src/cover.png"), 20, 30)
        val manager = CustomCoverManager(tempDir.resolve("covers"))
        val loader = DesktopImageLoader(tempDir.resolve("cache"), customCoverManager = manager)
        val request = ImageRequest(uri = cover.toString(), mangaId = 5L, maxThumbnailSize = 300)
        val other = ImageRequest(uri = cover.toString(), mangaId = 6L, maxThumbnailSize = 300)
        assertNotNull(loader.load(request))
        assertNotNull(loader.load(other))

        manager.setCustomCover(5L, writePng(tempDir.resolve("src/custom.png"), 40, 50, Color.GREEN))
        assertNull(loader.peekMemory(request))
        assertNotNull(loader.peekMemory(other))
        assertEquals(40, loader.load(request)!!.width)

        manager.removeCustomCover(5L)
        assertNull(loader.peekMemory(request))
        assertEquals(20, loader.load(request)!!.width)
    }

    @Test
    fun `invalidate and clearMemoryCache drop peekMemory hits`() = runBlocking {
        val cover = writePng(tempDir.resolve("src/cover.png"), 20, 30)
        val loader = DesktopImageLoader(tempDir.resolve("cache"))
        val a = ImageRequest(uri = cover.toString(), mangaId = 1L)
        val b = ImageRequest(uri = cover.toString(), mangaId = 2L)
        loader.load(a)
        loader.load(b)

        loader.invalidate(1L)
        assertNull(loader.peekMemory(a))
        assertNotNull(loader.peekMemory(b))

        loader.clearMemoryCache()
        assertNull(loader.peekMemory(b))
    }

    @Test
    fun `the memory cache honours its byte budget`() = runBlocking {
        // 20x30 thumbnails are 2400 bytes; the budget holds two request entries but not three.
        val loader = DesktopImageLoader(tempDir.resolve("cache"), maxMemoryBytes = 5_000L)
        val requests = (1..3).map { i ->
            ImageRequest(uri = writePng(tempDir.resolve("src/c$i.png"), 20, 30).toString(), mangaId = i.toLong())
        }
        requests.forEach { assertNotNull(loader.load(it)) }

        assertNull(loader.peekMemory(requests[0]))
        assertNotNull(loader.peekMemory(requests[2]))
        assert(loader.memoryCacheBytes() <= 5_000L) { "cache holds ${loader.memoryCacheBytes()} bytes" }
    }

    @Test
    fun `concurrent loads of the same request share one bitmap`() = runBlocking {
        val cover = writePng(tempDir.resolve("src/cover.png"), 600, 900)
        val loader = DesktopImageLoader(tempDir.resolve("cache"))
        val request = ImageRequest(uri = cover.toString(), mangaId = 9L, maxThumbnailSize = 300)
        val results = (1..8).map { async(kotlinx.coroutines.Dispatchers.Default) { loader.load(request) } }.awaitAll()
        results.forEach { assertSame(results.first(), it) }
    }
}
