package mihon.desktop.platform

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.awt.Component

/**
 * Pins the Compose internals [ComposeSceneTouchInjector] reflects on. When Compose is upgraded
 * this fails first: re-check the mediator members, then update the pinned version here.
 */
class ComposeSceneTouchInjectorDriftTest {

    @Test
    fun composeVersionIsTheOneTheInjectorWasVerifiedAgainst() {
        val jar = Class.forName(ComposeSceneTouchInjector.MEDIATOR_CLASS)
            .protectionDomain.codeSource.location.toString()
        jar shouldContain "ui-desktop-1.12.0"
    }

    @Test
    fun everyReflectedMemberStillExists() {
        ComposeSceneTouchInjector.reflectionAvailable() shouldBe true
    }

    @Test
    fun componentsWithoutAComposeSceneFailClosed() {
        ComposeSceneTouchInjector.resolve(object : Component() {}) shouldBe null
        ComposeSceneTouchInjector.resolve(null) shouldBe null
    }
}
