package mihon.desktop.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import mihon.desktop.reader.ReaderPageTransition
import mihon.reader.model.ReadingMode

internal val PageTransitionSpringSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMediumLow,
    visibilityThreshold = 0.001f,
)

private const val MAX_CARRIED_VELOCITY = 6f

internal data class ActivePageTransition(
    val outgoingSpread: ReaderSpread,
    val incomingSpread: ReaderSpread,
    val direction: Float,
    val transition: ReaderPageTransition,
)

internal data class PageTransitionRenderState(
    val settledSpread: ReaderSpread,
    val activeTransition: ActivePageTransition?,
    val generation: Int,
)

@Stable
internal class PageTransitionController(
    initialSpread: ReaderSpread,
    initialChapterId: Long?,
    initialMode: ReadingMode,
    initialSpreadLayoutKey: Any? = null,
) {
    val progressAnimatable: Animatable<Float, AnimationVector1D> = Animatable(1f)

    var settledGeneration by mutableIntStateOf(0)
        private set

    private var currentSettled: ReaderSpread = initialSpread
    private var lastChapterId: Long? = initialChapterId
    private var lastMode: ReadingMode = initialMode
    private var lastSpreadLayoutKey: Any? = initialSpreadLayoutKey
    private var currentActive: ActivePageTransition? = null

    private var generation: Int = 0
    private var snappedGeneration: Int = 0
    private var pendingInitialProgress: Float = 1f
    private var pendingTargetProgress: Float = 1f
    private var pendingInitialVelocity: Float = 0f
    private var pendingNeedsSnap: Boolean = false

    fun currentProgress(): Float {
        return if (snappedGeneration != generation) {
            pendingInitialProgress
        } else {
            progressAnimatable.value
        }
    }

    fun resolveForComposition(
        targetSpread: ReaderSpread,
        chapterId: Long?,
        mode: ReadingMode,
        transition: ReaderPageTransition,
        isRtl: Boolean,
        validPageIndices: IntRange,
        spreadLayoutKey: Any? = null,
    ): PageTransitionRenderState {
        if (shouldResetImmediately(targetSpread, chapterId, mode, transition, validPageIndices, spreadLayoutKey)) {
            resetToSpread(targetSpread, chapterId, mode, spreadLayoutKey)
            return PageTransitionRenderState(currentSettled, null, generation)
        }

        lastChapterId = chapterId
        lastMode = mode
        lastSpreadLayoutKey = spreadLayoutKey

        val active = currentActive
        if (active == null) {
            if (currentSettled != targetSpread) {
                startNewTransition(currentSettled, targetSpread, transition, isRtl, carriedVelocity = 0f)
            }
        } else {
            retargetActiveTransition(active, targetSpread, transition, isRtl)
        }

        return PageTransitionRenderState(currentSettled, currentActive, generation)
    }

    suspend fun runTransition(targetGeneration: Int) {
        if (targetGeneration != generation) return
        val active = currentActive
        if (active == null) {
            if (pendingNeedsSnap && snappedGeneration != targetGeneration) {
                progressAnimatable.snapTo(1f)
                snappedGeneration = targetGeneration
                pendingNeedsSnap = false
            }
            return
        }
        if (pendingNeedsSnap && snappedGeneration != targetGeneration) {
            progressAnimatable.snapTo(pendingInitialProgress)
            snappedGeneration = targetGeneration
            pendingNeedsSnap = false
        } else {
            snappedGeneration = targetGeneration
        }
        progressAnimatable.animateTo(
            targetValue = pendingTargetProgress,
            animationSpec = PageTransitionSpringSpec,
            initialVelocity = pendingInitialVelocity,
        )
        if (targetGeneration == generation) {
            val finalSpread = if (pendingTargetProgress >= 0.5f) {
                active.incomingSpread
            } else {
                active.outgoingSpread
            }
            currentSettled = finalSpread
            currentActive = null
            settledGeneration++
        }
    }

    private fun shouldResetImmediately(
        targetSpread: ReaderSpread,
        chapterId: Long?,
        mode: ReadingMode,
        transition: ReaderPageTransition,
        validPageIndices: IntRange,
        spreadLayoutKey: Any?,
    ): Boolean {
        return chapterId != lastChapterId ||
            mode != lastMode ||
            spreadLayoutKey != lastSpreadLayoutKey ||
            transition == ReaderPageTransition.NONE ||
            targetSpread.pageIndices.any { it !in validPageIndices } ||
            currentSettled.pageIndices.any { it !in validPageIndices }
    }

    private fun resetToSpread(
        targetSpread: ReaderSpread,
        chapterId: Long?,
        mode: ReadingMode,
        spreadLayoutKey: Any?,
    ) {
        lastChapterId = chapterId
        lastMode = mode
        lastSpreadLayoutKey = spreadLayoutKey
        currentSettled = targetSpread
        currentActive = null
        pendingInitialProgress = 1f
        pendingTargetProgress = 1f
        pendingInitialVelocity = 0f
        pendingNeedsSnap = true
        generation++
    }

    private fun startNewTransition(
        fromSpread: ReaderSpread,
        toSpread: ReaderSpread,
        transition: ReaderPageTransition,
        isRtl: Boolean,
        carriedVelocity: Float,
    ) {
        val fromIndex = fromSpread.pageIndices.firstOrNull() ?: 0
        val toIndex = toSpread.pageIndices.firstOrNull() ?: 0
        val dir = calculateSlideDirection(fromIndex, toIndex, isRtl)
        currentActive = ActivePageTransition(
            outgoingSpread = fromSpread,
            incomingSpread = toSpread,
            direction = dir,
            transition = transition,
        )
        pendingInitialProgress = 0f
        pendingTargetProgress = 1f
        pendingInitialVelocity = carriedVelocity.coerceIn(0f, MAX_CARRIED_VELOCITY)
        pendingNeedsSnap = true
        generation++
    }

    private fun retargetActiveTransition(
        active: ActivePageTransition,
        targetSpread: ReaderSpread,
        transition: ReaderPageTransition,
        isRtl: Boolean,
    ) {
        if (targetSpread == active.incomingSpread) {
            if (pendingTargetProgress != 1f || active.transition != transition) {
                currentActive = active.copy(transition = transition)
                pendingInitialProgress = currentProgress()
                pendingTargetProgress = 1f
                pendingInitialVelocity = progressAnimatable.velocity
                pendingNeedsSnap = false
                generation++
            }
            return
        }
        if (targetSpread == active.outgoingSpread) {
            if (pendingTargetProgress != 0f || active.transition != transition) {
                currentActive = active.copy(transition = transition)
                pendingInitialProgress = currentProgress()
                pendingTargetProgress = 0f
                pendingInitialVelocity = progressAnimatable.velocity
                pendingNeedsSnap = false
                generation++
            }
            return
        }
        val progress = currentProgress()
        val fromSpread = if (progress >= 0.5f) active.incomingSpread else active.outgoingSpread
        val fromIndex = fromSpread.pageIndices.firstOrNull() ?: 0
        val toIndex = targetSpread.pageIndices.firstOrNull() ?: 0
        val newDir = calculateSlideDirection(fromIndex, toIndex, isRtl)
        val rawVelocity = progressAnimatable.velocity
        val alignedVelocity = if (newDir == active.direction) rawVelocity else -rawVelocity
        startNewTransition(fromSpread, targetSpread, transition, isRtl, alignedVelocity)
    }
}
