package io.github.lin8x.fluidcamera

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import kotlin.math.abs

/**
 * The small live preview that floats over other apps while background capture runs. Drag it anywhere,
 * tap it to open FluidCamera, or close it (capture keeps going). Needs "Display over other apps".
 */
class FloatingPreview(private val context: Context, size: Overlay, video: Boolean) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    // Always tiny: small enough to stay out of the way, big enough to see what the camera sees.
    private val w = (72 * density).toInt()
    private val h = if (video) w * 16 / 9 else w * 4 / 3
    private val preview = PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FILL_CENTER
    }
    private val root = FrameLayout(context)
    private val params = WindowManager.LayoutParams(w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
        x = context.resources.displayMetrics.widthPixels - w - (16 * density).toInt()
        y = (96 * density).toInt()
    }
    private var shown = false

    val surfaceProvider: Preview.SurfaceProvider get() = preview.surfaceProvider

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (shown) return
        root.clipToOutline = true
        root.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, 14 * density)
        }
        root.addView(preview, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val close = ImageButton(context).apply {
            setImageResource(R.drawable.ic_close_small)
            background = null
            contentDescription = context.getString(R.string.close_preview)
            setOnClickListener { hideKeepingSurface() }
        }
        val cs = (28 * density).toInt()
        root.addView(close, FrameLayout.LayoutParams(cs, cs, Gravity.TOP or Gravity.END))
        root.contentDescription = context.getString(R.string.floating_preview)
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        root.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) + abs(dy) > 8 * density) moved = true
                    if (moved) { params.x = startX + dx.toInt(); params.y = startY + dy.toInt(); runCatching { wm.updateViewLayout(root, params) } }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) context.startActivity(Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    true
                }
                else -> false
            }
        }
        wm.addView(root, params)
        shown = true
    }

    /**
     * Close keeps the preview's surface alive at 1 pixel, invisible and untouchable, so the camera session
     * (and the recording) is never interrupted.
     */
    private fun hideKeepingSurface() {
        params.width = 1; params.height = 1; params.alpha = 0f
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(root, params) }
    }

    /** Shows or hides the preview while capture runs (the widget's Preview button), without touching the camera. */
    fun setVisible(visible: Boolean) {
        if (!shown) return
        if (!visible) { hideKeepingSurface(); return }
        params.width = w; params.height = h; params.alpha = 1f
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        runCatching { wm.updateViewLayout(root, params) }
    }

    fun hide() {
        if (!shown) return
        runCatching { wm.removeView(root) }
        shown = false
    }
}
