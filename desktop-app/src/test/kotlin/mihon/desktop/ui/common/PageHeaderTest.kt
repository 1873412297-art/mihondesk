package mihon.desktop.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalTestApi::class)
class PageHeaderTest {
    @Test
    fun rendersTitleSubtitleAndActions() = runComposeUiTest {
        setContent {
            MaterialTheme {
                PageHeader(title = "Library", subtitle = "All books") {
                    Text("Action")
                }
            }
        }
        onNodeWithTag(PAGE_HEADER_TITLE_TEST_TAG).assertExists()
        onNodeWithTag(PAGE_HEADER_TEST_TAG).assertExists()
        onNodeWithText("All books").assertExists()
        onNodeWithText("Action").assertExists()
    }
}
