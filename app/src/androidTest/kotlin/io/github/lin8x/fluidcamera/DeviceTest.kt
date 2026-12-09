package io.github.lin8x.fluidcamera

import android.widget.FrameLayout
import android.widget.TextView
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    /** The widget's RemoteViews inflate (RemoteViews only allows some views) and show the saved defaults. */
    @Test fun widgetRenders() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = CaptureWidget.build(ctx).apply(ctx, FrameLayout(ctx))
            assertNotNull(view)
            val q2 = view.findViewById<TextView>(R.id.w_video_q2).text.toString()
            assertEquals(Surfaces.qualityLabel(ctx, Prefs.get(ctx).bg(BgKind.VIDEO).quality), q2)
        }
    }

    /** Location and phone details are removed, the rest of the EXIF stays. */
    @Test fun photoMetadataIsCleaned() {
        val f = File(ctx.cacheDir, "exif-test.jpg")
        val bmp = android.graphics.Bitmap.createBitmap(64, 48, android.graphics.Bitmap.Config.ARGB_8888)
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(f).apply {
            setAttribute(ExifInterface.TAG_MAKE, "Acme"); setAttribute(ExifInterface.TAG_MODEL, "Phone 9")
            setAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER, "SN123"); setLatLong(52.1, 4.3)
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:12:09 10:00:00"); setAttribute(ExifInterface.TAG_ORIENTATION, "6")
            saveAttributes()
        }
        Media.finishPhoto(f, stripDevice = true, crop = 1f, lowRam = false)
        ExifInterface(f).apply {
            assertNull(getAttribute(ExifInterface.TAG_MAKE)); assertNull(getAttribute(ExifInterface.TAG_MODEL))
            assertNull(getAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER)); assertNull(latLong)
            assertEquals("2026:12:09 10:00:00", getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
            assertEquals("6", getAttribute(ExifInterface.TAG_ORIENTATION))
        }
        // Zoom past the camera crops the centre and keeps the size class and orientation.
        Media.finishPhoto(f, stripDevice = true, crop = 4f, lowRam = false)
        ExifInterface(f).apply { assertEquals("6", getAttribute(ExifInterface.TAG_ORIENTATION)); assertNull(latLong) }
        f.delete()
    }
}
