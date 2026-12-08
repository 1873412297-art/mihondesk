package mihon.desktop.window

/**
 * Tracks the main window's last valid floating bounds and current persisted placement without
 * letting minimized, tray-hidden, maximized, or reader fullscreen/borderless geometry corrupt
 * the user's manually resized window dimensions.
 */
class WindowPlacementTracker(
    initialPlacement: WindowPlacement,
    initialLayout: DisplayLayout,
) {
    private val initialSanitized = initialLayout.sanitize(initialPlacement)

    @Volatile
    var lastNormalBounds: WindowPlacement = initialSanitized.normalBounds()
        private set

    @Volatile
    var currentPlacement: WindowPlacement = initialSanitized
        private set

    @Synchronized
    fun record(
        bounds: WindowPlacement,
        isVisible: Boolean,
        isIconified: Boolean,
        inTransientMode: Boolean,
        layout: DisplayLayout,
    ): WindowPlacement? {
        if (!isVisible || isIconified || inTransientMode) return null
        if (bounds.width <= 0 || bounds.height <= 0) return null
        val next = if (bounds.maximized) {
            lastNormalBounds.copy(maximized = true)
        } else {
            val sanitized = layout.sanitize(bounds.normalBounds())
            lastNormalBounds = sanitized
            sanitized
        }
        if (next == currentPlacement) return null
        currentPlacement = next
        return next
    }
}
