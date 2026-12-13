package mihon.desktop.navigation

import androidx.compose.runtime.compositionLocalOf

/**
 * False inside a kept-alive page that is composed but not on screen. Page-scoped side effects
 * (back handlers, on-enter refreshes) read it so a hidden page never reacts to input.
 */
val LocalShellPageActive = compositionLocalOf { true }

/**
 * True while a hidden kept-alive page is being pre-mounted and drawn once at idle (startup warmup).
 * The page is still inactive ([LocalShellPageActive] is false); a page may use this to load the
 * data its first visit would show, so the warm draw covers the real content.
 */
val LocalShellPageWarming = compositionLocalOf { false }
