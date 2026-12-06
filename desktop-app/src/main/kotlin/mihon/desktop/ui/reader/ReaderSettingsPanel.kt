package mihon.desktop.ui.reader

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.library.model.MangaReaderSettingsOverride
import mihon.desktop.reader.DesktopReaderSettings
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween

internal enum class ReaderSettingsScope {
    THIS_MANGA,
    GLOBAL,
}

private enum class ReaderSettingsPage {
    READING,
    GENERAL,
    FILTER,
}

internal val READER_SETTINGS_PANEL_WIDTH = 360.dp

/**
 * Non-modal side panel: every change is applied (and persisted) immediately so the page behind
 * shows the result while adjusting. There is no draft, save or cancel; Reset restores defaults.
 */
@Composable
internal fun ReaderSettingsPanel(
    settings: DesktopReaderSettings,
    onChange: (DesktopReaderSettings) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    globalSettings: DesktopReaderSettings = settings,
    currentOverride: MangaReaderSettingsOverride? = null,
    hasPerMangaScope: Boolean = false,
    onChangeInScope: ((DesktopReaderSettings, ReaderSettingsScope) -> Unit)? = null,
    onFollowGlobal: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    var page by remember { mutableStateOf(ReaderSettingsPage.READING) }
    var scope by remember(hasPerMangaScope) {
        mutableStateOf(if (hasPerMangaScope) ReaderSettingsScope.THIS_MANGA else ReaderSettingsScope.GLOBAL)
    }
    val displayedSettings = if (hasPerMangaScope && scope == ReaderSettingsScope.GLOBAL) globalSettings else settings
    val applyChange: (DesktopReaderSettings) -> Unit = { updated ->
        if (onChangeInScope != null) onChangeInScope(updated, scope) else onChange(updated)
    }
    Surface(
        modifier = modifier
            .padding(12.dp)
            .width(READER_SETTINGS_PANEL_WIDTH)
            .fillMaxHeight()
            .pointerHoverIcon(PointerIcon.Default)
            .testTag("reader-settings-panel")
            .semantics { paneTitle = strings.readerSettingsDialogTitle },
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        tonalElevation = 4.dp,
        shadowElevation = 16.dp,
        shape = RoundedCornerShape(20.dp),
    ) {
        ReaderSettingsPanelColumn(
            page = page,
            onSelectPage = { page = it },
            scope = scope,
            onSelectScope = { scope = it },
            hasPerMangaScope = hasPerMangaScope,
            currentOverride = currentOverride,
            displayedSettings = displayedSettings,
            onApplyChange = applyChange,
            onFollowGlobal = onFollowGlobal,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun ReaderSettingsPanelColumn(
    page: ReaderSettingsPage,
    onSelectPage: (ReaderSettingsPage) -> Unit,
    scope: ReaderSettingsScope,
    onSelectScope: (ReaderSettingsScope) -> Unit,
    hasPerMangaScope: Boolean,
    currentOverride: MangaReaderSettingsOverride?,
    displayedSettings: DesktopReaderSettings,
    onApplyChange: (DesktopReaderSettings) -> Unit,
    onFollowGlobal: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                strings.readerSettingsDialogTitle,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("reader-settings-close")) {
                Icon(Icons.Rounded.Close, contentDescription = strings.dialogClose)
            }
        }
        if (hasPerMangaScope) {
            SettingsScopeRow(
                scope = scope,
                hasActiveOverride = currentOverride != null && !currentOverride.isEmpty,
                onSelectScope = onSelectScope,
                onFollowGlobal = onFollowGlobal,
            )
        }
        SettingsTabRow(page = page, onSelect = onSelectPage)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (page) {
                ReaderSettingsPage.READING -> ReadingSettingsPage(displayedSettings, onApplyChange)
                ReaderSettingsPage.GENERAL -> GeneralSettingsPage(displayedSettings, onApplyChange)
                ReaderSettingsPage.FILTER -> FilterSettingsPage(displayedSettings, onApplyChange)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                onClick = { onApplyChange(DesktopReaderSettings()) },
                modifier = Modifier.testTag("reader-settings-reset"),
            ) { Text(strings.libraryFilterReset) }
        }
    }
}

@Composable
private fun SettingsScopeRow(
    scope: ReaderSettingsScope,
    hasActiveOverride: Boolean,
    onSelectScope: (ReaderSettingsScope) -> Unit,
    onFollowGlobal: (() -> Unit)?,
) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier.fillMaxWidth().testTag("reader-settings-scope-row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = scope == ReaderSettingsScope.THIS_MANGA,
            onClick = { onSelectScope(ReaderSettingsScope.THIS_MANGA) },
            label = { Text(strings.text(UiText.ReaderSettingsScopeThisManga)) },
            modifier = Modifier.testTag("reader-settings-scope-manga"),
        )
        FilterChip(
            selected = scope == ReaderSettingsScope.GLOBAL,
            onClick = { onSelectScope(ReaderSettingsScope.GLOBAL) },
            label = { Text(strings.text(UiText.ReaderSettingsScopeGlobal)) },
            modifier = Modifier.testTag("reader-settings-scope-global"),
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (hasActiveOverride && onFollowGlobal != null) {
                TextButton(
                    onClick = onFollowGlobal,
                    modifier = Modifier.testTag("reader-settings-follow-global"),
                ) {
                    Text(strings.text(UiText.ReaderSettingsFollowGlobal))
                }
            }
        }
    }
}

@Composable
private fun SettingsTabRow(page: ReaderSettingsPage, onSelect: (ReaderSettingsPage) -> Unit) {
    val strings = LocalStrings.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            SettingsTab(
                strings.readerSettingsTabReading,
                "reader-settings-tab-reading",
                page == ReaderSettingsPage.READING,
                Modifier.weight(1f),
            ) { onSelect(ReaderSettingsPage.READING) }
            SettingsTab(
                strings.readerSettingsTabGeneral,
                "reader-settings-tab-general",
                page == ReaderSettingsPage.GENERAL,
                Modifier.weight(1f),
            ) { onSelect(ReaderSettingsPage.GENERAL) }
            SettingsTab(
                strings.readerSettingsTabFilter,
                "reader-settings-tab-filter",
                page == ReaderSettingsPage.FILTER,
                Modifier.weight(1f),
            ) { onSelect(ReaderSettingsPage.FILTER) }
        }
    }
}

@Composable
private fun SettingsTab(
    label: String,
    tag: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) colors.primaryContainer else Color.Transparent,
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "reader-settings-tab-bg",
    )
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable(role = Role.Tab, onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(9.dp),
        color = bg,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}
