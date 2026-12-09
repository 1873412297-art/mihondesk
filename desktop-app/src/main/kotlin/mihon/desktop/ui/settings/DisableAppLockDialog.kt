package mihon.desktop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.security.DesktopAppLockController
import mihon.desktop.security.DisableLockResult
import mihon.desktop.security.MIN_PIN_LENGTH
import mihon.desktop.security.systemAuthFailureMessage

internal const val DISABLE_LOCK_PIN_FIELD_TEST_TAG = "security-disable-pin-field"
internal const val DISABLE_LOCK_ERROR_TEST_TAG = "security-disable-pin-error"
internal const val DISABLE_LOCK_CONFIRM_BUTTON_TEST_TAG = "security-disable-confirm-button"
internal const val DISABLE_LOCK_CANCEL_BUTTON_TEST_TAG = "security-disable-cancel-button"
internal const val DISABLE_LOCK_SYSTEM_AUTH_BUTTON_TEST_TAG = "security-disable-system-auth-button"

/**
 * Verifies the user's current PIN (or Windows system identity if the PIN is forgotten) before
 * disabling app lock from Security settings.
 */
@Composable
internal fun DisableAppLockDialog(
    appLockController: DesktopAppLockController,
    onDisabled: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }

    fun submitPin() {
        if (verifying) return
        val failure = disableLockPinFailure(appLockController, strings, pin)
        error = failure
        if (failure == null) {
            pin = ""
            onDisabled()
        }
    }

    fun verifyWithSystemAuth() {
        if (verifying) return
        verifying = true
        error = null
        scope.launch {
            try {
                val failure = disableLockWithSystemAuthFailure(appLockController, strings)
                error = failure
                if (failure == null) {
                    pin = ""
                    onDisabled()
                }
            } finally {
                verifying = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!verifying) onDismiss() },
        title = { Text(strings.text(UiText.DisableLock)) },
        text = {
            DisableAppLockDialogBody(
                pin = pin,
                error = error,
                verifying = verifying,
                onPinChange = {
                    pin = it
                    error = null
                },
                onSubmit = ::submitPin,
                onSystemAuth = ::verifyWithSystemAuth,
            )
        },
        confirmButton = {
            TextButton(
                onClick = ::submitPin,
                enabled = !verifying,
                modifier = Modifier.testTag(DISABLE_LOCK_CONFIRM_BUTTON_TEST_TAG),
            ) {
                Text(strings.text(UiText.DisableLockAction))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !verifying,
                modifier = Modifier.testTag(DISABLE_LOCK_CANCEL_BUTTON_TEST_TAG),
            ) {
                Text(strings.dialogCancel)
            }
        },
    )
}

@Composable
private fun DisableAppLockDialogBody(
    pin: String,
    error: String?,
    verifying: Boolean,
    onPinChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onSystemAuth: () -> Unit,
) {
    val strings = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(strings.text(UiText.DisableLockPinPrompt))
        OutlinedTextField(
            value = pin,
            onValueChange = onPinChange,
            enabled = !verifying,
            label = { Text(strings.text(UiText.CurrentPin)) },
            singleLine = true,
            isError = error != null,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier.fillMaxWidth().testTag(DISABLE_LOCK_PIN_FIELD_TEST_TAG),
        )
        error?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag(DISABLE_LOCK_ERROR_TEST_TAG),
            )
        }
        TextButton(
            onClick = onSystemAuth,
            enabled = !verifying,
            modifier = Modifier.testTag(DISABLE_LOCK_SYSTEM_AUTH_BUTTON_TEST_TAG),
        ) {
            Text(
                if (verifying) {
                    strings.text(UiText.VerifyingIdentity)
                } else {
                    strings.text(UiText.DisableLockWithSystemAuth)
                },
            )
        }
    }
}

private suspend fun disableLockWithSystemAuthFailure(
    appLockController: DesktopAppLockController,
    strings: DesktopStrings,
): String? = try {
    val result = appLockController.resetLockWithSystemAuth(strings.text(UiText.SystemAuthPromptReason))
    systemAuthFailureMessage(result, strings)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    DesktopLogger.warn("AppLock", "System verification in settings failed unexpectedly", e)
    strings.text(UiText.SystemAuthFailed)
}

private fun disableLockPinFailure(
    appLockController: DesktopAppLockController,
    strings: DesktopStrings,
    currentPin: String,
): String? = when {
    currentPin.length < MIN_PIN_LENGTH -> strings.text(UiText.EnterCurrentPin)
    else -> when (appLockController.disableLockWithPin(currentPin)) {
        DisableLockResult.Success -> null
        DisableLockResult.WrongPin -> strings.text(UiText.WrongCurrentPin)
        DisableLockResult.NotConfigured -> strings.text(UiText.LockNotConfigured)
    }
}

@Composable
internal fun SetAppLockPinDialog(
    setPin: String,
    setPinConfirm: String,
    setPinError: String?,
    onPinChange: (String) -> Unit,
    onConfirmChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.text(UiText.SetAppLockPin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(strings.text(UiText.PinHint, MIN_PIN_LENGTH))
                OutlinedTextField(
                    value = setPin,
                    onValueChange = onPinChange,
                    label = { Text(strings.text(UiText.NewPin)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("security-pin-field"),
                )
                OutlinedTextField(
                    value = setPinConfirm,
                    onValueChange = onConfirmChange,
                    label = { Text(strings.text(UiText.ConfirmPin)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("security-pin-confirm-field"),
                )
                setPinError?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("security-pin-error"),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("security-set-pin-confirm-button"),
            ) {
                Text(strings.dialogOk)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("security-set-pin-cancel-button"),
            ) {
                Text(strings.dialogCancel)
            }
        },
    )
}
