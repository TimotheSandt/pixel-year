package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class MediaInfoTest {
    private fun info(vararg fields: Pair<String, String?>) = MediaInfo.of(mapOf(*fields))

    @Test
    fun `l'essentiel d'une photo, avec les nombres en fractions ou en decimales`() {
        val info = info(
            "Make" to "Google", "Model" to "Pixel 8", "FNumber" to "18/10", "ExposureTime" to "0.01", "PhotographicSensitivity" to "50",
            "FocalLength" to "6900/1000", "FocalLengthIn35mmFilm" to "24", "DateTimeOriginal" to "2026:12:28 14:00:05", "OffsetTimeOriginal" to "-05:00",
            "Width" to "4000", "Height" to "3000", "Orientation" to "6", "Latitude" to "-33.86", "Longitude" to "151.21", "Altitude" to "12.4",
        )
        assertEquals("f/1,8 · 1/100 s · ISO 50 · 6,9 mm (24 mm en 24×36)", info.exposure)
        assertEquals("Google Pixel 8", info.camera)
        assertEquals("droite, elle est en hauteur", 3000 to 4000, info.dimensions)
        assertEquals(LocalDateTime.of(2026, 12, 28, 14, 0, 5) to ZoneOffset.ofHours(-5), info.takenAt)
        assertEquals("33,86000° S, 151,21000° E", info.place?.format())
        assertEquals("marque déjà dans le modèle", "samsung SM-1", info("Make" to "Samsung", "Model" to "samsung SM-1").camera)
    }

    @Test
    fun `video - sens, cadence, debit et date en temps universel`() {
        val info = info(
            "Width" to "1920", "Height" to "1080", "Rotation" to "90", "VideoCodec" to "H.265", "FrameRate" to "29.97", "Bitrate" to "12500000",
            "Hdr" to "HDR HLG", "VideoDate" to "20261228T150000.000Z", "Duration" to "5023",
        )
        assertEquals(1080 to 1920, info.dimensions)
        assertEquals("H.265 · 30 images/s · 12,5 Mbit/s · HDR HLG", info.videoFormat)
        assertEquals(Instant.parse("2026-12-28T15:00:00Z"), info.instant)
        assertEquals(LocalDateTime.of(2026, 12, 28, 10, 0) to null, info.shownDate(ZoneOffset.ofHours(-5)))
        assertNull("1904 veut dire sans date", info("VideoDate" to "19040101T000000.000Z").instant)
    }

    @Test
    fun `une valeur absurde n'invente rien et ne fait rien planter`() {
        val info = info(
            "FNumber" to "1/0", "ExposureTime" to "-3", "PhotographicSensitivity" to "beaucoup", "FocalLength" to "NaN", "DateTimeOriginal" to "0000:00:00 00:00:00",
            "Width" to "99999999999", "Height" to "0", "Latitude" to "512", "Longitude" to "3", "FrameRate" to "", "Make" to "  ", "VideoDate" to "hier",
        )
        assertNull(info.exposure)
        assertNull(info.takenAt)
        assertNull(info.instant)
        assertNull(info.dimensions)
        assertNull(info.place)
        assertNull(info.videoFormat)
        assertNull(info.camera)
        assertEquals("gardé tel quel dans la liste complète", "beaucoup", info.fields["PhotographicSensitivity"])
        assertEquals("un décalage faux ne perd pas la date", null, info("DateTimeOriginal" to "2026:12:28 14:00:05", "OffsetTimeOriginal" to "+99:00").takenAt?.second)
    }

    @Test
    fun `un fichier piege ne remplit pas la base`() {
        val huge = MediaInfo.of((1..5_000).associate { "Champ$it" to "x".repeat(50_000) })
        assertTrue(huge.fields.entries.sumOf { it.key.length + it.value.length } <= 24_000)
        assertEquals("ligne 1\nligne 2", info("UserComment" to "ligne\u0000 1\nligne 2\u0007").fields["UserComment"])
    }

    @Test
    fun `lieu d'une video`() {
        assertEquals(Place(48.8584, 2.2945), Place.ofIso6709("+48.8584+002.2945/"))
        assertEquals(Place(-33.5, -70.25, 520.0), Place.ofIso6709("-33.5-070.25+520/"))
        assertNull(Place.ofIso6709("+98.0+002.0/"))
        assertNull(Place.ofIso6709("ici"))
    }
}
