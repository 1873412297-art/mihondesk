package mihon.desktop.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.ui.common.LocalSearchFocusRequester
import mihon.desktop.ui.common.searchFocusRequester
import mihon.desktop.ui.common.trackTextInputFocus
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween

@Composable
internal fun SettingsSidebar(
    strings: DesktopStrings,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    matchingResults: List<SearchableSettingEntry>,
    selectedSection: SettingsSection,
    onSectionSelected: (SettingsSection) -> Unit,
    onSearchResult: (SearchableSettingEntry) -> Unit,
) {
    Column(modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
        Text(
            text = strings.settingsTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        SettingsSearchField(
            strings = strings,
            searchQuery = searchQuery,
            onSearchQueryChange = onSearchQueryChange,
            matchingResults = matchingResults,
            onSearchResult = onSearchResult,
        )
        SettingsSectionItems(
            strings = strings,
            searchQuery = searchQuery,
            selectedSection = selectedSection,
            onSectionSelected = onSectionSelected,
            onSearchQueryChange = onSearchQueryChange,
        )
    }
}

@Composable
private fun SettingsSearchField(
    strings: DesktopStrings,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    matchingResults: List<SearchableSettingEntry>,
    onSearchResult: (SearchableSettingEntry) -> Unit,
) {
    val searchFocusRequester = LocalSearchFocusRequester.current
    OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchQueryChange,
        placeholder = {
            Text(
                text = strings.settingsSearchPlaceholder,
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingIcon = {
            if (searchQuery.isNotEmpty()) {
                IconButton(
                    onClick = { onSearchQueryChange("") },
                    modifier = Modifier.testTag("settings-clear-search").size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = strings.text(UiText.ClearSearch),
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        textStyle = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .searchFocusRequester(searchFocusRequester)
            .trackTextInputFocus()
            .onPreviewKeyEvent { event ->
                handleSearchKey(event, searchQuery, matchingResults, onSearchQueryChange, onSearchResult)
            }
            .testTag("settings-search"),
    )
}

private fun handleSearchKey(
    event: androidx.compose.ui.input.key.KeyEvent,
    searchQuery: String,
    matchingResults: List<SearchableSettingEntry>,
    onSearchQueryChange: (String) -> Unit,
    onSearchResult: (SearchableSettingEntry) -> Unit,
): Boolean {
    if (event.key == Key.Escape && event.type == KeyEventType.KeyUp) {
        if (searchQuery.isEmpty()) return false
        onSearchQueryChange("")
        return true
    }
    if (event.key == Key.Enter && event.type == KeyEventType.KeyUp) {
        val first = matchingResults.firstOrNull() ?: return false
        onSearchResult(first)
        onSearchQueryChange("")
        return true
    }
    return false
}

@Composable
private fun SettingsSectionItems(
    strings: DesktopStrings,
    searchQuery: String,
    selectedSection: SettingsSection,
    onSectionSelected: (SettingsSection) -> Unit,
    onSearchQueryChange: (String) -> Unit,
) {
    SettingsSection.entries.forEachIndexed { index, section ->
        if (index == 0 || SettingsSection.entries[index - 1].group != section.group) {
            SettingsGroupHeader(strings, index, section)
        }
        SettingsSectionRow(
            strings = strings,
            section = section,
            isSelected = searchQuery.isBlank() && section == selectedSection,
            onClick = {
                onSectionSelected(section)
                onSearchQueryChange("")
            },
        )
    }
}

@Composable
private fun SettingsGroupHeader(strings: DesktopStrings, index: Int, section: SettingsSection) {
    val header = section.group.localized(strings)
    if (header != null) {
        Text(
            text = header,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(start = 14.dp, top = if (index == 0) 4.dp else 16.dp, bottom = 4.dp)
                .testTag("settings-group-${section.group.name}"),
        )
    } else {
        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
    }
}

@Composable
private fun SettingsSectionRow(
    strings: DesktopStrings,
    section: SettingsSection,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = navRowBackground(colors, isSelected, hovered),
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "settings-nav-bg",
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .testTag("settings-section-${section.name}"),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
    ) {
        SettingsSectionRowContent(strings, section, isSelected, hovered)
    }
}

@Composable
private fun SettingsSectionRowContent(
    strings: DesktopStrings,
    section: SettingsSection,
    isSelected: Boolean,
    hovered: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(if (isSelected) 18.dp else 0.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (isSelected) colors.primary else Color.Transparent),
        )
        Icon(
            imageVector = section.icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = navRowIconTint(colors, isSelected, hovered),
        )
        Text(
            text = section.localized(strings),
            color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

private fun navRowBackground(colors: ColorScheme, isSelected: Boolean, hovered: Boolean): Color = when {
    isSelected -> colors.primaryContainer.copy(alpha = 0.65f)
    hovered -> colors.surfaceContainerHigh
    else -> colors.surfaceContainerHigh.copy(alpha = 0f)
}

private fun navRowIconTint(colors: ColorScheme, isSelected: Boolean, hovered: Boolean): Color = when {
    isSelected -> colors.primary
    hovered -> colors.onSurface
    else -> colors.onSurfaceVariant
}
