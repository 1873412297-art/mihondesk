package mihon.desktop.navigation

import androidx.compose.runtime.compositionLocalOf

/**
 * False inside a kept-alive page that is composed but not on screen. Page-scoped side effects
 * (back handlers, on-enter refreshes) read it so a hidden page never reacts to input.
 */
val LocalShellPageActive = compositionLocalOf { true }
