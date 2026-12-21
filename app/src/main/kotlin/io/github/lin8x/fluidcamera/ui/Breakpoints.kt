package io.github.lin8x.fluidcamera.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The window sizes every screen switches layout at, named once. Layouts follow the window's own width and height
 * (phone upright, phone sideways, split screen, foldable, tablet), never the kind of device.
 */
object Breakpoints {
    /** Width classes. */
    val MEDIUM: Dp = 600.dp
    val EXPANDED: Dp = 840.dp
    val VERY_WIDE: Dp = 1200.dp
    /** Height classes. */
    val SHORT: Dp = 480.dp
    val VERY_SHORT: Dp = 360.dp
    /** Settings, sheets and dialogs stop growing here, so lines stay readable on big screens. */
    val READABLE: Dp = 760.dp

    /** The camera's side-by-side layout: wider than tall (a sideways phone, a tablet, a wide window). */
    fun sideways(width: Dp, height: Dp) = width > height * 1.15f
}
