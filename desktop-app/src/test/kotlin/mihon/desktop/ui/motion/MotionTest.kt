package mihon.desktop.ui.motion

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class MotionTest {

    @Test
    fun `reduced motion turns every shared transition into an instant change`() {
        fadeThrough(reduced = true).targetContentEnter shouldBe EnterTransition.None
        fadeThrough(reduced = true).initialContentExit shouldBe ExitTransition.None
        crossFade(reduced = true).targetContentEnter shouldBe EnterTransition.None
    }

    @Test
    fun `normal motion animates`() {
        fadeThrough(reduced = false).targetContentEnter shouldNotBe EnterTransition.None
        crossFade(reduced = false).initialContentExit shouldNotBe ExitTransition.None
    }

    @Test
    fun `shell page switch is a short overlapping cross-fade without slide, scale or enter delay`() {
        val transform = fadeThrough(reduced = false)
        val enter = transitionParts(transform.targetContentEnter)
        val exit = transitionParts(transform.initialContentExit)

        // Full-page slide and scale resample the whole page every frame; the shell switch is alpha only.
        enter["slide"] shouldBe null
        enter["scale"] shouldBe null
        exit["slide"] shouldBe null
        exit["scale"] shouldBe null

        // Both fades start together and finish within 120-160 ms, so there is no exit-then-delayed-enter gap.
        val enterFade = tweenOf(enter["fade"])
        val exitFade = tweenOf(exit["fade"])
        enterFade.delay shouldBe 0
        exitFade.delay shouldBe 0
        (enterFade.durationMillis in 120..160) shouldBe true
        (exitFade.durationMillis in 120..160) shouldBe true
    }

    @Test
    fun `motionTween snaps under reduced motion`() = runComposeUiTest {
        var reducedSpec: Any? = null
        var normalSpec: Any? = null
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                reducedSpec = motionTween<Float>(MotionTokens.MEDIUM)
            }
            CompositionLocalProvider(LocalReducedMotion provides false) {
                normalSpec = motionTween<Float>(MotionTokens.MEDIUM)
            }
        }
        reducedSpec.shouldBeInstanceOf<SnapSpec<Float>>()
        normalSpec.shouldBeInstanceOf<TweenSpec<Float>>()
    }
}

/**
 * Reads the fade / slide / scale parts of an [EnterTransition] or [ExitTransition]. Compose keeps
 * them internal, so the test reaches them through the public JVM getters.
 */
private fun transitionParts(transition: Any): Map<String, Any?> {
    val data = publicMethod(transition, "getData\$animation").invoke(transition)
    return listOf("fade", "slide", "scale").associateWith { part ->
        publicMethod(data, "get" + part.replaceFirstChar { it.uppercase() }).invoke(data)
    }
}

private fun tweenOf(fade: Any?): TweenSpec<Float> {
    val present = fade.shouldBeInstanceOf<Any>()
    val spec = publicMethod(present, "getAnimationSpec").invoke(present)
    return spec.shouldBeInstanceOf<TweenSpec<Float>>()
}

/** Finds [name] on the first public class or interface in the hierarchy, since implementations are private. */
private fun publicMethod(target: Any, name: String): java.lang.reflect.Method {
    var type: Class<*>? = target.javaClass
    while (type != null) {
        val candidates = listOf(type) + type.interfaces
        candidates.firstOrNull { java.lang.reflect.Modifier.isPublic(it.modifiers) }?.let { publicType ->
            runCatching { return publicType.getMethod(name) }
        }
        type = type.superclass
    }
    error("No public method $name on ${target.javaClass.name}")
}
