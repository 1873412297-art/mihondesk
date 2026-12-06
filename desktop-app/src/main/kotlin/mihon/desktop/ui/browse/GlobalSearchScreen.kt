package mihon.desktop.ui.browse

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.desktop.download.DownloadFailureReason
import mihon.desktop.download.classifyDownloadFailure
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.ui.common.ErrorDetails
import mihon.desktop.ui.common.FailureExplanation
import mihon.desktop.ui.common.MangaCover
import mihon.desktop.ui.common.coverHeaders
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.entranceReveal
import mihon.desktop.ui.motion.hoverLift
import mihon.desktop.ui.motion.motionTween
import mihon.extension.model.SourceDescriptor
import mihon.extension.source.model.SManga

data class GlobalSearchSourceResult(
    val source: SourceDescriptor,
    val isLoading: Boolean = false,
    val mangas: List<SManga> = emptyList(),
    val errorMessage: String? = null,
    val failureReason: DownloadFailureReason? = null,
)

@Composable
fun GlobalSearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
    isSearching: Boolean,
    sourceResults: List<GlobalSearchSourceResult>,
    onMangaSelected: (SourceDescriptor, SManga) -> Unit,
    onViewSource: (SourceDescriptor) -> Unit,
    hasSources: Boolean = true,
    onlyPinned: Boolean = false,
    onToggleOnlyPinned: (Boolean) -> Unit = {},
) {
    val strings = LocalStrings.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("global-search-screen"),
    ) {
        // Top Search Bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onBack, modifier = Modifier.testTag("global-search-back-btn")) {
                Text(strings.mangaDetailBack)
            }
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                shape = RoundedCornerShape(14.dp),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.text(UiText.ClearSearch),
                            )
                        }
                    }
                },
                modifier = Modifier.weight(1f).testTag("global-search-input").onPreviewKeyEvent {
                    if (it.key == Key.Enter && it.type == KeyEventType.KeyUp && query.isNotBlank() && !isSearching &&
                        hasSources
                    ) {
                        onSearch()
                        true
                    } else {
                        false
                    }
                },
                placeholder = { Text(strings.browseSearchPlaceholder) },
                singleLine = true,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onSearch,
                enabled = query.isNotBlank() && !isSearching && hasSources,
                modifier = Modifier.testTag("global-search-submit-btn"),
            ) {
                Text(strings.browseSearchButton)
            }
        }

        // Filter options row
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = onlyPinned,
                onClick = { onToggleOnlyPinned(!onlyPinned) },
                label = { Text(strings.browseGlobalSearchOnlyPinned) },
                modifier = Modifier.testTag("global-search-only-pinned"),
            )
        }

        if (isSearching) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )
        }

        if (sourceResults.isEmpty() && !isSearching) {
            Box(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.entranceReveal(initialScale = 0.96f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                        modifier = Modifier.size(72.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }
                    Text(
                        text = if (!hasSources) {
                            strings.globalSearchNoSources
                        } else {
                            strings.globalSearchEnterQuery
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("global-search-results-list"),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(sourceResults, key = { it.source.id }) { item ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().testTag("source-result-${item.source.id}"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
                        tonalElevation = 1.dp,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = item.source.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    SmallBadge(item.source.lang.uppercase())
                                    if (item.mangas.isNotEmpty()) {
                                        SmallBadge(item.mangas.size.toString(), BadgeTone.Primary)
                                    }
                                    if (item.isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    }
                                }
                                TextButton(onClick = { onViewSource(item.source) }) {
                                    Text(strings.globalSearchViewAll)
                                }
                            }

                            item.errorMessage?.let { error ->
                                FailureExplanation(item.failureReason ?: classifyDownloadFailure(error))
                                ErrorDetails(error, "global-search-error-${item.source.id}")
                            }

                            if (!item.isLoading && item.mangas.isEmpty() && item.errorMessage == null) {
                                Text(
                                    text = strings.globalSearchNoResults,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.padding(vertical = 6.dp),
                                )
                            } else if (item.mangas.isNotEmpty()) {
                                val rowCoverHeaders = remember(item.source.baseUrl) {
                                    coverHeaders(item.source.baseUrl, null)
                                }
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp),
                                ) {
                                    items(item.mangas, key = { it.url }) { manga ->
                                        GlobalSearchMangaCard(
                                            manga = manga,
                                            headers = rowCoverHeaders,
                                            onClick = { onMangaSelected(item.source, manga) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchMangaCard(
    manga: SManga,
    headers: Map<String, String>,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val borderColor by animateColorAsState(
        targetValue = if (hovered) colors.primary.copy(alpha = 0.55f) else colors.outlineVariant.copy(alpha = 0.4f),
        animationSpec = motionTween(MotionTokens.SHORT),
        label = "global-card-border",
    )

    Surface(
        modifier = Modifier
            .width(138.dp)
            .hoverable(interaction)
            .hoverLift(interaction, hoverScale = 1.02f, hoverElevationY = (-2).dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("global-manga-${manga.url.hashCode()}"),
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = if (hovered) 3.dp else 1.dp,
    ) {
        Column {
            MangaCover(
                thumbnailUrl = manga.thumbnailUrl,
                contentDescription = manga.title,
                modifier = Modifier.fillMaxWidth().height(182.dp),
                headers = headers,
            )
            Text(
                text = manga.title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            )
        }
    }
}
