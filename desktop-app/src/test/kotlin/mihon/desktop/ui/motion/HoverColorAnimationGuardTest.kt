package mihon.desktop.ui.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.floats.shouldBeWithinPercentageOf
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Prevents black-flash regressions in Compose color animations.
 *
 * Compose's [animateColorAsState] interpolates in non-premultiplied Oklab space. Using
 * [Color.Transparent] (`RGBA(0, 0, 0, 0)`, black with `L = 0`) as an animation endpoint causes
 * intermediate frames toward light surface/container colors to pass through dark gray/black.
 */
@OptIn(ExperimentalTestApi::class)
class HoverColorAnimationGuardTest {

    @Test
    fun `transparent hover rest color preserves target RGB channels without dark midpoint`() = runComposeUiTest {
        mainClock.autoAdvance = false
        val surfaceContainerHigh = Color(0xFFFAF4F2)
        val restColor = surfaceContainerHigh.copy(alpha = 0f)
        restColor.alpha shouldBe 0f
        restColor.red shouldBe surfaceContainerHigh.red
        restColor.green shouldBe surfaceContainerHigh.green
        restColor.blue shouldBe surfaceContainerHigh.blue

        var hovered by mutableStateOf(false)
        var observed = restColor
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides false) {
                val animated by animateColorAsState(
                    targetValue = if (hovered) surfaceContainerHigh else restColor,
                    animationSpec = motionTween(MotionTokens.SHORT),
                    label = "hover-rest-guard",
                )
                observed = animated
            }
        }
        mainClock.advanceTimeByFrame()
        hovered = true
        mainClock.advanceTimeBy(MotionTokens.SHORT / 2L)
        waitForIdle()

        observed.alpha shouldBeGreaterThan 0.05f
        observed.alpha shouldBeLessThan 0.99f
        observed.red.shouldBeWithinPercentageOf(surfaceContainerHigh.red, 0.5)
        observed.green.shouldBeWithinPercentageOf(surfaceContainerHigh.green, 0.5)
        observed.blue.shouldBeWithinPercentageOf(surfaceContainerHigh.blue, 0.5)
    }

    @Test
    fun `transparent rest to light primaryContainer stays bright at midpoint`() = runComposeUiTest {
        mainClock.autoAdvance = false
        val surfaceContainerHigh = Color(0xFFFAF4F2)
        val primaryContainer = Color(0xFFFFDBCF)
        var selected by mutableStateOf(false)
        var observed = surfaceContainerHigh.copy(alpha = 0f)
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides false) {
                val animated by animateColorAsState(
                    targetValue = if (selected) {
                        primaryContainer.copy(alpha = 0.65f)
                    } else {
                        surfaceContainerHigh.copy(alpha = 0f)
                    },
                    animationSpec = motionTween(MotionTokens.SHORT),
                    label = "select-rest-guard",
                )
                observed = animated
            }
        }
        mainClock.advanceTimeByFrame()
        selected = true
        mainClock.advanceTimeBy(MotionTokens.SHORT / 2L)
        waitForIdle()

        observed.alpha shouldBeGreaterThan 0.05f
        observed.luminance() shouldBeGreaterThan 0.75f
    }

    @Test
    fun `all ui animateColorAsState calls avoid Color Transparent`() {
        val uiRoot = File("src/main/kotlin/mihon/desktop/ui")
        val offenders = uiRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                extractAnimateColorCalls(file.readText())
                    .filter { call -> "Color.Transparent" in call }
                    .map { "${file.path}: $it" }
            }
            .toList()
        offenders.shouldBeEmpty()
    }

    private fun extractAnimateColorCalls(source: String): List<String> {
        val marker = "animateColorAsState("
        val calls = mutableListOf<String>()
        var searchFrom = 0
        while (true) {
            val start = source.indexOf(marker, searchFrom)
            if (start < 0) break
            var depth = 0
            var index = start + marker.length - 1
            while (index < source.length) {
                when (source[index]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) break
                    }
                }
                index++
            }
            val end = (index + 1).coerceAtMost(source.length)
            calls += source.substring(start, end)
            searchFrom = end
        }
        return calls
    }
}
