package mihon.desktop.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Constraints
import mihon.desktop.navigation.LocalShellPageActive
import mihon.desktop.ui.motion.LocalReducedMotion
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.PAGE_CROSSFADE

/**
 * Keeps every visited page composed and cross-fades between them. A page is composed the first
 * time it becomes active (cold start composes only the landing page) and is never disposed after.
 *
 * Hidden pages are not measured or placed, so they do not draw, take pointer input or focus, and
 * they are frozen: they keep the content lambda from when they were last active and do not
 * recompose on shell state changes until they become active again. They see
 * [LocalShellPageActive] = false, which turns off their back handlers.
 */
@Composable
internal fun <K : Any> KeepAlivePages(
    activeKey: K,
    modifier: Modifier = Modifier,
    fadeMillis: Int = PAGE_CROSSFADE,
    content: @Composable (K) -> Unit,
) {
    val keys = remember { mutableListOf<K>() }
    val firstKey = remember { activeKey }
    if (activeKey !in keys) keys += activeKey
    KeepAliveHost(modifier) {
        for (pageKey in keys) {
            key(pageKey) {
                KeepAliveSlot(
                    active = pageKey == activeKey,
                    fadeInOnFirstShow = pageKey != firstKey,
                    fadeMillis = fadeMillis,
                    blockPointersBelow = true,
                ) { content(pageKey) }
            }
        }
    }
}

/**
 * One kept-alive layer: composed the first time [visible] is true, then hidden (not placed and
 * frozen) instead of disposed while [visible] is false. Shows and hides without a fade.
 */
@Composable
internal fun KeepAliveLayer(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val mounted = remember { MountFlag() }
    if (visible) mounted.value = true
    if (!mounted.value) return
    KeepAliveHost(modifier) {
        KeepAliveSlot(active = visible, fadeInOnFirstShow = false, fadeMillis = 0, blockPointersBelow = false, content)
    }
}

private class MountFlag(var value: Boolean = false)

@Stable
private class KeepAliveSlotState(active: Boolean, initialAlpha: Float, var content: @Composable () -> Unit) {
    val alpha = Animatable(initialAlpha)
    var active by mutableStateOf(active)
    var hasFocus = false
    private val placedState = derivedStateOf { this.active || alpha.value > 0f }
    val placed: Boolean get() = placedState.value
}

@Composable
private fun KeepAliveSlot(
    active: Boolean,
    fadeInOnFirstShow: Boolean,
    fadeMillis: Int,
    blockPointersBelow: Boolean,
    content: @Composable () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val parentActive = LocalShellPageActive.current
    val focusManager = LocalFocusManager.current
    val slot = remember { KeepAliveSlotState(active, if (active && !fadeInOnFirstShow) 1f else 0f, content) }
    if (active) slot.content = content
    SideEffect { slot.active = active }
    LaunchedEffect(active) {
        if (!active && slot.hasFocus) focusManager.clearFocus(force = true)
        slot.fadeTo(active, animate = !reduced && fadeMillis > 0, fadeMillis = fadeMillis)
    }
    CompositionLocalProvider(LocalShellPageActive provides (parentActive && active)) {
        Box(modifier = Modifier.keepAliveSlot(slot, blockPointers = active && blockPointersBelow)) {
            val frozen = slot.content
            frozen()
        }
    }
}

private suspend fun KeepAliveSlotState.fadeTo(active: Boolean, animate: Boolean, fadeMillis: Int) {
    val target = if (active) 1f else 0f
    if (!animate) {
        alpha.snapTo(target)
        return
    }
    val easing = if (active) MotionTokens.EmphasizedDecelerate else MotionTokens.EmphasizedAccelerate
    alpha.animateTo(target, tween(fadeMillis, easing = easing))
}

private fun Modifier.keepAliveSlot(slot: KeepAliveSlotState, blockPointers: Boolean): Modifier = this
    .layoutId(slot)
    .graphicsLayer { alpha = slot.alpha.value }
    .then(if (blockPointers) Modifier.blockPointersBelow() else Modifier)
    .onFocusChanged { slot.hasFocus = it.hasFocus }
    .focusGroup()

/** Makes the active page hit-testable everywhere so a page fading out under it gets no input. */
private fun Modifier.blockPointersBelow(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

/** Measures and places only shown slots, the active one on top; hidden slots stay unplaced. */
@Composable
private fun KeepAliveHost(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier.fillMaxSize()) { measurables, constraints ->
        val childConstraints = fillConstraints(constraints)
        val shown = measurables.mapNotNull { measurable ->
            val slot = measurable.layoutId as? KeepAliveSlotState
            if (slot?.placed == true) measurable.measure(childConstraints) to slot.active else null
        }
        val width =
            boundedOr(constraints.hasBoundedWidth, constraints.maxWidth) { shown.maxOfOrNull { it.first.width } }
        val height = boundedOr(constraints.hasBoundedHeight, constraints.maxHeight) {
            shown.maxOfOrNull { it.first.height }
        }
        layout(width, height) {
            shown.forEach { (placeable, isActive) -> placeable.place(0, 0, zIndex = if (isActive) 1f else 0f) }
        }
    }
}

/** Slots fill the host like the old AnimatedContent children did. */
private fun fillConstraints(constraints: Constraints): Constraints = Constraints(
    minWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else 0,
    maxWidth = constraints.maxWidth,
    minHeight = if (constraints.hasBoundedHeight) constraints.maxHeight else 0,
    maxHeight = constraints.maxHeight,
)

private inline fun boundedOr(bounded: Boolean, max: Int, fallback: () -> Int?): Int =
    if (bounded) max else fallback() ?: 0
