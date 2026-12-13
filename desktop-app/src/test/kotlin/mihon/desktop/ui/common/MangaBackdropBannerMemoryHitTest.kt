package mihon.desktop.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mihon.desktop.image.DesktopImageLoader
import mihon.desktop.image.ImageRequest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.Color
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

@OptIn(ExperimentalTestApi::class)
class MangaBackdropBannerMemoryHitTest {
    @TempDir
    lateinit var tempDir: Path

    private fun writePng(path: Path): Path {
        val image = BufferedImage(60, 90, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            color = Color.BLUE
            fillRect(0, 0, 60, 90)
            dispose()
        }
        ImageIO.write(image, "png", path.toFile())
        return path
    }

    @Test
    fun `backdrop reuses the warm cover thumbnail on the first frame without loading`() = runComposeUiTest {
        val cover = writePng(tempDir.resolve("cover.png"))
        val loader = DesktopImageLoader(tempDir.resolve("cache"))
        runBlocking {
            // Exactly what a MangaCover grid card loads.
            loader.load(
                ImageRequest(uri = cover.toString(), mangaId = 7L, maxThumbnailSize = DEFAULT_COVER_THUMBNAIL_SIZE),
            )
        }
        // Delete the source and the disk cache: only the in-memory thumbnail can satisfy the banner.
        Files.delete(cover)
        tempDir.resolve("cache").toFile().deleteRecursively()
        mainClock.autoAdvance = false
        setContent {
            MangaBackdropBanner(
                thumbnailUrl = cover.toString(),
                mangaId = 7L,
                imageLoader = loader,
                modifier = Modifier.size(320.dp, 200.dp),
            )
        }
        onNodeWithTag("manga-backdrop-image", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("manga-backdrop-image-fading", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `backdrop without a memory hit starts empty and loads asynchronously`() = runComposeUiTest {
        val loader = DesktopImageLoader(tempDir.resolve("cache"))
        mainClock.autoAdvance = false
        setContent {
            MangaBackdropBanner(
                thumbnailUrl = "http://10.255.255.1/cover.jpg",
                mangaId = 8L,
                imageLoader = loader,
                modifier = Modifier.size(320.dp, 200.dp),
            )
        }
        onNodeWithTag("manga-backdrop-image", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag("manga-backdrop-image-fading", useUnmergedTree = true).assertDoesNotExist()
    }
}
