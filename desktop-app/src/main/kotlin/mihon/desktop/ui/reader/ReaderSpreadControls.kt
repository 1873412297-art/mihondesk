package mihon.desktop.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.reader.input.ReaderShortcutAction
import mihon.reader.session.ReaderState

/** Compact bottom-toolbar controls for shifting dual-page alignment or merging a temporary single-page spread. */
@Composable
internal fun ReaderSpreadToolbarActions(
    state: ReaderState,
    onToggleSpreadShift: () -> Unit,
    onToggleTemporarySpread: () -> Unit,
) {
    when {
        state.mode.isDualPage -> DualSpreadShiftButton(
            shifted = state.isCurrentRunShifted(),
            onToggleSpreadShift = onToggleSpreadShift,
        )
        state.canToggleTemporarySpread -> SingleTempSpreadButtons(
            active = state.temporarySpread != null,
            onToggleTemporarySpread = onToggleTemporarySpread,
            onToggleSpreadShift = onToggleSpreadShift,
        )
    }
}

@Composable
private fun DualSpreadShiftButton(
    shifted: Boolean,
    onToggleSpreadShift: () -> Unit,
) {
    val label = LocalStrings.current.text(UiText.ReaderSpreadShiftButton)
    ReaderShortcutTooltip(label = label, action = ReaderShortcutAction.TOGGLE_SPREAD_OFFSET) {
        SpreadActionTextButton(
            label = label,
            highlighted = shifted,
            tag = "reader-spread-shift-toggle",
            onClick = onToggleSpreadShift,
        )
    }
}

@Composable
private fun SingleTempSpreadButtons(
    active: Boolean,
    onToggleTemporarySpread: () -> Unit,
    onToggleSpreadShift: () -> Unit,
) {
    val strings = LocalStrings.current
    val label = strings.text(if (active) UiText.ReaderTempSpreadExit else UiText.ReaderTempSpreadButton)
    ReaderShortcutTooltip(label = label, action = ReaderShortcutAction.TOGGLE_TEMPORARY_SPREAD) {
        SpreadActionTextButton(
            label = label,
            highlighted = active,
            tag = "reader-temp-spread-toggle",
            onClick = onToggleTemporarySpread,
        )
    }
    if (!active) return
    val swapLabel = strings.text(UiText.ReaderTempSpreadSwapPartner)
    ReaderShortcutTooltip(label = swapLabel, action = ReaderShortcutAction.TOGGLE_SPREAD_OFFSET) {
        SpreadActionTextButton(
            label = swapLabel,
            highlighted = false,
            tag = "reader-temp-spread-swap",
            onClick = onToggleSpreadShift,
        )
    }
}

@Composable
private fun SpreadActionTextButton(
    label: String,
    highlighted: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Text(
            text = label,
            color = if (highlighted) MaterialTheme.colorScheme.primary else Color.Unspecified,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** Transient HUD pill shown when spread offset or temporary spread merge changes. */
@Composable
internal fun BoxScope.ReaderSpreadHud(
    tick: Int,
    message: String?,
    ready: Boolean,
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(tick) {
        if (tick == 0 || message == null) return@LaunchedEffect
        visible = true
        kotlinx.coroutines.delay(READER_ZOOM_HUD_MILLIS)
        visible = false
    }
    if (!visible || !ready || message == null) return
    Surface(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 72.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("reader-spread-hud"),
        shape = RoundedCornerShape(999.dp),
        color = Color(0xB3000000),
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        shadowElevation = 6.dp,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

internal data class ReaderPageSpreadActions(
    val spreadToggleLabel: String? = null,
    val spreadShiftLabel: String? = null,
)

internal fun buildReaderPageSpreadActions(
    state: ReaderState,
    strings: DesktopStrings,
): ReaderPageSpreadActions = when {
    state.mode.isDualPage -> ReaderPageSpreadActions(
        spreadShiftLabel = strings.text(UiText.ReaderSpreadShiftButton),
    )
    state.canToggleTemporarySpread -> ReaderPageSpreadActions(
        spreadToggleLabel = strings.text(
            if (state.temporarySpread != null) UiText.ReaderTempSpreadExit else UiText.ReaderTempSpreadButton,
        ),
        spreadShiftLabel = if (state.temporarySpread != null) {
            strings.text(UiText.ReaderTempSpreadSwapPartner)
        } else {
            null
        },
    )
    else -> ReaderPageSpreadActions()
}
