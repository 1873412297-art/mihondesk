package mihon.reader.layout

import mihon.reader.model.PageDescriptor
import mihon.reader.model.PageId
import mihon.reader.model.ReadingMode
import mihon.reader.model.SplitSide
import java.util.Collections

enum class DualPageSplit {
    NEVER,
    ALWAYS,
    WIDE,
}

object PageGrouping {
    fun shouldSplit(
        page: PageDescriptor,
        split: DualPageSplit,
        rotateToFit: Boolean = false,
    ): Boolean {
        if (rotateToFit && page.isWide) return false
        return when (split) {
            DualPageSplit.NEVER -> false
            DualPageSplit.ALWAYS -> true
            DualPageSplit.WIDE -> page.isWide
        }
    }

    fun splitPages(
        pages: List<PageDescriptor>,
        split: DualPageSplit = DualPageSplit.WIDE,
        rotateToFit: Boolean = false,
        isRightToLeft: Boolean = false,
    ): List<PageDescriptor> {
        if (pages.isEmpty()) return emptyList()
        return buildList {
            for (page in pages) {
                if (rotateToFit && page.isWide) {
                    add(page.copy(width = page.height, height = page.width, rotated = true))
                } else if (shouldSplit(page, split, rotateToFit)) {
                    val halfWidth = maxOf(1, page.width / 2)
                    val left = page.copy(
                        width = halfWidth,
                        splitSide = SplitSide.LEFT,
                    )
                    val right = page.copy(
                        width = maxOf(1, page.width - halfWidth),
                        splitSide = SplitSide.RIGHT,
                    )
                    if (isRightToLeft) {
                        add(right)
                        add(left)
                    } else {
                        add(left)
                        add(right)
                    }
                } else {
                    add(page)
                }
            }
        }
    }

    fun dual(
        pages: List<PageDescriptor>,
        reserveCover: Boolean,
        split: DualPageSplit = DualPageSplit.WIDE,
        rotateToFit: Boolean = false,
        isRightToLeft: Boolean = false,
        shiftedRunStarts: Set<PageId> = emptySet(),
    ): List<List<PageDescriptor>> {
        if (pages.isEmpty()) return emptyList()

        val expanded = splitPages(pages, split, rotateToFit, isRightToLeft)
        val groups = buildList {
            var index = 0
            while (index < expanded.size) {
                val barrierStep = appendBarrierGroup(expanded, index)
                if (barrierStep > 0) {
                    index += barrierStep
                } else {
                    val runEnd = findPortraitRunEnd(expanded, index)
                    val runStartId = expanded[index].id
                    val reserveFirst = (index == 0 && reserveCover) xor (runStartId in shiftedRunStarts)
                    appendPortraitRun(expanded, index, runEnd, reserveFirst)
                    index = runEnd
                }
            }
        }
        return immutableSnapshot(groups)
    }

    /**
     * Returns the starting [PageId] of the contiguous portrait run containing [targetPageId], or
     * `null` if the page is a wide/split barrier or the only page in its run (shifting would be a no-op).
     */
    fun portraitRunStart(
        pages: List<PageDescriptor>,
        targetPageId: PageId,
        split: DualPageSplit = DualPageSplit.WIDE,
        rotateToFit: Boolean = false,
        isRightToLeft: Boolean = false,
    ): PageId? {
        if (pages.isEmpty()) return null
        val expanded = splitPages(pages, split, rotateToFit, isRightToLeft)
        var index = 0
        while (index < expanded.size) {
            val barrierStep = barrierStepAt(expanded, index)
            if (barrierStep > 0) {
                index += barrierStep
                continue
            }
            val runEnd = findPortraitRunEnd(expanded, index)
            if ((index until runEnd).any { expanded[it].id == targetPageId }) {
                return if (runEnd - index > 1) expanded[index].id else null
            }
            index = runEnd
        }
        return null
    }

    fun forMode(
        pages: List<PageDescriptor>,
        mode: ReadingMode,
        reserveCover: Boolean,
        split: DualPageSplit = DualPageSplit.WIDE,
        rotateToFit: Boolean = false,
        shiftedRunStarts: Set<PageId> = emptySet(),
    ): List<List<PageDescriptor>> {
        val groups = if (mode.isDualPage) {
            dual(pages, reserveCover, split, rotateToFit, mode.isRightToLeft, shiftedRunStarts)
        } else {
            immutableSnapshot(pages.map(::listOf))
        }
        return if (mode.isRightToLeft) {
            immutableSnapshot(groups.map { immutableSnapshot(it.reversed()) })
        } else {
            groups
        }
    }
}

private fun barrierStepAt(expanded: List<PageDescriptor>, index: Int): Int {
    val current = expanded[index]
    return when {
        current.splitSide != null && index + 1 < expanded.size && expanded[index + 1].id == current.id -> 2
        current.isUnsplitSpread() -> 1
        else -> 0
    }
}

private fun MutableList<List<PageDescriptor>>.appendBarrierGroup(
    expanded: List<PageDescriptor>,
    index: Int,
): Int {
    val step = barrierStepAt(expanded, index)
    if (step == 2) {
        add(immutableSnapshot(listOf(expanded[index], expanded[index + 1])))
    } else if (step == 1) {
        add(immutableSnapshot(listOf(expanded[index])))
    }
    return step
}

private fun findPortraitRunEnd(expanded: List<PageDescriptor>, start: Int): Int {
    var cursor = start
    while (cursor < expanded.size && barrierStepAt(expanded, cursor) == 0) {
        cursor++
    }
    return cursor
}

private fun MutableList<List<PageDescriptor>>.appendPortraitRun(
    expanded: List<PageDescriptor>,
    start: Int,
    end: Int,
    reserveFirst: Boolean,
) {
    var cursor = start
    if (reserveFirst && cursor < end) {
        add(immutableSnapshot(listOf(expanded[cursor])))
        cursor++
    }
    while (cursor < end) {
        add(immutableSnapshot(expanded.subList(cursor, minOf(cursor + 2, end))))
        cursor += 2
    }
}

private fun PageDescriptor.isUnsplitSpread(): Boolean = splitSide == null && !rotated && isWide

private fun <T> immutableSnapshot(items: Iterable<T>): List<T> = Collections.unmodifiableList(items.toList())
