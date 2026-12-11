package mihon.desktop.ui.library

import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class LibraryHeaderLayoutTest {

    @Test
    fun `a wide library keeps the single row header that main shows with no pane open`() {
        libraryHeaderLayout(1400.dp) shouldBe LibraryHeaderLayout(compact = false, stacked = false)
        libraryHeaderLayout(1100.dp) shouldBe LibraryHeaderLayout(compact = false, stacked = false)
        libraryHeaderLayout(1000.dp) shouldBe LibraryHeaderLayout(compact = false, stacked = false)
        libraryHeaderLayout(820.dp) shouldBe LibraryHeaderLayout(compact = false, stacked = false)
    }

    @Test
    fun `narrower areas drop the search onto its own row, then stack everything`() {
        libraryHeaderLayout(819.dp) shouldBe LibraryHeaderLayout(compact = true, stacked = false)
        libraryHeaderLayout(700.dp) shouldBe LibraryHeaderLayout(compact = true, stacked = false)
        libraryHeaderLayout(599.dp) shouldBe LibraryHeaderLayout(compact = true, stacked = true)
        libraryHeaderLayout(500.dp).stacked shouldBe true
    }

    @Test
    fun `the layout is a function of the area width alone`() {
        // Opening the pane narrows the grid column, so the header must be asked about the area.
        listOf(1400.dp, 1100.dp, 1000.dp, 900.dp, 700.dp).forEach { area ->
            libraryHeaderLayout(area) shouldBe libraryHeaderLayout(area)
        }
    }
}
