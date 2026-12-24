package io.github.lin8x.fluidcamera.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.max
import kotlin.math.min

/**
 * A picture you can zoom into: pinch (up to 8×), drag to look around while zoomed, double-tap to zoom in on that
 * spot and double-tap again to fit. At fit, one-finger swipes pass through (to page between photos). When you zoom
 * in, [sharper] is asked once for a higher-resolution copy, so details stay crisp.
 */
@Composable
fun ZoomableImage(bitmap: Bitmap, modifier: Modifier = Modifier, sharper: (suspend () -> Bitmap?)? = null, onZoomed: (Boolean) -> Unit = {}) {
    var shown by remember(bitmap) { mutableStateOf(bitmap) }
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var wantSharp by remember(bitmap) { mutableStateOf(false) }
    LaunchedEffect(wantSharp) { if (wantSharp && sharper != null) sharper()?.let { shown = it } }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val boxW = with(density) { maxWidth.toPx() }; val boxH = with(density) { maxHeight.toPx() }
        // The picture's size on screen at fit.
        val fit = min(boxW / bitmap.width, boxH / bitmap.height)
        val dw = bitmap.width * fit; val dh = bitmap.height * fit
        fun clamp(o: Offset, s: Float): Offset {
            val mx = max(0f, (dw * s - boxW) / 2); val my = max(0f, (dh * s - boxH) / 2)
            return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
        }
        fun set(s: Float, o: Offset) {
            val ns = s.coerceIn(1f, 8f)
            scale = ns; offset = if (ns <= 1.001f) Offset.Zero else clamp(o, ns)
            onZoomed(ns > 1.01f)
            if (ns > 1.6f) wantSharp = true
        }
        val center = Offset(boxW / 2, boxH / 2)
        Image(shown.asImageBitmap(), null, Modifier.fillMaxSize()
            .pointerInput(bitmap) {
                detectTapGestures(onDoubleTap = { p ->
                    if (scale > 1.01f) set(1f, Offset.Zero)
                    else { val s = 2.5f; set(s, (center - p) * (s - 1)) } // zoom in on the tapped spot
                })
            }
            .pointerInput(bitmap) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val ev = awaitPointerEvent()
                        val pinching = ev.changes.count { it.pressed } >= 2
                        // One finger at fit: leave it for the pager. Two fingers, or any drag while zoomed: ours.
                        if (pinching || scale > 1.01f) {
                            val z = ev.calculateZoom(); val pan = ev.calculatePan(); val c = ev.calculateCentroid()
                            val ns = (scale * z).coerceIn(1f, 8f)
                            val k = ns / scale
                            // Keep the point under the fingers in place while zooming, then follow the pan.
                            val o = (c - center) * (1 - k) + offset * k + pan
                            set(ns, o)
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
            contentScale = ContentScale.Fit)
    }
}
