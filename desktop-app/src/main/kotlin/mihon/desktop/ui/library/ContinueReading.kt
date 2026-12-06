package mihon.desktop.ui.library

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.library.model.LibraryChapter
import mihon.desktop.library.model.LibraryManga
import mihon.desktop.ui.common.DesktopTooltipBox
import mihon.desktop.ui.motion.hoverLift

/**
 * Orders chapters in chronological reading order.
 *
 * Mihon sources typically return chapters newest-first (`sourceOrder = 0` is newest), and
 * unnumbered extras/omakes carry `chapterNumber = -1.0`. Unnumbered chapters stay anchored at
 * their relative slots in the source's chronological order while numbered chapters are sorted
 * ascending by `chapterNumber`.
 */
fun chaptersInReadingOrder(chapters: List<LibraryChapter>): List<LibraryChapter> {
    if (chapters.size <= 1) return chapters
    val baseChronological = if (detectSourceNewestFirst(chapters)) {
        chapters.sortedByDescending { it.sourceOrder }
    } else {
        chapters.sortedBy { it.sourceOrder }
    }
    val numberedSorted = baseChronological.withIndex()
        .filter { it.value.chapterNumber >= 0.0 }
        .sortedWith(compareBy<IndexedValue<LibraryChapter>> { it.value.chapterNumber }.thenBy { it.index })
        .iterator()
    return baseChronological.map { chapter ->
        if (chapter.chapterNumber >= 0.0) numberedSorted.next().value else chapter
    }
}

private fun detectSourceNewestFirst(chapters: List<LibraryChapter>): Boolean {
    val numbered = chapters.filter { it.chapterNumber >= 0.0 }
    val firstNumbered = numbered.minByOrNull { it.sourceOrder }
    val lastNumbered = numbered.maxByOrNull { it.sourceOrder }
    if (firstNumbered != null && lastNumbered != null && firstNumbered.chapterNumber != lastNumbered.chapterNumber) {
        return firstNumbered.chapterNumber > lastNumbered.chapterNumber
    }
    val dated = chapters.filter { it.dateUpload > 0L }
    val firstDated = dated.minByOrNull { it.sourceOrder }
    val lastDated = dated.maxByOrNull { it.sourceOrder }
    if (firstDated != null && lastDated != null && firstDated.dateUpload != lastDated.dateUpload) {
        return firstDated.dateUpload > lastDated.dateUpload
    }
    return numbered.isEmpty()
}

/**
 * The chapter "continue reading" opens: the most recently modified in-progress unread chapter,
 * otherwise the first unread chapter after the latest read chapter in reading order (wrapping to
 * the first unread chapter if needed), or the last chapter once everything has been read. Null
 * when there are none.
 */
fun nextChapterToRead(chapters: List<LibraryChapter>): LibraryChapter? {
    val ordered = chaptersInReadingOrder(chapters)
    if (ordered.isEmpty()) return null
    val inProgress = ordered.withIndex()
        .filter { !it.value.read && it.value.lastPageRead > 0L }
        .maxWithOrNull(compareBy<IndexedValue<LibraryChapter>> { it.value.lastModifiedAt }.thenBy { it.index })
        ?.value
    if (inProgress != null) return inProgress
    val lastReadIndex = ordered.indexOfLast { it.read }
    if (lastReadIndex >= 0) {
        return ordered.drop(lastReadIndex + 1).firstOrNull { !it.read }
            ?: ordered.firstOrNull { !it.read }
            ?: ordered.last()
    }
    return ordered.first()
}

/** Whether a library card offers the one-click continue-reading button. */
internal fun showsContinueReading(manga: LibraryManga, isSelectionMode: Boolean): Boolean =
    !isSelectionMode && manga.unreadCount > 0

/** Small play button overlaid on a library cover that opens the next chapter without visiting the details page. */
@Composable
internal fun ContinueReadingButton(
    manga: LibraryManga,
    isSelectionMode: Boolean,
    onContinueReading: ((Long) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (onContinueReading == null || !showsContinueReading(manga, isSelectionMode)) return
    val label = LocalStrings.current.text(UiText.ContextResumeReading)
    val interaction = remember { MutableInteractionSource() }
    DesktopTooltipBox(text = label, modifier = modifier) {
        FilledIconButton(
            onClick = { onContinueReading(manga.id) },
            interactionSource = interaction,
            modifier = Modifier
                .size(34.dp)
                .hoverLift(interaction, hoverScale = 1.08f, hoverElevationY = (-1).dp)
                .testTag("library-continue-${manga.id}"),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = label,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
