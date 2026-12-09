package io.github.lin8x.fluidcamera.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

const val PACKAGE = "io.github.lin8x.fluidcamera"

/** Grants what the camera needs, so no permission dialog gets in the way of measuring. */
fun MacrobenchmarkScope.grant() {
    for (p in listOf("CAMERA", "RECORD_AUDIO", "POST_NOTIFICATIONS")) device.executeShellCommand("pm grant $PACKAGE android.permission.$p")
}

fun MacrobenchmarkScope.waitForCamera() {
    device.wait(Until.hasObject(By.desc("Take photo")), 5_000)
}

/** The things people do first: zoom with the dial, switch to video and back, open settings. */
fun MacrobenchmarkScope.everydayJourney() {
    waitForCamera()
    device.findObject(By.desc("Zoom 2×"))?.click()
    device.waitForIdle()
    device.findObject(By.desc("Zoom 1×"))?.let { z ->
        val b = z.visibleBounds
        device.swipe(b.right + 200, b.centerY(), b.left - 200, b.centerY(), 40)
        device.waitForIdle()
        device.swipe(b.left - 200, b.centerY(), b.right + 200, b.centerY(), 40)
    }
    device.findObject(By.text("Video"))?.click()
    device.wait(Until.hasObject(By.desc("Record")), 3_000)
    device.findObject(By.text("Photo"))?.click()
    waitForCamera()
    device.findObject(By.desc("Settings"))?.click()
    device.wait(Until.hasObject(By.text("Privacy")), 3_000)
    device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 1f)
    device.pressBack()
    waitForCamera()
}
