package io.github.lin8x.fluidcamera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomTest {
    @Test fun dialRoundTrips() {
        for (z in listOf(0.5f, 0.7f, 1f, 2f, 5f, 13.4f, 77f, 200f)) {
            val t = Zoom.toDial(z, 0.5f, 200f)
            assertEquals(z, Zoom.fromDial(t, 0.5f, 200f), z * 0.001f)
        }
    }

    @Test fun dialIsLogarithmic() {
        // Every doubling takes the same distance on the dial.
        val a = Zoom.toDial(1f, 0.5f, 200f) - Zoom.toDial(0.5f, 0.5f, 200f)
        val b = Zoom.toDial(100f, 0.5f, 200f) - Zoom.toDial(50f, 0.5f, 200f)
        assertEquals(a, b, 1e-5f)
        assertEquals(0f, Zoom.toDial(0.1f, 0.5f, 200f))
        assertEquals(1f, Zoom.toDial(999f, 0.5f, 200f))
    }

    @Test fun stops() {
        assertEquals(listOf(0.5f, 1f, 2f, 5f), Zoom.stops(0.5f, front = false))
        assertEquals(listOf(0.6f, 1f, 2f, 5f), Zoom.stops(0.6f, front = false))
        assertEquals(listOf(1f, 2f, 5f), Zoom.stops(1f, front = false))
        assertEquals(listOf(1f, 2f), Zoom.stops(1f, front = true))
    }

    @Test fun snapsOnlyNearAStop() {
        val s = Zoom.stops(0.5f, false)
        assertEquals(2f, Zoom.snap(2.04f, s))
        assertEquals(2.2f, Zoom.snap(2.2f, s))
        assertEquals(1f, Zoom.snap(0.985f, s))
    }

    @Test fun labels() {
        assertEquals(".5×", Zoom.label(0.5f))
        assertEquals("1×", Zoom.label(1f))
        assertEquals("1.4×", Zoom.label(1.43f))
        assertEquals("12×", Zoom.label(12.2f))
        assertEquals("200×", Zoom.label(200f))
        assertEquals("2", Zoom.label(2f, withX = false))
    }

    @Test fun splitPastTheCamera() {
        assertEquals(4f to 1f, Zoom.split(4f, 10f))
        val (cam, crop) = Zoom.split(200f, 10f)
        assertEquals(10f, cam); assertEquals(20f, crop)
    }

    @Test fun videoStopsAtTheCamerasMaximum() {
        assertEquals(8f, Zoom.dialMax(8f, video = true))
        assertEquals(200f, Zoom.dialMax(8f, video = false))
        assertTrue(Zoom.notch(0.5f) > Zoom.notch(0.49f) || Zoom.notch(0.5f) == Zoom.notch(0.49f))
    }
}
