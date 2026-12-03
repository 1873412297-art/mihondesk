package mihon.desktop.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.reader.AutoPageTurnPolicy
import mihon.desktop.reader.AutoScrollController
import mihon.desktop.reader.input.ReaderShortcutAction
import mihon.reader.model.ReadingMode

@Composable
internal fun ReaderAutoPlayControls(
    mode: ReadingMode,
    autoScrolling: Boolean,
    autoScrollSpeed: Int,
    autoPageIntervalSeconds: Int,
    onToggleAutoPlay: () -> Unit,
    onSpeedChange: (Int) -> Unit,
    onIntervalChange: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    val continuous = mode.isContinuousForAutoScroll()
    val toggleLabel = strings.text(if (continuous) UiText.AutoScrollToggle else UiText.AutoPageToggle)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        ReaderShortcutTooltip(label = toggleLabel, action = ReaderShortcutAction.TOGGLE_AUTO_SCROLL) {
            val colors = if (autoScrolling) {
                IconButtonDefaults.iconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else {
                IconButtonDefaults.iconButtonColors()
            }
            IconButton(
                onClick = onToggleAutoPlay,
                colors = colors,
                modifier = Modifier.testTag("reader-auto-scroll-toggle"),
            ) {
                Icon(
                    imageVector = if (autoScrolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = toggleLabel,
                )
            }
        }
        AutoPlaySpeedMenu(
            continuous = continuous,
            autoScrolling = autoScrolling,
            autoScrollSpeed = autoScrollSpeed,
            autoPageIntervalSeconds = autoPageIntervalSeconds,
            onSpeedChange = onSpeedChange,
            onIntervalChange = onIntervalChange,
        )
    }
}

@Composable
private fun AutoPlaySpeedMenu(
    continuous: Boolean,
    autoScrolling: Boolean,
    autoScrollSpeed: Int,
    autoPageIntervalSeconds: Int,
    onSpeedChange: (Int) -> Unit,
    onIntervalChange: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    var expanded by remember { mutableStateOf(false) }
    val formatPreset: (Int) -> String = { value ->
        if (continuous) "$value dp/s" else strings.text(UiText.SecondsShort, value)
    }
    val currentValue = if (continuous) autoScrollSpeed else autoPageIntervalSeconds
    val valueText = formatPreset(currentValue)
    val presets = if (continuous) AutoScrollController.PRESET_SPEEDS else AutoPageTurnPolicy.PRESET_INTERVALS
    val textColor = if (autoScrolling) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    val textWeight = if (autoScrolling) FontWeight.Bold else FontWeight.Normal

    Box {
        TextButton(
            onClick = { expanded = true },
            modifier = Modifier.testTag("reader-auto-play-speed"),
        ) {
            Text(text = valueText, color = textColor, fontWeight = textWeight)
        }
        AutoPlaySpeedDropdown(
            expanded = expanded,
            continuous = continuous,
            valueText = valueText,
            currentValue = currentValue,
            autoScrollSpeed = autoScrollSpeed,
            autoPageIntervalSeconds = autoPageIntervalSeconds,
            presets = presets,
            formatPreset = formatPreset,
            onSpeedChange = onSpeedChange,
            onIntervalChange = onIntervalChange,
            onSelectPreset = { preset ->
                if (continuous) onSpeedChange(preset) else onIntervalChange(preset)
                expanded = false
            },
            onDismiss = { expanded = false },
        )
    }
}

@Composable
private fun AutoPlaySpeedDropdown(
    expanded: Boolean,
    continuous: Boolean,
    valueText: String,
    currentValue: Int,
    autoScrollSpeed: Int,
    autoPageIntervalSeconds: Int,
    presets: List<Int>,
    formatPreset: (Int) -> String,
    onSpeedChange: (Int) -> Unit,
    onIntervalChange: (Int) -> Unit,
    onSelectPreset: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        AutoPlayStepRow(
            continuous = continuous,
            valueText = valueText,
            autoScrollSpeed = autoScrollSpeed,
            autoPageIntervalSeconds = autoPageIntervalSeconds,
            onSpeedChange = onSpeedChange,
            onIntervalChange = onIntervalChange,
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        for (preset in presets) {
            AutoPlayPresetItem(
                preset = preset,
                label = formatPreset(preset),
                active = preset == currentValue,
                onClick = { onSelectPreset(preset) },
            )
        }
    }
}

@Composable
private fun AutoPlayPresetItem(
    preset: Int,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = {
            if (active) Icon(Icons.Rounded.Check, contentDescription = null)
        },
        onClick = onClick,
        modifier = Modifier.testTag("reader-auto-play-preset-$preset"),
    )
}

@Composable
private fun AutoPlayStepRow(
    continuous: Boolean,
    valueText: String,
    autoScrollSpeed: Int,
    autoPageIntervalSeconds: Int,
    onSpeedChange: (Int) -> Unit,
    onIntervalChange: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    val slowerAction = {
        if (continuous) {
            onSpeedChange(AutoScrollController(autoScrollSpeed).slower())
        } else {
            onIntervalChange(AutoPageTurnPolicy.slower(autoPageIntervalSeconds))
        }
    }
    val fasterAction = {
        if (continuous) {
            onSpeedChange(AutoScrollController(autoScrollSpeed).faster())
        } else {
            onIntervalChange(AutoPageTurnPolicy.faster(autoPageIntervalSeconds))
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(8.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = slowerAction, modifier = Modifier.testTag("reader-auto-play-slower")) {
                Icon(Icons.Rounded.Remove, contentDescription = strings.text(UiText.AutoScrollSlower))
            }
            Text(valueText, style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = fasterAction, modifier = Modifier.testTag("reader-auto-play-faster")) {
                Icon(Icons.Rounded.Add, contentDescription = strings.text(UiText.AutoScrollFaster))
            }
        }
    }
}
