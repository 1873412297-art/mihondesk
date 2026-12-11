package mihon.desktop.ui
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.navigation.DesktopDestination
import mihon.desktop.security.DesktopAppLockController
import mihon.desktop.ui.common.DesktopTooltipBox
import mihon.desktop.ui.common.LocalSnackbarHostState
import mihon.desktop.ui.common.LocalSpacing
import mihon.desktop.ui.common.NavRailState
import mihon.desktop.ui.common.ProvideContentDensity
import mihon.desktop.ui.library.LibraryScreen
import mihon.desktop.ui.library.LibraryUiState
import mihon.desktop.ui.library.MangaDetailActions
import mihon.desktop.ui.library.MangaDetailUiState
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.motionSpring
import mihon.desktop.ui.motion.motionTween
import mihon.desktop.ui.tasks.DownloadsNavBadge

@Composable
internal fun ShellFrame(
    density: mihon.desktop.ui.common.ContentDensity,
    content: @Composable androidx.compose.foundation.layout.BoxWithConstraintsScope.() -> Unit,
) {
    ProvideContentDensity(density) {
        Surface(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize(), content = content)
        }
    }
}

/** Count shown on a navigation item; [error] badges use the error colour, others the primary colour. */
internal data class NavItemBadge(val count: Int, val error: Boolean, val testTag: String)

internal fun navBadgeFor(
    destination: DesktopDestination,
    updatesUnreadCount: Int,
    downloadsBadge: DownloadsNavBadge?,
): NavItemBadge? = when (destination) {
    DesktopDestination.Updates -> updatesUnreadCount.takeIf { it > 0 }
        ?.let { NavItemBadge(it, error = false, testTag = "updates-unread-badge") }
    DesktopDestination.Downloads ->
        downloadsBadge
            ?.let { NavItemBadge(it.count, error = it.failed, testTag = "downloads-nav-badge") }
    else -> null
}

@Composable
internal fun DesktopRail(
    expanded: Boolean,
    shellSelected: DesktopDestination,
    railSelected: DesktopDestination,
    updatesUnreadCount: Int,
    downloadsBadge: DownloadsNavBadge?,
    onToggle: () -> Unit,
    onDestinationSelected: (DesktopDestination) -> Unit,
    onLockNow: (() -> Unit)?,
    tonalElevation: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val strings = LocalStrings.current
    val toggleLabel = strings.text(if (expanded) UiText.CollapseNavigation else UiText.ExpandNavigation)
    val selected = railSelected
    val railWidth by animateDpAsState(
        targetValue = if (expanded) RAIL_EXPANDED_WIDTH else RAIL_COLLAPSED_WIDTH,
        animationSpec = motionSpring(MotionTokens.SPRING_FLUID_DAMPING, MotionTokens.SPRING_FLUID_STIFFNESS),
        label = "rail-width",
    )
    Surface(
        modifier = Modifier.fillMaxHeight()
            .width(railWidth)
            .testTag(DESKTOP_NAVIGATION_RAIL_TEST_TAG),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = tonalElevation,
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().padding(vertical = 10.dp),
                horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RAIL_PRIMARY_DESTINATIONS.forEach { destination ->
                    RailEntry(
                        destination = destination,
                        expanded = expanded,
                        selected = selected,
                        onDestinationSelected = onDestinationSelected,
                        badge = navBadgeFor(destination, updatesUnreadCount, downloadsBadge),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                RAIL_SECONDARY_DESTINATIONS.forEach { destination ->
                    RailEntry(
                        destination = destination,
                        expanded = expanded,
                        selected = selected,
                        onDestinationSelected = onDestinationSelected,
                        badge = navBadgeFor(destination, updatesUnreadCount, downloadsBadge),
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                if (onLockNow != null) {
                    DesktopTooltipBox(text = strings.text(UiText.LockApp)) {
                        IconButton(
                            onClick = onLockNow,
                            modifier = Modifier.padding(horizontal = 12.dp).testTag(DESKTOP_LOCK_NOW_BUTTON_TEST_TAG),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = strings.text(UiText.LockApp),
                            )
                        }
                    }
                }
                DesktopTooltipBox(
                    text = "$toggleLabel (${mihon.desktop.platform.DesktopPlatform.primaryModifierLabel}B)",
                ) {
                    IconButton(
                        onClick = onToggle,
                        modifier = Modifier.padding(horizontal = 12.dp).testTag(DESKTOP_RAIL_TOGGLE_TEST_TAG),
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.Menu,
                            contentDescription = toggleLabel,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            )
        }
    }
}

@Composable
internal fun RailEntry(
    destination: DesktopDestination,
    expanded: Boolean,
    selected: DesktopDestination,
    onDestinationSelected: (DesktopDestination) -> Unit,
    badge: NavItemBadge?,
) {
    if (!expanded) {
        DestinationItem(
            destination = destination,
            selected = selected,
            onDestinationSelected = onDestinationSelected,
            badge = badge,
        )
        return
    }
    val isSelected = destination == selected
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = railEntryBackground(colors, isSelected, hovered),
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "rail-entry-bg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "rail-entry-fg",
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Tab,
                onClick = { onDestinationSelected(destination) },
            )
            .semantics { this.selected = isSelected }
            .testTag("rail-item-${destination.name.lowercase()}"),
        color = containerColor,
        shape = RoundedCornerShape(12.dp),
    ) {
        RailEntryContent(destination, isSelected, contentColor, badge)
    }
}

private fun railEntryBackground(colors: ColorScheme, isSelected: Boolean, hovered: Boolean): Color = when {
    isSelected -> colors.primaryContainer.copy(alpha = 0.65f)
    hovered -> colors.surfaceContainerHigh
    else -> colors.surfaceContainerHigh.copy(alpha = 0f)
}

@Composable
private fun RailEntryContent(
    destination: DesktopDestination,
    isSelected: Boolean,
    contentColor: Color,
    badge: NavItemBadge?,
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(if (isSelected) 20.dp else 0.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (isSelected) colors.primary else Color.Transparent),
        )
        Icon(
            imageVector = destinationIcon(destination),
            contentDescription = null,
            tint = if (isSelected) colors.primary else contentColor,
        )
        Text(
            text = strings.destinationLabel(destination),
            maxLines = 1,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            modifier = Modifier.weight(1f),
        )
        RailEntryBadge(badge)
    }
}

@Composable
private fun RailEntryBadge(badge: NavItemBadge?) {
    if (badge == null) return
    val colors = MaterialTheme.colorScheme
    androidx.compose.material3.Badge(
        modifier = Modifier.testTag(badge.testTag),
        containerColor = if (badge.error) colors.error else colors.primary,
        contentColor = if (badge.error) colors.onError else colors.onPrimary,
    ) { Text(badge.count.toString()) }
}

@Composable
internal fun DestinationItem(
    destination: DesktopDestination,
    selected: DesktopDestination,
    onDestinationSelected: (DesktopDestination) -> Unit,
    badge: NavItemBadge? = null,
) {
    val strings = LocalStrings.current
    DesktopTooltipBox(text = strings.destinationLabel(destination)) {
        NavigationRailItem(
            selected = destination == selected,
            onClick = { onDestinationSelected(destination) },
            icon = {
                if (badge != null) {
                    androidx.compose.material3.BadgedBox(
                        badge = {
                            val colors = androidx.compose.material3.MaterialTheme.colorScheme
                            androidx.compose.material3.Badge(
                                modifier = Modifier.testTag(badge.testTag),
                                containerColor = if (badge.error) colors.error else colors.primary,
                                contentColor = if (badge.error) colors.onError else colors.onPrimary,
                            ) {
                                Text(
                                    badge.count.toString(),
                                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                )
                            }
                        },
                    ) {
                        Icon(
                            imageVector = destinationIcon(destination),
                            contentDescription = strings.destinationLabel(destination),
                        )
                    }
                } else {
                    Icon(
                        imageVector = destinationIcon(destination),
                        contentDescription = strings.destinationLabel(destination),
                    )
                }
            },
            // Collapsed rail is icon-only; the label is shown via the hover tooltip.
            label = null,
            alwaysShowLabel = false,
            colors = androidx.compose.material3.NavigationRailItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    }
}
