package mihon.desktop.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Constraints
import mihon.desktop.navigation.LocalShellPageActive
import mihon.desktop.navigation.LocalShellPageWarming
import mihon.desktop.ui.motion.LocalReducedMotion
import mihon.desktop.ui.motion.MotionTokens
import mihon.desktop.ui.motion.PAGE_CROSSFADE

/** Frames a warming page is measured, placed and drawn before it goes back to hidden. */
internal const val KEEP_ALIVE_WARM_FRAMES = 2

/** The leaving page fades out over this fraction of the cross-fade duration (140 ms -> 70 ms). */
internal const val PAGE_FADE_OUT_FRACTION = 0.5f

/**
 * Draw alpha of a warming page. Not 0: Skia drops a fully transparent layer, so its shaders,
 * glyphs and pictures would never be built. 1% under the opaque active page is not visible.
 */
internal const val KEEP_ALIVE_WARM_ALPHA = 0.01f

/**
 * Keeps every visited page composed and cross-fades between them. A page is composed the first
 * time it becomes active (cold start composes only the landing page) and is never disposed after.
 *
 * Hidden pages are not measured or placed, so they do not draw, take pointer input or focus, and
 * they are frozen: they keep the content lambda from when they were last active and do not
 * recompose on shell state changes until they become active again. They see
 * [LocalShellPageActive] = false, which turns off their back handlers.
 *
 * [warmKey] pre-mounts one inactive page while idle: it is composed (if new), then measured, placed
 * under the active page and drawn at [KEEP_ALIVE_WARM_ALPHA] for [KEEP_ALIVE_WARM_FRAMES] frames,
 * after which [onWarmed] is called; the caller clears [warmKey] and the page becomes an ordinary
 * hidden page. A warming page stays inactive ([LocalShellPageActive] = false,
 * [LocalShellPageWarming] = true), gets no pointer input and cannot take focus. Selecting it while
 * it warms activates the same composition.
 */
@Composable
internal fun <K : Any> KeepAlivePages(
    activeKey: K,
    modifier: Modifier = Modifier,
    fadeMillis: Int = PAGE_CROSSFADE,
    warmKey: K? = null,
    onWarmed: (K) -> Unit = {},
    content: @Composable (K) -> Unit,
) {
    val keys = remember { mutableListOf<K>() }
    val firstKey = remember { activeKey }
    if (activeKey !in keys) keys += activeKey
    if (warmKey != null && warmKey !in keys) keys += warmKey
    val currentOnWarmed by rememberUpdatedState(onWarmed)
    // Selecting the page that is warming makes it active: it is already as warm as it gets.
    LaunchedEffect(warmKey, activeKey) {
        if (warmKey != null && warmKey == activeKey) currentOnWarmed(warmKey)
    }
    KeepAliveHost(modifier) {
        for (pageKey in keys) {
            key(pageKey) {
                KeepAliveSlot(
                    active = pageKey == activeKey,
                    warming = pageKey == warmKey && pageKey != activeKey,
                    onWarmed = { currentOnWarmed(pageKey) },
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
        KeepAliveSlot(
            active = visible,
            warming = false,
            onWarmed = {},
            fadeInOnFirstShow = false,
            fadeMillis = 0,
            blockPointersBelow = false,
            content = content,
        )
    }
}

private class MountFlag(var value: Boolean = false)

@Stable
private class KeepAliveSlotState(
    active: Boolean,
    warming: Boolean,
    initialAlpha: Float,
    var content: @Composable () -> Unit,
) {
    val alpha = Animatable(initialAlpha)
    var active by mutableStateOf(active)
    var warming by mutableStateOf(warming)
    var hasFocus = false
    private val placedState = derivedStateOf { this.active || this.warming || alpha.value > 0f }
    val placed: Boolean get() = placedState.value

    /** Only drawn because it is warming (not active and not fading out). */
    val warmOnly: Boolean get() = warming && !active && alpha.value == 0f
    val drawAlpha: Float get() = if (warmOnly) KEEP_ALIVE_WARM_ALPHA else alpha.value
    val zIndex: Float get() = when {
        active -> 1f
        warmOnly -> -1f
        else -> 0f
    }
}

@Composable
private fun KeepAliveSlot(
    active: Boolean,
    warming: Boolean,
    onWarmed: () -> Unit,
    fadeInOnFirstShow: Boolean,
    fadeMillis: Int,
    blockPointersBelow: Boolean,
    content: @Composable () -> Unit,
) {
    val parentActive = LocalShellPageActive.current
    val slot = remember {
        KeepAliveSlotState(active, warming, if (active && !fadeInOnFirstShow) 1f else 0f, content)
    }
    if (active || warming) slot.content = content
    SideEffect {
        slot.active = active
        slot.warming = warming
    }
    KeepAliveSlotEffects(slot, active, warming, fadeMillis, onWarmed)
    CompositionLocalProvider(
        LocalShellPageActive provides (parentActive && active),
        LocalShellPageWarming provides warming,
    ) {
        val pageBackground = androidx.compose.material3.MaterialTheme.colorScheme.background
        Box(
            modifier = Modifier
                .keepAliveSlot(slot, slotPointers(active, warming, blockPointersBelow))
                .background(pageBackground),
        ) {
            val frozen = slot.content
            frozen()
        }
    }
}

/** Fades the slot with [active] and, while [warming], reports [onWarmed] after the warm frames. */
@Composable
private fun KeepAliveSlotEffects(
    slot: KeepAliveSlotState,
    active: Boolean,
    warming: Boolean,
    fadeMillis: Int,
    onWarmed: () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(active) {
        if (!active && slot.hasFocus) focusManager.clearFocus(force = true)
        slot.fadeTo(active, animate = !reduced && fadeMillis > 0, fadeMillis = fadeMillis)
    }
    val currentOnWarmed by rememberUpdatedState(onWarmed)
    LaunchedEffect(warming) {
        if (!warming) return@LaunchedEffect
        repeat(KEEP_ALIVE_WARM_FRAMES) { withFrameNanos { } }
        // Something inside grabbed focus despite the guard: give it up rather than keep it hidden.
        if (slot.hasFocus && !slot.active) focusManager.clearFocus(force = true)
        currentOnWarmed()
    }
}

private fun slotPointers(active: Boolean, warming: Boolean, blockPointersBelow: Boolean): Modifier = when {
    active && blockPointersBelow -> Modifier.blockPointersBelow()
    warming -> Modifier.swallowPointers()
    else -> Modifier
}

private suspend fun KeepAliveSlotState.fadeTo(active: Boolean, animate: Boolean, fadeMillis: Int) {
    val target = if (active) 1f else 0f
    if (!animate) {
        alpha.snapTo(target)
        return
    }
    if (active) {
        alpha.animateTo(target, tween(fadeMillis, easing = MotionTokens.EmphasizedDecelerate))
    } else {
        // Leave quickly: the old page is gone after about half the cross-fade, so it cannot linger
        // as a ghost under the entering page.
        val exitMillis = (fadeMillis * PAGE_FADE_OUT_FRACTION).toInt().coerceAtLeast(1)
        alpha.animateTo(target, tween(exitMillis, easing = LinearEasing))
    }
}

private fun Modifier.keepAliveSlot(slot: KeepAliveSlotState, pointers: Modifier): Modifier = this
    .layoutId(slot)
    .graphicsLayer { alpha = slot.drawAlpha }
    .then(pointers)
    .onFocusChanged { slot.hasFocus = it.hasFocus }
    // A warming page must not take focus, whether by traversal or by its own requestFocus.
    .focusProperties { onEnter = { if (slot.warming && !slot.active) cancelFocusChange() } }
    .focusGroup()

/** Makes the active page hit-testable everywhere so a page fading out under it gets no input. */
private fun Modifier.blockPointersBelow(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

/** Consumes every pointer change before a warming page's children can see it. */
private fun Modifier.swallowPointers(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

/** Measures and places only shown slots, the active one on top; hidden slots stay unplaced. */
@Composable
private fun KeepAliveHost(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier.fillMaxSize()) { measurables, constraints ->
        val childConstraints = fillConstraints(constraints)
        val shown = measurables.mapNotNull { measurable ->
            val slot = measurable.layoutId as? KeepAliveSlotState
            if (slot?.placed == true) measurable.measure(childConstraints) to slot else null
        }
        val width =
            boundedOr(constraints.hasBoundedWidth, constraints.maxWidth) { shown.maxOfOrNull { it.first.width } }
        val height = boundedOr(constraints.hasBoundedHeight, constraints.maxHeight) {
            shown.maxOfOrNull { it.first.height }
        }
        layout(width, height) {
            shown.forEach { (placeable, slot) -> placeable.place(0, 0, zIndex = slot.zIndex) }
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
