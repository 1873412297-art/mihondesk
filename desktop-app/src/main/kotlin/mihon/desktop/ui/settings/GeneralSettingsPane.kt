package mihon.desktop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mihon.desktop.i18n.AppLanguage
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.preferences.DesktopPreferences
import mihon.desktop.ui.common.LocalSnackbarHostState

@Composable
internal fun GeneralSettingsPane(
    preferenceStore: DesktopPreferenceStore,
    presenter: SettingsPresenter,
    onPreferencesChanged: ((DesktopPreferences) -> Unit)?,
    onOpenOnboarding: () -> Unit = {},
) {
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current
    val preferences = presenter.preferences.value

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            strings.settingsSectionGeneral,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        SettingsStudioCard {
            Text(
                strings.settingsLanguageTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    AppLanguage.System to strings.settingsLanguageSystem,
                    AppLanguage.SimplifiedChinese to strings.settingsLanguageSimplifiedChinese,
                    AppLanguage.TraditionalChinese to strings.settingsLanguageTraditionalChinese,
                    AppLanguage.English to strings.settingsLanguageEnglish,
                ).forEach { (lang, label) ->
                    val isSelected = preferences.language == lang
                    if (isSelected) {
                        Button(
                            onClick = {},
                            modifier = Modifier.testTag("language-button-${lang.name}"),
                        ) {
                            Text(label)
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                val updated = presenter.updatePreferences { it.copy(language = lang) }
                                onPreferencesChanged?.invoke(updated)
                            },
                            modifier = Modifier.testTag("language-button-${lang.name}"),
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        }

        SettingsBentoGrid(
            items = listOf(
                {
                    SettingsStudioCard(modifier = Modifier.fillMaxHeight()) {
                        GeneralToggleRow(
                            title = strings.incognitoTitle,
                            subtitle = strings.incognitoDescription,
                            checked = preferences.incognitoMode,
                            tag = "incognito-switch",
                            onCheckedChange = { isChecked ->
                                val updated = presenter.updatePreferences { it.copy(incognitoMode = isChecked) }
                                onPreferencesChanged?.invoke(updated)
                            },
                        )
                    }
                },
                {
                    SettingsStudioCard(modifier = Modifier.fillMaxHeight()) {
                        GeneralToggleRow(
                            title = strings.runInBackgroundTitle,
                            subtitle = strings.runInBackgroundSummary,
                            checked = preferences.runInBackgroundOnClose,
                            tag = "run-in-background-switch",
                            onCheckedChange = { isChecked ->
                                val updated = presenter.updatePreferences {
                                    it.copy(runInBackgroundOnClose = isChecked)
                                }
                                onPreferencesChanged?.invoke(updated)
                            },
                        )
                    }
                },
                {
                    SettingsStudioCard(modifier = Modifier.fillMaxHeight()) {
                        GeneralToggleRow(
                            title = strings.settingsShowNsfw,
                            subtitle = strings.settingsShowNsfwDesc,
                            checked = preferences.showNsfwSources,
                            tag = "settings-show-nsfw-switch",
                            onCheckedChange = { isChecked ->
                                val updated = presenter.updatePreferences { it.copy(showNsfwSources = isChecked) }
                                onPreferencesChanged?.invoke(updated)
                            },
                        )
                    }
                },
                {
                    SettingsStudioCard(modifier = Modifier.fillMaxHeight()) {
                        GeneralActionRow(
                            title = strings.settingsResetHiddenSources,
                            subtitle = strings.settingsResetHiddenSourcesDesc,
                            actionLabel = strings.settingsResetHiddenSources,
                            tag = "settings-reset-hidden-sources",
                            onClick = {
                                val updated = presenter.updatePreferences { it.copy(hiddenSourceIds = emptySet()) }
                                onPreferencesChanged?.invoke(updated)
                                scope.launch {
                                    snackbarHostState?.showSnackbar(strings.settingsResetHiddenSourcesSuccess)
                                }
                            },
                        )
                    }
                },
                {
                    SettingsStudioCard(modifier = Modifier.fillMaxHeight()) {
                        GeneralActionRow(
                            title = strings.settingsReshowOnboarding,
                            subtitle = strings.settingsReshowOnboardingDesc,
                            actionLabel = strings.settingsReshowOnboarding,
                            tag = "settings-reshow-onboarding-btn",
                            onClick = onOpenOnboarding,
                        )
                    }
                },
                {
                    SettingsStudioCard(modifier = Modifier.fillMaxHeight()) {
                        Text(
                            strings.settingsAppInfoTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            strings.settingsVersionLabel(
                                mihon.desktop.updates.DesktopAppUpdateService.CURRENT_VERSION,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            strings.settingsPlatformLabel(mihon.desktop.platform.DesktopPlatform.displayName),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            ),
        )
    }
}

@Composable
private fun GeneralToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun GeneralActionRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.testTag(tag),
        ) {
            Text(actionLabel)
        }
    }
}
