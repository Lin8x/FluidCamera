package io.github.lin8x.fluidcamera

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * The camera screen's lifecycle, except that pausing and stopping wait (up to 8 s) while a photo is still being
 * taken, so leaving the app right after the shutter (or the screen turning off) doesn't cut off a Night shot.
 */
class HoldingLifecycle(source: LifecycleOwner, private val busy: () -> Boolean) : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Lifecycle.Event>()

    init {
        source.lifecycle.addObserver(LifecycleEventObserver { _, e -> queue.addLast(e); drain(SystemClock.elapsedRealtime() + 8000) })
    }

    private fun drain(until: Long) {
        main.removeCallbacksAndMessages(null)
        while (queue.isNotEmpty()) {
            val e = queue.first()
            val holds = (e == Lifecycle.Event.ON_PAUSE || e == Lifecycle.Event.ON_STOP) && busy() && SystemClock.elapsedRealtime() < until
            if (holds) { main.postDelayed({ drain(until) }, 50); return }
            queue.removeFirst()
            registry.handleLifecycleEvent(e)
        }
    }
}
