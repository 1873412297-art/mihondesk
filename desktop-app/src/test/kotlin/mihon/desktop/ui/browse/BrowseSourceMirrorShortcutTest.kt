package mihon.desktop.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import mihon.desktop.DesktopRuntime
import mihon.desktop.extension.ExtensionStoreService
import mihon.desktop.ui.UI_TEST_TIMEOUT
import mihon.extension.ipc.NetworkFailure
import mihon.extension.ipc.NetworkFailureKind
import mihon.extension.model.SourceDescriptor
import org.junit.jupiter.api.Test

class BrowseSourceMirrorShortcutTest {

    private val testSource = SourceDescriptor(
        id = 777L,
        name = "Mirror Test Source",
        lang = "zh",
        className = "ext.test.MirrorSource",
        supportsLatest = true,
    )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `source preferences button is shown when callback is provided and invokes it on click`() = runComposeUiTest {
        var opened = 0
        setContent {
            Box(modifier = Modifier.requiredSize(900.dp, 600.dp)) {
                BrowseSourceScreen(
                    state = BrowseSourceUiState(source = testSource),
                    onBack = {},
                    onModeChange = {},
                    onQueryChange = {},
                    onSearch = {},
                    onPageChange = {},
                    onMangaSelected = {},
                    onOpenPreferences = { opened++ },
                )
            }
        }

        onNodeWithTag("source-preferences-btn").assertIsDisplayed().performClick()
        opened shouldBe 1
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `source preferences button is hidden when callback is null`() = runComposeUiTest {
        setContent {
            Box(modifier = Modifier.requiredSize(900.dp, 600.dp)) {
                BrowseSourceScreen(
                    state = BrowseSourceUiState(source = testSource),
                    onBack = {},
                    onModeChange = {},
                    onQueryChange = {},
                    onSearch = {},
                    onPageChange = {},
                    onMangaSelected = {},
                )
            }
        }

        onNodeWithTag("source-preferences-btn").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `http 500 error banner displays switch mirror action and invokes callback`() = runComposeUiTest {
        var opened = 0
        setContent {
            Box(modifier = Modifier.requiredSize(900.dp, 600.dp)) {
                BrowseSourceScreen(
                    state = BrowseSourceUiState(
                        source = testSource,
                        errorMessage = "HttpException: HTTP error 500",
                    ),
                    onBack = {},
                    onModeChange = {},
                    onQueryChange = {},
                    onSearch = {},
                    onPageChange = {},
                    onMangaSelected = {},
                    onOpenPreferences = { opened++ },
                )
            }
        }

        onNodeWithTag("source-error-switch-mirror").assertIsDisplayed().performClick()
        opened shouldBe 1
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `http 500 error banner hides switch mirror action when preferences callback is null`() = runComposeUiTest {
        setContent {
            Box(modifier = Modifier.requiredSize(900.dp, 600.dp)) {
                BrowseSourceScreen(
                    state = BrowseSourceUiState(
                        source = testSource,
                        errorMessage = "HttpException: HTTP error 500",
                    ),
                    onBack = {},
                    onModeChange = {},
                    onQueryChange = {},
                    onSearch = {},
                    onPageChange = {},
                    onMangaSelected = {},
                    onOpenPreferences = null,
                )
            }
        }

        onNodeWithTag("source-error-switch-mirror").assertDoesNotExist()
    }

    @Test
    fun `shouldOfferMirrorSwitch matches route failures and ignores unrelated errors`() {
        shouldOfferMirrorSwitch("HttpException: HTTP error 500", null) shouldBe true
        shouldOfferMirrorSwitch("HTTP error 503", null) shouldBe true
        shouldOfferMirrorSwitch("Socket timed out", null) shouldBe true
        shouldOfferMirrorSwitch("Connection reset by peer", null) shouldBe true
        shouldOfferMirrorSwitch("UnknownHostException: mirror.example", null) shouldBe true
        shouldOfferMirrorSwitch("TLS: handshake failed", null) shouldBe true
        shouldOfferMirrorSwitch("HTTP error 429", null) shouldBe true
        shouldOfferMirrorSwitch("HTTP error 404", null) shouldBe true
        shouldOfferMirrorSwitch("blocked", NetworkFailure(NetworkFailureKind.SITE_BLOCKED, 403, "h")) shouldBe true
        shouldOfferMirrorSwitch("rate", NetworkFailure(NetworkFailureKind.RATE_LIMITED, 429, "h")) shouldBe true
        shouldOfferMirrorSwitch("5xx", NetworkFailure(NetworkFailureKind.HTTP_ERROR, 502, "h")) shouldBe true

        shouldOfferMirrorSwitch("Extension package file missing", null) shouldBe false
        shouldOfferMirrorSwitch("Page list is empty", null) shouldBe false
        shouldOfferMirrorSwitch("Unexpected parsing glitch", null) shouldBe false
        shouldOfferMirrorSwitch("verify", NetworkFailure(NetworkFailureKind.WEB_VERIFICATION, 403, "h")) shouldBe false
        shouldOfferMirrorSwitch(
            "auth",
            NetworkFailure(NetworkFailureKind.AUTHENTICATION_REQUIRED, 401, "h"),
        ) shouldBe false
        shouldOfferMirrorSwitch(null, null) shouldBe false
    }

    @Test
    fun `source preferences backDestination prefers returnToSource then extension then home`() {
        BrowseNavigationState.SourcePreferences(
            sourceId = testSource.id,
            returnToExtensionPkg = "ext.pkg",
            returnToSource = testSource,
        ).backDestination() shouldBe BrowseNavigationState.SourceView(testSource)

        BrowseNavigationState.SourcePreferences(
            sourceId = testSource.id,
            returnToExtensionPkg = "ext.pkg",
        ).backDestination() shouldBe BrowseNavigationState.ExtensionDetails("ext.pkg")

        BrowseNavigationState.SourcePreferences(
            sourceId = testSource.id,
        ).backDestination() shouldBe BrowseNavigationState.Home
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `opening preferences from source view falls back to returnToSource and returns to source`() = runComposeUiTest(
        testTimeout = UI_TEST_TIMEOUT,
    ) {
        val runtime = DesktopRuntime.forTesting()
        try {
            runtime.preferences.update {
                setProperty(ExtensionStoreService.PREF_KEY_REPOSITORIES, "http://127.0.0.1:9/repo")
            }
            val requests = BrowseRequests().apply {
                navigationState = BrowseNavigationState.SourceView(testSource)
            }
            setContent {
                Box(modifier = Modifier.requiredSize(1000.dp, 700.dp)) {
                    BrowseContentView(runtime = runtime, browseRequests = requests, onReadChapter = {})
                }
            }

            waitUntil(timeoutMillis = 15_000) {
                onAllNodesWithTag("source-preferences-btn").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("source-preferences-btn").performClick()

            waitUntil(timeoutMillis = 15_000) {
                onAllNodesWithTag("source-preferences-screen").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("source-preferences-screen").assertIsDisplayed()
            onNodeWithTag("source-preferences-back").performClick()

            waitUntil(timeoutMillis = 15_000) {
                onAllNodesWithTag("browse-source-screen").fetchSemanticsNodes().isNotEmpty()
            }
            requests.navigationState shouldBe BrowseNavigationState.SourceView(testSource)
        } finally {
            runBlocking { runtime.shutdown() }
        }
    }
}
