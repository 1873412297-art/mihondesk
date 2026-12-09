package mihon.desktop.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.logging.DesktopLogger

const val DESKTOP_LOCK_SCREEN_TEST_TAG = "desktop-lock-screen"
const val DESKTOP_LOCK_PIN_FIELD_TEST_TAG = "desktop-lock-pin-field"
const val DESKTOP_LOCK_UNLOCK_BUTTON_TEST_TAG = "desktop-lock-unlock-button"
const val DESKTOP_LOCK_ERROR_TEST_TAG = "desktop-lock-error"
const val DESKTOP_LOCK_FORGOT_PIN_BUTTON_TEST_TAG = "desktop-lock-forgot-pin-button"
const val DESKTOP_LOCK_FORGOT_CONFIRM_BUTTON_TEST_TAG = "desktop-lock-forgot-confirm-button"
const val DESKTOP_LOCK_FORGOT_CANCEL_BUTTON_TEST_TAG = "desktop-lock-forgot-cancel-button"

internal fun systemAuthFailureMessage(result: SystemAuthResult, strings: DesktopStrings): String? = when (result) {
    SystemAuthResult.Verified -> null
    SystemAuthResult.Cancelled -> strings.text(UiText.SystemAuthCancelled)
    SystemAuthResult.Failed -> strings.text(UiText.SystemAuthFailed)
    is SystemAuthResult.Unavailable -> strings.text(UiText.SystemAuthUnavailable)
}

/**
 * Full-window lock screen. The parent (see [DesktopAppLockGate]) only composes this when the app is
 * locked, so no destination content or shell chrome is visible or interactive behind it.
 */
@Composable
fun DesktopLockScreen(
    onUnlock: (String) -> Boolean,
    onResetWithSystemAuth: suspend (reason: String) -> SystemAuthResult,
    modifier: Modifier = Modifier,
    appName: String = "Mihondesk",
) {
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }
    var showForgotConfirmation by remember { mutableStateOf(false) }

    fun submitPin() {
        if (verifying) return
        if (pin.isBlank()) {
            error = strings.text(UiText.EnterPin)
            return
        }
        if (onUnlock(pin)) {
            pin = ""
            error = null
        } else {
            pin = ""
            error = strings.text(UiText.WrongPin)
        }
    }

    fun startSystemVerification() {
        if (verifying) return
        showForgotConfirmation = false
        verifying = true
        error = null
        scope.launch {
            try {
                val result = onResetWithSystemAuth(strings.text(UiText.SystemAuthPromptReason))
                error = systemAuthFailureMessage(result, strings)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DesktopLogger.warn("AppLock", "System identity verification failed unexpectedly", e)
                error = strings.text(UiText.SystemAuthFailed)
            } finally {
                verifying = false
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxSize().testTag(DESKTOP_LOCK_SCREEN_TEST_TAG),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                modifier = Modifier.height(48.dp).width(48.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = strings.text(UiText.AppLocked, appName),
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = strings.text(UiText.EnterPinLibrary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(24.dp))
            OutlinedTextField(
                value = pin,
                onValueChange = {
                    pin = it
                    error = null
                },
                enabled = !verifying,
                label = { Text(strings.text(UiText.Pin)) },
                singleLine = true,
                isError = error != null,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submitPin() }),
                modifier = Modifier.width(280.dp).testTag(DESKTOP_LOCK_PIN_FIELD_TEST_TAG),
            )
            error?.let { message ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag(DESKTOP_LOCK_ERROR_TEST_TAG),
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { submitPin() },
                enabled = !verifying,
                modifier = Modifier.testTag(DESKTOP_LOCK_UNLOCK_BUTTON_TEST_TAG),
            ) {
                Text(strings.text(UiText.Unlock))
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = { showForgotConfirmation = true },
                enabled = !verifying,
                modifier = Modifier.testTag(DESKTOP_LOCK_FORGOT_PIN_BUTTON_TEST_TAG),
            ) {
                Text(
                    if (verifying) {
                        strings.text(UiText.VerifyingIdentity)
                    } else {
                        strings.text(UiText.ForgotPin)
                    },
                )
            }
        }
    }

    if (showForgotConfirmation) {
        AlertDialog(
            onDismissRequest = { showForgotConfirmation = false },
            title = { Text(strings.text(UiText.DisableLockQuestion)) },
            text = {
                Text(
                    strings.text(UiText.ForgotPinHint),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { startSystemVerification() },
                    modifier = Modifier.testTag(DESKTOP_LOCK_FORGOT_CONFIRM_BUTTON_TEST_TAG),
                ) {
                    Text(strings.text(UiText.VerifyAndDisableLock))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showForgotConfirmation = false },
                    modifier = Modifier.testTag(DESKTOP_LOCK_FORGOT_CANCEL_BUTTON_TEST_TAG),
                ) {
                    Text(strings.dialogCancel)
                }
            },
        )
    }
}

/**
 * Renders the lock screen instead of [content] while locked. Using a gate rather than a visual
 * overlay guarantees destination content and shell chrome are neither visible nor focusable.
 */
@Composable
fun DesktopAppLockGate(
    isLocked: Boolean,
    onUnlock: (String) -> Boolean,
    onResetWithSystemAuth: suspend (reason: String) -> SystemAuthResult,
    content: @Composable () -> Unit,
) {
    if (isLocked) {
        DesktopLockScreen(
            onUnlock = onUnlock,
            onResetWithSystemAuth = onResetWithSystemAuth,
        )
    } else {
        content()
    }
}
