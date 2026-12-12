package mihon.desktop.ui.library

import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class LibraryCardElevationTest {
    @Test
    fun `resting library cards draw no drop shadow`() {
        libraryCardShadowElevation(hovered = false) shouldBe 0.dp
    }

    @Test
    fun `hovered library cards keep the lifted shadow`() {
        libraryCardShadowElevation(hovered = true) shouldBe 6.dp
    }
}
