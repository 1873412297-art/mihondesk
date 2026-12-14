
package mihon.desktop.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.ui.motion.LocalReducedMotion
import org.junit.jupiter.api.Test
import kotlin.math.abs

/** Pages are transparent on their own, so a cross-fade must not let the leaving page show through. */
@OptIn(ExperimentalTestApi::class)
class KeepAlivePagesOverlapTest {
    @Test
    fun `mid cross-fade hides the leaving page behind the entering page`() = runComposeUiTest {
        var active by mutableStateOf("a")
        var background = Color.Unspecified
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides false) {
                background = MaterialTheme.colorScheme.background
                Surface(Modifier.size(400.dp), color = MaterialTheme.colorScheme.background) {
                    KeepAlivePages(activeKey = active, modifier = Modifier.fillMaxSize()) { key ->
                        if (key == "a") {
                            // Old page: a solid unique colour where the new page draws nothing.
                            Box(Modifier.fillMaxSize().background(Color.Red).testTag("page-a"))
                        } else {
                            Box(Modifier.fillMaxSize().testTag("page-b"))
                        }
                    }
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        active = "b"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(80)
        val image = onRoot().captureToImage()
        val pixel = image.toPixelMap()[image.width / 2, image.height / 2]
        val off = maxOf(
            abs(pixel.red - background.red),
            abs(pixel.green - background.green),
            abs(pixel.blue - background.blue),
        )
        println("OVERLAP mid pixel=$pixel background=$background off=$off")
        (off < 0.08f) shouldBe true
        mainClock.autoAdvance = true
    }

    @Test
    fun `leaving page is gone shortly after the switch while the entering page keeps fading in`() = runComposeUiTest {
        var active by mutableStateOf("a")
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides false) {
                Box(Modifier.size(400.dp)) {
                    KeepAlivePages(activeKey = active, modifier = Modifier.fillMaxSize()) { key ->
                        Box(Modifier.fillMaxSize().testTag("page-" + key))
                    }
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        active = "b"
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(90)
        placed("page-a") shouldBe false
        placed("page-b") shouldBe true
        mainClock.autoAdvance = true
    }
}
