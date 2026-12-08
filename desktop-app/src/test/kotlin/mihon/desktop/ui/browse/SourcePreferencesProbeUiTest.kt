package mihon.desktop.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import mihon.desktop.extension.MirrorProbeStatus
import mihon.desktop.extension.SourceMirrorProbeResult
import mihon.desktop.extension.SourcePreferenceDefinition
import mihon.desktop.extension.SourcePreferenceOption
import mihon.desktop.extension.SourcePreferenceType
import mihon.desktop.ui.UI_TEST_TIMEOUT
import mihon.extension.model.SourceDescriptor
import org.junit.jupiter.api.Test

class SourcePreferencesProbeUiTest {

    private val source = SourceDescriptor(
        id = 7777L,
        name = "Mirror Source",
        lang = "zh",
        className = "ext.test.MirrorSource",
        baseUrl = "https://mirror1.example.com",
    )

    private val mirrorDefinition = SourcePreferenceDefinition(
        key = "mirrorHost",
        title = "Mirror Domain",
        type = SourcePreferenceType.Select,
        defaultValue = "0",
        currentValue = "0",
        options = listOf(
            SourcePreferenceOption("mirror1.example.com", "0"),
            SourcePreferenceOption("mirror2.example.com", "1"),
            SourcePreferenceOption("mirror3.example.com", "2"),
            SourcePreferenceOption("mirror4.example.com", "3"),
        ),
    )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `clicking probe button runs probe, displays status badges, and switches to fastest mirror`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        var probeCalls = 0
        val changedValues = mutableListOf<Pair<String, String>>()
        val fakeResults = mapOf(
            "0" to SourceMirrorProbeResult(
                optionValue = "0",
                targetUrl = "https://mirror1.example.com/",
                status = MirrorProbeStatus.SERVER_ERROR,
                statusCode = 500,
            ),
            "1" to SourceMirrorProbeResult(
                optionValue = "1",
                targetUrl = "https://mirror2.example.com/",
                status = MirrorProbeStatus.REACHABLE,
                statusCode = 200,
                latencyMs = 240L,
            ),
            "2" to SourceMirrorProbeResult(
                optionValue = "2",
                targetUrl = "https://mirror3.example.com/",
                status = MirrorProbeStatus.REACHABLE,
                statusCode = 200,
                latencyMs = 85L,
            ),
            "3" to SourceMirrorProbeResult(
                optionValue = "3",
                targetUrl = "https://mirror4.example.com/",
                status = MirrorProbeStatus.BLOCKED,
                statusCode = 403,
            ),
        )

        setContent {
            Box(modifier = Modifier.requiredSize(1000.dp, 800.dp)) {
                SourcePreferencesScreen(
                    source = source,
                    definitions = listOf(mirrorDefinition),
                    values = mapOf("mirrorHost" to "0"),
                    onBack = {},
                    onValueChange = { key, value -> changedValues += key to value },
                    mirrorProbe = {
                        probeCalls++
                        fakeResults
                    },
                )
            }
        }

        onNodeWithTag("source-mirror-probe-mirrorHost").assertIsDisplayed()
        onNodeWithTag("source-mirror-fastest-mirrorHost").assertDoesNotExist()

        onNodeWithTag("source-mirror-probe-mirrorHost").performClick()
        waitUntil(timeoutMillis = 15_000) {
            onAllNodesWithTag("source-mirror-fastest-mirrorHost").fetchSemanticsNodes().isNotEmpty()
        }

        probeCalls shouldBe 1
        onNodeWithTag("source-mirror-selected-status-mirrorHost", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("500", substring = true)

        onNodeWithTag("source-preference-select-mirrorHost").performClick()
        waitUntil(timeoutMillis = 15_000) {
            onAllNodesWithTag("source-mirror-option-status-mirrorHost-2", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag("source-mirror-option-status-mirrorHost-1", useUnmergedTree = true)
            .assertTextContains("240 ms", substring = true)
        onNodeWithTag("source-mirror-option-status-mirrorHost-2", useUnmergedTree = true)
            .assertTextContains("85 ms", substring = true)
        onNodeWithTag("source-mirror-option-status-mirrorHost-3", useUnmergedTree = true)
            .assertTextContains("403", substring = true)

        onNodeWithTag("source-preference-select-option-mirrorHost-0").performClick()
        onNodeWithTag("source-mirror-fastest-mirrorHost").performClick()

        changedValues.last() shouldBe ("mirrorHost" to "2")
        onNodeWithTag("source-mirror-selected-status-mirrorHost", useUnmergedTree = true)
            .assertTextContains("85 ms", substring = true)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `non-mirror select preference does not show probe button`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val nonMirror = SourcePreferenceDefinition(
            key = "quality",
            title = "Image Quality",
            type = SourcePreferenceType.Select,
            defaultValue = "high",
            currentValue = "high",
            options = listOf(
                SourcePreferenceOption("Low", "low"),
                SourcePreferenceOption("High", "high"),
            ),
        )

        setContent {
            Box(modifier = Modifier.requiredSize(1000.dp, 800.dp)) {
                SourcePreferencesScreen(
                    source = source,
                    definitions = listOf(nonMirror),
                    values = mapOf("quality" to "high"),
                    onBack = {},
                    onValueChange = { _, _ -> },
                    mirrorProbe = { emptyMap() },
                )
            }
        }

        onNodeWithTag("source-preference-select-quality").assertIsDisplayed()
        onNodeWithTag("source-mirror-probe-quality").assertDoesNotExist()
        onNodeWithTag("source-mirror-fastest-quality").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `hides fastest button when all mirrors time out or are unreachable`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        setContent {
            Box(modifier = Modifier.requiredSize(1000.dp, 800.dp)) {
                SourcePreferencesScreen(
                    source = source,
                    definitions = listOf(mirrorDefinition),
                    values = mapOf("mirrorHost" to "0"),
                    onBack = {},
                    onValueChange = { _, _ -> },
                    mirrorProbe = {
                        mapOf(
                            "0" to SourceMirrorProbeResult(
                                optionValue = "0",
                                targetUrl = "https://mirror1.example.com/",
                                status = MirrorProbeStatus.TIMEOUT,
                            ),
                            "1" to SourceMirrorProbeResult(
                                optionValue = "1",
                                targetUrl = "https://mirror2.example.com/",
                                status = MirrorProbeStatus.UNREACHABLE,
                            ),
                        )
                    },
                )
            }
        }

        onNodeWithTag("source-mirror-probe-mirrorHost").performClick()
        waitUntil(timeoutMillis = 15_000) {
            onAllNodesWithTag("source-mirror-selected-status-mirrorHost", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        onNodeWithTag("source-mirror-selected-status-mirrorHost", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("source-mirror-fastest-mirrorHost").assertDoesNotExist()
    }
}
