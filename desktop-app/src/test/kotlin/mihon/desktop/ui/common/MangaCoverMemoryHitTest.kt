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
class MangaCoverMemoryHitTest {
    @TempDir
    lateinit var tempDir: Path

    private fun writePng(path: Path): Path {
        val image = BufferedImage(60, 90, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            color = Color.RED
            fillRect(0, 0, 60, 90)
            dispose()
        }
        ImageIO.write(image, "png", path.toFile())
        return path
    }

    @Test
    fun `a cover already in memory renders on the first frame without a placeholder`() = runComposeUiTest {
        val cover = writePng(tempDir.resolve("cover.png"))
        val loader = DesktopImageLoader(tempDir.resolve("cache"))
        runBlocking {
            loader.load(
                ImageRequest(uri = cover.toString(), mangaId = 3L, maxThumbnailSize = DEFAULT_COVER_THUMBNAIL_SIZE),
            )
        }
        // Delete the source: only the in-memory bitmap can satisfy this composition.
        Files.delete(cover)
        mainClock.autoAdvance = false
        setContent {
            MangaCover(
                thumbnailUrl = cover.toString(),
                mangaId = 3L,
                imageLoader = loader,
                modifier = Modifier.size(120.dp, 180.dp),
            )
        }
        onNodeWithTag("manga-cover-image", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("manga-cover-placeholder", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag("manga-cover-image-fading", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a cover not in memory still starts from the placeholder`() = runComposeUiTest {
        val loader = DesktopImageLoader(tempDir.resolve("cache"))
        mainClock.autoAdvance = false
        setContent {
            MangaCover(
                thumbnailUrl = "http://10.255.255.1/cover.jpg",
                mangaId = 4L,
                imageLoader = loader,
                modifier = Modifier.size(120.dp, 180.dp),
            )
        }
        onNodeWithTag("manga-cover-placeholder", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("manga-cover-image", useUnmergedTree = true).assertDoesNotExist()
    }
}
