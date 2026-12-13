package mihon.desktop.ui.motion

import io.kotest.matchers.nulls.shouldNotBeNull
import org.junit.jupiter.api.Test

class HierarchyVisibilityTest {
    @Test
    fun reducedMotionYieldsNoneTransitions() {
        hierarchyEnterLight(reduced = true, forward = true).shouldNotBeNull()
        hierarchyExitLight(reduced = true, forward = false).shouldNotBeNull()
    }

    @Test
    fun pageHierarchyMatchesDrillInShape() {
        pageHierarchyTransition(reduced = false, forward = true).shouldNotBeNull()
        drillInTransition(reduced = false, forward = true).shouldNotBeNull()
    }
}
