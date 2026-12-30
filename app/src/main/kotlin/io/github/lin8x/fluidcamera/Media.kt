package io.github.lin8x.fluidcamera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Size
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A finished photo or video. [uri] is a MediaStore, document or file URI. */
data class Saved(val uri: Uri, val video: Boolean, val time: Long)

/**
 * Where photos and videos are written, and the clean-up every photo gets before it is saved:
 * no location ever, and (by default) no phone make, model or serial numbers.
 */
object Media {
    const val RELATIVE = "DCIM/FluidCamera"
    private val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

    // SimpleDateFormat isn't thread-safe and names are made on several threads at once (saving, recording).
    @Synchronized
    fun name(video: Boolean, audio: Boolean = false, now: Long = System.currentTimeMillis()): String =
        (if (video) "VID_" else if (audio) "AUD_" else "IMG_") + stamp.format(Date(now)) +
            (if (audio) ".m4a" else if (video) ".mp4" else ".jpg")

    /** FluidCamera's private folder for background captures. Not visible to the gallery or other apps. */
    fun privateDir(context: Context): File = File(context.filesDir, "background").apply { mkdirs() }

    /** The removable SD card's MediaStore volume, if there is one. */
    fun sdVolume(context: Context): String? =
        MediaStore.getExternalVolumeNames(context).firstOrNull { it != MediaStore.VOLUME_EXTERNAL_PRIMARY }

    fun collection(video: Boolean, volume: String = MediaStore.VOLUME_EXTERNAL_PRIMARY): Uri =
        if (video) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume)

    fun mime(name: String, video: Boolean, audio: Boolean) = when {
        audio -> "audio/mp4"; video -> "video/mp4"; name.endsWith(".dng") -> "image/x-adobe-dng"; else -> "image/jpeg"
    }

    fun pendingValues(name: String, video: Boolean, audio: Boolean = false): ContentValues = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime(name, video, audio))
        put(MediaStore.MediaColumns.RELATIVE_PATH, if (audio) "Recordings/FluidCamera" else RELATIVE)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }

    /** A new, empty destination for a finished file. Returns null if the place isn't available (no SD card, no folder). */
    fun create(context: Context, saveTo: SaveTo, folderUri: String, name: String, video: Boolean, audio: Boolean = false): Uri? {
        val cr = context.contentResolver
        return when (saveTo) {
            SaveTo.PRIVATE -> Uri.fromFile(File(privateDir(context), name))
            SaveTo.GALLERY -> cr.insert(
                if (audio) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else collection(video),
                pendingValues(name, video, audio))
            SaveTo.SD_CARD -> sdVolume(context)?.let { vol ->
                cr.insert(if (audio) MediaStore.Audio.Media.getContentUri(vol) else collection(video, vol), pendingValues(name, video, audio))
            }
            SaveTo.FOLDER -> folderUri.takeIf { it.isNotEmpty() }?.let { tree ->
                val dir = DocumentFile.fromTreeUri(context, Uri.parse(tree)) ?: return null
                if (!dir.canWrite()) return null
                dir.createFile(mime(name, video, audio), name.substringBeforeLast('.'))?.uri
            }
        }
    }

    /** Marks a MediaStore item as finished, so the gallery shows it. Other URIs need nothing. */
    fun publish(context: Context, uri: Uri) {
        if (uri.authority != MediaStore.AUTHORITY) return
        context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }

    /** Removes a destination that never got its file (a failed capture). */
    fun discard(context: Context, uri: Uri) {
        runCatching {
            when (uri.scheme) {
                "file" -> File(uri.path!!).delete()
                else -> if (uri.authority == MediaStore.AUTHORITY) context.contentResolver.delete(uri, null, null)
                        else DocumentFile.fromSingleUri(context, uri)?.delete()
            }
        }
    }

    fun openFd(context: Context, uri: Uri): ParcelFileDescriptor? =
        if (uri.scheme == "file") ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)
        else context.contentResolver.openFileDescriptor(uri, "rwt")

    /**
     * Cleans up a JPEG that the camera just wrote to [file]: removes location and (if [stripDevice]) the phone's
     * make, model and serial numbers, and crops the centre by [crop] for zoom past the camera's own maximum.
     */
    fun finishPhoto(file: File, stripDevice: Boolean, crop: Float, lowRam: Boolean) {
        if (crop > 1.001f) cropCentre(file, crop, if (lowRam) 3_000_000 else 12_000_000)
        val exif = ExifInterface(file)
        for (tag in GPS_TAGS) exif.setAttribute(tag, null)
        if (stripDevice) for (tag in DEVICE_TAGS) exif.setAttribute(tag, null)
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "FluidCamera")
        exif.saveAttributes()
    }

    /** Crops the centre 1/[factor] of the photo and scales it back up to at most [maxPixels], keeping its EXIF. */
    private fun cropCentre(file: File, factor: Float, maxPixels: Int) {
        val old = ExifInterface(file)
        val keep = KEEP_TAGS.associateWith { old.getAttribute(it) }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val w = bounds.outWidth; val h = bounds.outHeight
        if (w <= 0 || h <= 0) return
        val cw = (w / factor).toInt().coerceAtLeast(2); val ch = (h / factor).toInt().coerceAtLeast(2)
        val region = Rect((w - cw) / 2, (h - ch) / 2, (w + cw) / 2, (h + ch) / 2)
        val decoder = (if (android.os.Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(file.path)
                       else @Suppress("DEPRECATION") BitmapRegionDecoder.newInstance(file.path, false)) ?: return
        val part = try { decoder.decodeRegion(region, BitmapFactory.Options()) } finally { decoder.recycle() } ?: return
        val scale = kotlin.math.sqrt(minOf(w.toLong() * h, maxPixels.toLong()).toDouble() / (cw.toLong() * ch)).coerceAtLeast(1.0)
        val out = if (scale > 1.01) Bitmap.createScaledBitmap(part, (cw * scale).toInt(), (ch * scale).toInt(), true).also { if (it !== part) part.recycle() } else part
        file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        out.recycle()
        val exif = ExifInterface(file)
        keep.forEach { (k, v) -> if (v != null) exif.setAttribute(k, v) }
        exif.saveAttributes()
    }

    /** Copies a finished file into its destination and deletes the temporary file. */
    fun copyInto(context: Context, from: File, to: Uri) {
        if (to.scheme == "file") { from.copyTo(File(to.path!!), overwrite = true); from.delete(); return }
        context.contentResolver.openOutputStream(to, "wt")!!.use { out -> from.inputStream().use { it.copyTo(out) } }
        from.delete()
    }

    /** Moves a private background capture into the phone's gallery (DCIM/FluidCamera). */
    fun moveToGallery(context: Context, file: File): Uri? {
        val video = file.extension == "mp4"; val audio = file.extension == "m4a"
        val uri = create(context, SaveTo.GALLERY, "", file.name, video, audio) ?: return null
        return try {
            copyInto(context, file, uri)
            publish(context, uri)
            uri
        } catch (e: Exception) {
            discard(context, uri)
            null
        }
    }

    fun mime(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.').lowercase()) ?: "application/octet-stream"

    /** A small preview of a photo or video, or null. */
    fun thumbnail(context: Context, uri: Uri, px: Int): Bitmap? = runCatching {
        if (uri.scheme == "file") {
            val f = File(uri.path!!)
            if (f.extension == "jpg") android.media.ThumbnailUtils.createImageThumbnail(f, Size(px, px), null)
            else if (f.extension == "mp4") android.media.ThumbnailUtils.createVideoThumbnail(f, Size(px, px), null)
            else null
        } else context.contentResolver.loadThumbnail(uri, Size(px, px), null)
    }.getOrNull()

    /**
     * Free space where captures go, counting what Android can free up on its own (cached files), like the system's
     * storage settings do. Returns Long.MAX_VALUE if it can't tell, so an unknown never stops a recording.
     */
    fun freeBytes(context: Context, saveTo: SaveTo): Long = runCatching {
        val sm = context.getSystemService(android.os.storage.StorageManager::class.java)
        val dir = when (saveTo) {
            SaveTo.SD_CARD -> context.getExternalFilesDirs(null).getOrNull(1) ?: context.filesDir
            else -> context.filesDir // the phone's main storage, where the gallery also lives
        }
        val raw = dir.usableSpace
        val allocatable = runCatching { sm.getAllocatableBytes(sm.getUuidForPath(dir)) }.getOrDefault(0L)
        maxOf(raw, allocatable).takeIf { it > 0 } ?: Long.MAX_VALUE
    }.getOrDefault(Long.MAX_VALUE)

    val GPS_TAGS = listOf(
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_DEST_BEARING, ExifInterface.TAG_GPS_TRACK,
        ExifInterface.TAG_GPS_AREA_INFORMATION, ExifInterface.TAG_GPS_H_POSITIONING_ERROR, ExifInterface.TAG_GPS_VERSION_ID,
    )
    val DEVICE_TAGS = listOf(
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_BODY_SERIAL_NUMBER,
        ExifInterface.TAG_CAMERA_OWNER_NAME, ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_LENS_SERIAL_NUMBER, ExifInterface.TAG_IMAGE_UNIQUE_ID, ExifInterface.TAG_MAKER_NOTE,
        ExifInterface.TAG_XMP, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_USER_COMMENT,
    )
    private val KEEP_TAGS = listOf(
        ExifInterface.TAG_ORIENTATION, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
    )
}
