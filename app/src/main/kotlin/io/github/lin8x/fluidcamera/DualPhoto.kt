package io.github.lin8x.fluidcamera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import java.io.File

/** Joins the two photos of a dual-camera shot: [main] full size, [inset] as a rounded window in the top right. */
object DualPhoto {
    fun join(main: File, inset: File) {
        val keep = listOf(ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH).associateWith { ExifInterface(main).getAttribute(it) }
        val a = upright(main)
        val b = upright(inset)
        val out = a.copy(Bitmap.Config.ARGB_8888, true).also { if (it !== a) a.recycle() }
        val c = Canvas(out)
        val w = out.width * 0.3f
        val h = w * b.height / b.width
        val m = out.width * 0.04f
        val r = RectF(out.width - m - w, m, out.width - m, m + h)
        val corner = w * 0.08f
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt(); strokeWidth = out.width * 0.006f }
        c.save()
        c.clipPath(Path().apply { addRoundRect(r, corner, corner, Path.Direction.CW) })
        c.drawBitmap(b, null, r, Paint(Paint.FILTER_BITMAP_FLAG))
        c.restore()
        c.drawRoundRect(r, corner, corner, stroke)
        b.recycle()
        main.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        out.recycle()
        val exif = ExifInterface(main)
        keep.forEach { (k, v) -> if (v != null) exif.setAttribute(k, v) }
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        exif.saveAttributes()
    }

    /** Decodes a JPEG and turns it the right way up (the camera often only writes the rotation into EXIF). */
    private fun upright(f: File): Bitmap {
        val bmp = BitmapFactory.decodeFile(f.path) ?: error("Unreadable photo")
        val deg = ExifInterface(f).rotationDegrees
        if (deg == 0) return bmp
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true).also { if (it !== bmp) bmp.recycle() }
    }
}
