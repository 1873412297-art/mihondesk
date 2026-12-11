package mihon.desktop.ui.settings

import io.kotest.matchers.shouldBe
import mihon.desktop.i18n.UiText
import mihon.desktop.updates.AppUpdateOutcome
import mihon.desktop.updates.AppUpdateOutcomeKind
import org.junit.jupiter.api.Test
import java.nio.file.Path

class AppUpdateOutcomeTextTest {
    private val log = Path.of("installer-update.log")

    @Test
    fun `each installer outcome has its own explanation`() {
        previousOutcomeText(AppUpdateOutcome(true, log)) shouldBe UiText.AppUpdatePreviousSuccess
        previousOutcomeText(AppUpdateOutcome(true, log, AppUpdateOutcomeKind.RebootRequired, 3010)) shouldBe
            UiText.AppUpdatePreviousRebootRequired
        previousOutcomeText(AppUpdateOutcome(false, log, AppUpdateOutcomeKind.Cancelled, 1223)) shouldBe
            UiText.AppUpdatePreviousCancelled
        previousOutcomeText(AppUpdateOutcome(false, log, AppUpdateOutcomeKind.Cancelled, 1602)) shouldBe
            UiText.AppUpdatePreviousCancelled
        previousOutcomeText(AppUpdateOutcome(false, log, AppUpdateOutcomeKind.Failed, 1618)) shouldBe
            UiText.AppUpdatePreviousBusy
        previousOutcomeText(AppUpdateOutcome(false, log, AppUpdateOutcomeKind.Failed, 1603)) shouldBe
            UiText.AppUpdatePreviousFailedCode
        previousOutcomeText(AppUpdateOutcome(false, log)) shouldBe UiText.AppUpdatePreviousFailed
    }
}
