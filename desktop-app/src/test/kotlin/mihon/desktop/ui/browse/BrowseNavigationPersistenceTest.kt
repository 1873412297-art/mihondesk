package mihon.desktop.ui.browse

import io.kotest.matchers.shouldBe
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.SManga
import org.junit.jupiter.api.Test

class BrowseNavigationPersistenceTest {

    @Test
    fun `BrowseRequests defaults to Home and preserves MangaDetail across reads`() {
        val requests = BrowseRequests()
        requests.navigationState shouldBe BrowseNavigationState.Home

        val source = SourceDescriptor(
            id = 42L,
            name = "Test Source",
            lang = "en",
            className = "ext.TestSource",
        )
        val manga = SManga(url = "/manga/1", title = "Test Manga")
        val detail = BrowseNavigationState.MangaDetail(source, manga)

        requests.navigationState = detail
        requests.navigationState shouldBe detail
    }
}
