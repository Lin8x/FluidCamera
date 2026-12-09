package io.github.lin8x.fluidcamera

import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTest {
    @Test fun names() {
        assertTrue(Media.name(video = false, now = 0).matches(Regex("IMG_\\d{8}_\\d{6}_\\d{3}\\.jpg")))
        assertTrue(Media.name(video = true, now = 0).endsWith(".mp4"))
        assertTrue(Media.name(video = false, audio = true, now = 0).let { it.startsWith("AUD_") && it.endsWith(".m4a") })
    }

    @Test fun stripsEveryLocationAndDeviceTag() {
        // The lists must cover GPS and the phone's identity; checked here so they can't shrink by accident.
        assertTrue(Media.GPS_TAGS.size >= 15)
        for (t in listOf("Make", "Model", "BodySerialNumber", "LensSerialNumber", "MakerNote", "ImageUniqueID", "Xmp")) assertTrue(t, Media.DEVICE_TAGS.contains(t))
        for (t in listOf("GPSLatitude", "GPSLongitude", "GPSAltitude", "GPSTimeStamp")) assertTrue(t, Media.GPS_TAGS.contains(t))
    }
}
