package mihon.desktop.ui.browse

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.DesktopStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionTween

/** Title plus the global search, install-from-file, repositories and refresh buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrowseHeaderRow(
    state: BrowseUiState,
    strings: DesktopStrings,
    onOpenGlobalSearch: () -> Unit,
    onInstallFromFile: (java.io.File) -> Unit,
    onManageRepositories: () -> Unit,
    onRefresh: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = strings.browseTitle,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BrowseHeaderButton(
                label = strings.browseGlobalSearch,
                icon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                tag = "open-global-search-button",
                onClick = onOpenGlobalSearch,
            )
            BrowseHeaderButton(
                label = strings.browseInstallFromFile,
                icon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp)) },
                tag = "install-file-button",
                enabled = !state.isInstalling,
                onClick = {
                    val file = chooseMextFile(strings.text(UiText.ChooseExtension))
                    if (file != null) onInstallFromFile(file)
                },
            )
            BrowseHeaderButton(
                label = strings.browseManageRepositories,
                icon = { Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(18.dp)) },
                tag = "manage-repos-button",
                onClick = onManageRepositories,
            )
            BrowseHeaderButton(
                label = strings.browseRefresh,
                icon = { Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) },
                tag = "refresh-browse-button",
                onClick = onRefresh,
            )
        }
    }
}

@Composable
private fun BrowseHeaderButton(
    label: String,
    icon: @Composable () -> Unit,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, modifier = Modifier.testTag(tag), enabled = enabled) {
        icon()
        Spacer(modifier = Modifier.width(6.dp))
        Text(label)
    }
}

/** Sources / Extensions / Migration tabs, with a badge for pending extension updates. */
@Composable
internal fun BrowseTabs(
    state: BrowseUiState,
    strings: DesktopStrings,
    pendingUpdateCount: Int,
    onTabSelected: (BrowseTab) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BrowseSegmentTab(
                selected = state.selectedTab == BrowseTab.Sources,
                onClick = { onTabSelected(BrowseTab.Sources) },
                modifier = Modifier.weight(1f).testTag("browse-tab-sources"),
            ) {
                Text("${strings.browseTabSources} (${state.sources.size})")
            }
            BrowseSegmentTab(
                selected = state.selectedTab == BrowseTab.Extensions,
                onClick = { onTabSelected(BrowseTab.Extensions) },
                modifier = Modifier.weight(1f).testTag("browse-tab-extensions"),
            ) {
                val label = "${strings.browseTabExtensions} (${state.availableExtensions.size})"
                if (pendingUpdateCount > 0) {
                    BadgedBox(badge = { Badge { Text(pendingUpdateCount.toString()) } }) { Text(label) }
                } else {
                    Text(label)
                }
            }
            BrowseSegmentTab(
                selected = state.selectedTab == BrowseTab.Migration,
                onClick = { onTabSelected(BrowseTab.Migration) },
                modifier = Modifier.weight(1f).testTag("browse-tab-migration"),
            ) {
                Text(strings.browseTabMigration)
            }
        }
    }
}

@Composable
private fun BrowseSegmentTab(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = when {
            selected -> colors.primaryContainer.copy(alpha = 0.72f)
            hovered -> colors.surfaceContainerHigh
            else -> Color.Transparent
        },
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "browse-tab-bg",
    )
    val border = if (selected) {
        BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f))
    } else {
        null
    }
    Surface(
        modifier = modifier
            .hoverable(interaction)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected },
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = border,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

@Composable
internal fun BrowseSearchBar(state: BrowseUiState, strings: DesktopStrings, onQueryChange: (String) -> Unit) {
    if (state.selectedTab == BrowseTab.Migration) return
    OutlinedTextField(
        value = state.searchQuery,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("browse-search-bar"),
        shape = RoundedCornerShape(14.dp),
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingIcon = {
            if (state.searchQuery.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = strings.text(UiText.ClearSearch),
                    )
                }
            }
        },
        placeholder = { Text(strings.browseSearchPlaceholder) },
        singleLine = true,
    )
}

@Composable
internal fun BrowseErrorBanner(state: BrowseUiState, strings: DesktopStrings, onRefresh: () -> Unit) {
    val error = state.errorMessage ?: return
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        // Install failures get their own explanation next to the install status; everything
        // else is classified as a download/source failure.
        if (state.installFailure == null) {
            mihon.desktop.ui.common.FailureExplanation(mihon.desktop.download.classifyDownloadFailure(error))
        }
        mihon.desktop.ui.common.ErrorDetails(error, "browse-error")
        TextButton(
            onClick = onRefresh,
            enabled = !state.isLoading,
            modifier = Modifier.testTag("browse-error-retry"),
        ) {
            Text(strings.libraryRetry)
        }
    }
}
