package mihon.desktop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import mihon.desktop.reader.DesktopReaderSettingsStore
import mihon.desktop.reader.ReaderBackgroundColor
import mihon.desktop.reader.ReaderColorFilter
import mihon.desktop.reader.ReaderWheelBehavior
import mihon.reader.model.ReadingMode
import mihon.reader.model.ScaleMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderSettingsPane(presenter: SettingsPresenter) {
    val strings = LocalStrings.current
    var settings by remember { mutableStateOf(presenter.readerSettings.value) }
    val update: (mihon.desktop.reader.DesktopReaderSettings) -> Unit = { updated ->
        settings = updated
        presenter.saveReaderSettings(updated)
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            strings.settingsSectionReader,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsOptionGroup(
                    title = strings.settingsDefaultReadingMode,
                    selected = settings.mode,
                    options = listOf(
                        ReadingMode.SINGLE_LTR to strings.readerModeSingleLtr,
                        ReadingMode.SINGLE_RTL to strings.readerModeSingleRtl,
                        ReadingMode.DUAL_LTR to strings.readerModeDualLtr,
                        ReadingMode.DUAL_RTL to strings.readerModeDualRtl,
                        ReadingMode.WEBTOON to strings.readerModeWebtoon,
                    ),
                    optionTag = { "settings-reading-mode-${it.name}" },
                    onSelect = { update(settings.copy(mode = it)) },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsOptionGroup(
                    title = strings.settingsDefaultScaleMode,
                    selected = settings.scaleMode,
                    options = listOf(
                        ScaleMode.FIT_WIDTH to strings.readerScaleFitWidth,
                        ScaleMode.FIT_HEIGHT to strings.readerScaleFitHeight,
                        ScaleMode.ORIGINAL to strings.readerScaleOriginal,
                    ),
                    onSelect = { update(settings.copy(scaleMode = it)) },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsSwitchRow(
                    label = strings.readerReserveCover,
                    checked = settings.coverOffset,
                    tag = "reader-reserve-cover",
                    onCheckedChange = { update(settings.copy(coverOffset = it)) },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsOptionGroup(
                    title = strings.settingsMouseWheelBehavior,
                    selected = settings.wheelBehavior,
                    options = listOf(
                        ReaderWheelBehavior.PAGE_NAVIGATION to strings.settingsWheelFlipPage,
                        ReaderWheelBehavior.SCROLL to strings.settingsWheelScrollPage,
                    ),
                    onSelect = { update(settings.copy(wheelBehavior = it)) },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsOptionGroup(
                    title = strings.readerColorFilter,
                    selected = settings.colorFilter,
                    options = listOf(
                        ReaderColorFilter.NONE to strings.readerFilterNone,
                        ReaderColorFilter.INVERT to strings.readerFilterInvert,
                        ReaderColorFilter.GRAYSCALE to strings.readerFilterGrayscale,
                        ReaderColorFilter.SEPIA to strings.readerFilterSepia,
                        ReaderColorFilter.NIGHT to strings.readerFilterNight,
                        ReaderColorFilter.CUSTOM to strings.readerFilterCustom,
                    ),
                    onSelect = { update(settings.copy(colorFilter = it)) },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsOptionGroup(
                    title = strings.readerBackgroundColor,
                    selected = settings.backgroundColor,
                    options = listOf(
                        ReaderBackgroundColor.DARK_GRAY to strings.readerBgDarkGray,
                        ReaderBackgroundColor.BLACK to strings.readerBgBlack,
                        ReaderBackgroundColor.WHITE to strings.readerBgWhite,
                        ReaderBackgroundColor.WARM_CREAM to strings.readerBgWarmCream,
                    ),
                    onSelect = { update(settings.copy(backgroundColor = it)) },
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SettingsSwitchRow(
                    label = strings.readerCropBorders,
                    checked = settings.cropBorders,
                    onCheckedChange = { update(settings.copy(cropBorders = it)) },
                )
                SettingsSwitchRow(
                    label = strings.readerCropBordersWebtoon,
                    checked = settings.cropBordersWebtoon,
                    onCheckedChange = { update(settings.copy(cropBordersWebtoon = it)) },
                )
                SettingsSwitchRow(
                    label = strings.readerKeepScreenOn,
                    checked = settings.keepScreenOn,
                    tag = "reader-keep-screen-on",
                    onCheckedChange = { update(settings.copy(keepScreenOn = it)) },
                )
                SettingsSwitchRow(
                    label = strings.readerPageFlash,
                    checked = settings.pageFlash,
                    tag = "reader-page-flash",
                    onCheckedChange = { update(settings.copy(pageFlash = it)) },
                )
                SettingsSwitchRow(
                    label = strings.readerWebtoonPreventDownsizing,
                    checked = settings.webtoonPreventDownsizing,
                    tag = "reader-webtoon-prevent-downsizing",
                    onCheckedChange = { update(settings.copy(webtoonPreventDownsizing = it)) },
                )
                SettingsSwitchRow(
                    label = strings.readerWebtoonDoubleTapZoom,
                    checked = settings.webtoonDoubleTapZoom,
                    tag = "reader-webtoon-double-tap-zoom",
                    onCheckedChange = { update(settings.copy(webtoonDoubleTapZoom = it)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> SettingsOptionGroup(
    title: String,
    selected: T,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    optionTag: ((T) -> String)? = null,
) {
    Text(title, fontWeight = FontWeight.Bold)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            val modifier = optionTag?.let { Modifier.testTag(it(value)) } ?: Modifier
            if (selected == value) {
                Button(onClick = {}, modifier = modifier) { Text(label) }
            } else {
                OutlinedButton(onClick = { onSelect(value) }, modifier = modifier) { Text(label) }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontWeight = FontWeight.Bold)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = tag?.let { Modifier.testTag(it) } ?: Modifier,
        )
    }
}
