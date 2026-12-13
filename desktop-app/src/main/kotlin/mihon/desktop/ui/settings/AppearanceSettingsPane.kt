package mihon.desktop.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.preferences.DesktopPreferenceStore
import mihon.desktop.preferences.DesktopPreferences
import mihon.desktop.preferences.ThemeMode
import mihon.desktop.ui.common.ContentDensity
import mihon.desktop.ui.common.LocalSpacing
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween
import mihon.desktop.ui.theme.DesktopAppTheme
import mihon.desktop.ui.theme.ThemeRegistry

@Composable
internal fun AppearanceSettingsPane(
    preferenceStore: DesktopPreferenceStore,
    presenter: SettingsPresenter,
    onPreferencesChanged: ((DesktopPreferences) -> Unit)?,
    contentDensity: ContentDensity,
    onContentDensityChange: (ContentDensity) -> Unit,
) {
    val strings = LocalStrings.current
    val preferences = presenter.preferences.value

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(LocalSpacing.current.sectionGap),
    ) {
        Text(
            strings.settingsSectionAppearance,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        SettingsBentoGrid(
            items = listOf(
                {
                    SettingsStudioCard(modifier = Modifier.fillMaxHeight()) {
                        Text(strings.settingsThemeModeTitle, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(
                                ThemeMode.System to strings.settingsThemeSystem,
                                ThemeMode.Light to strings.settingsThemeLight,
                                ThemeMode.Dark to strings.settingsThemeDark,
                            ).forEach { (mode, label) ->
                                val isSelected = preferences.themeMode == mode
                                if (isSelected) {
                                    Button(
                                        onClick = {},
                                        modifier = Modifier.testTag("theme-button-${mode.name}"),
                                    ) {
                                        Text(label)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            val updated = presenter.updatePreferences { it.copy(themeMode = mode) }
                                            onPreferencesChanged?.invoke(updated)
                                        },
                                        modifier = Modifier.testTag("theme-button-${mode.name}"),
                                    ) {
                                        Text(label)
                                    }
                                }
                            }
                        }
                    }
                },
                {
                    InterfaceDensityCard(contentDensity, onContentDensityChange)
                },
            ),
        )

        SettingsBentoGrid(
            items = listOf(
                {
                    SettingsStudioCard(modifier = Modifier.fillMaxHeight()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f).padding(end = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(strings.settingsThemeAmoledTitle, fontWeight = FontWeight.Bold)
                                Text(
                                    strings.settingsThemeAmoledSubtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = preferences.themeDarkAmoled,
                                onCheckedChange = { isChecked ->
                                    val updated = presenter.updatePreferences { it.copy(themeDarkAmoled = isChecked) }
                                    onPreferencesChanged?.invoke(updated)
                                },
                                modifier = Modifier.testTag("amoled-switch"),
                            )
                        }
                    }
                },
                {
                    SettingsStudioCard(modifier = Modifier.fillMaxHeight()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f).padding(end = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(strings.settingsSplashEveryLaunchTitle, fontWeight = FontWeight.Bold)
                                Text(
                                    strings.settingsSplashEveryLaunchSubtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = preferences.splashEveryLaunch,
                                onCheckedChange = { isChecked ->
                                    val updated = presenter.updatePreferences { it.copy(splashEveryLaunch = isChecked) }
                                    onPreferencesChanged?.invoke(updated)
                                },
                                modifier = Modifier.testTag("splash-every-launch-switch"),
                            )
                        }
                    }
                },
            ),
        )

        SettingsStudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(strings.settingsEnableAnimationsTitle, fontWeight = FontWeight.Bold)
                    Text(
                        strings.settingsEnableAnimationsSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = preferences.enableAnimations,
                    onCheckedChange = { isChecked ->
                        val updated = presenter.updatePreferences { it.copy(enableAnimations = isChecked) }
                        onPreferencesChanged?.invoke(updated)
                    },
                    modifier = Modifier.testTag("enable-animations-switch"),
                )
            }
        }

        // Theme palette
        SettingsStudioCard {
            Text(strings.settingsAppThemeTitle, fontWeight = FontWeight.Bold)

            val themes = DesktopAppTheme.entries
            val isDark = when (preferences.themeMode) {
                ThemeMode.System -> androidx.compose.foundation.isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 820.dp) 3 else 2
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    themes.chunked(columns).forEach { rowThemes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            rowThemes.forEach { theme ->
                                val isSelected = preferences.appTheme == theme
                                val scheme = ThemeRegistry.getColorScheme(theme)
                                val previewColors = scheme.getColorScheme(
                                    isDark = isDark,
                                    isAmoled = preferences.themeDarkAmoled,
                                )
                                val interaction = remember { MutableInteractionSource() }
                                val hovered by interaction.collectIsHoveredAsState()
                                val tileBg by animateColorAsState(
                                    targetValue = when {
                                        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                                        hovered -> MaterialTheme.colorScheme.surfaceContainerHigh
                                        else -> MaterialTheme.colorScheme.surfaceContainer
                                    },
                                    animationSpec = motionTween(MotionTokens.SHORT),
                                    label = "theme-tile-bg",
                                )
                                val tileBorder by animateColorAsState(
                                    targetValue = when {
                                        isSelected -> MaterialTheme.colorScheme.primary
                                        hovered -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                                        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                    },
                                    animationSpec = motionTween(MotionTokens.SHORT),
                                    label = "theme-tile-border",
                                )

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .hoverable(interaction)
                                        .clickable(
                                            interactionSource = interaction,
                                            indication = LocalIndication.current,
                                        ) {
                                            val updated = presenter.updatePreferences { it.copy(appTheme = theme) }
                                            onPreferencesChanged?.invoke(updated)
                                        }
                                        .testTag("theme-palette-${theme.name}"),
                                    shape = RoundedCornerShape(14.dp),
                                    color = tileBg,
                                    border = BorderStroke(if (isSelected) 2.dp else 1.dp, tileBorder),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = strings.appThemeName(theme),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            listOf(
                                                previewColors.surfaceContainer,
                                                previewColors.primary,
                                                previewColors.secondary,
                                                previewColors.tertiary,
                                            ).forEach { swatch ->
                                                Box(
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .clip(CircleShape)
                                                        .background(swatch),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            repeat(columns - rowThemes.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}
