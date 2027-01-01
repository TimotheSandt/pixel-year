package fr.timothesandt.pixelyear.photo

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Des vidéos minuscules, faites à la main : de vraies boîtes, de fausses images. */
class Mp4CleanerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val place = "+48.8584+002.2945/"
    private val image = ByteArray(40) { (it + 1).toByte() }
    private val gps = "GPS:$place".toByteArray()

    private fun ints(vararg values: Int) = ByteBuffer.allocate(values.size * 4).apply { values.forEach { putInt(it) } }.array()
    private fun box(type: String, vararg content: ByteArray): ByteArray {
        val body = content.fold(ByteArray(0)) { a, b -> a + b }
        return ints(body.size + 8) + type.toByteArray(Charsets.ISO_8859_1) + body
    }

    /** Une piste d'un seul paquet, rangé à [offset]. */
    private fun track(kind: String, offset: Int, size: Int, vararg extra: ByteArray) = box(
        "trak", box("tkhd", ByteArray(84) { 7 }), *extra,
        box(
            "mdia", box("mdhd", ByteArray(24)), box("hdlr", ints(0, 0), kind.toByteArray(), ByteArray(13)),
            box(
                "minf",
                box(
                    "stbl", box("stsd", ints(0, 0)), box("stsc", ints(0, 1, 1, 1, 1)),
                    box("stsz", ints(0, 0, 1, size)), box("stco", ints(0, 1, offset)),
                ),
            ),
        ),
    )

    private val start = box("ftyp", "isom".toByteArray(), ints(0))
    private val data = box("mdat", image, gps, image)
    private val imageAt = start.size + 8

    private fun movie(vararg extra: ByteArray) = box(
        "moov", box("mvhd", ByteArray(100) { 3 }),
        track("vide", imageAt, image.size, box("meta", place.toByteArray())), *extra,
    )

    private fun clean(bytes: ByteArray): ByteArray? {
        val file = folder.newFile().apply { writeBytes(bytes) }
        RandomAccessFile(file, "rw").use { Mp4Cleaner.clean(it.channel, Mp4Cleaner.plan(it.channel) ?: return null) }
        return file.readBytes()
    }

    private fun ByteArray.holds(text: String) = toString(Charsets.ISO_8859_1).contains(text)

    @Test
    fun `la position disparait partout, l'image et la taille ne bougent pas`() {
        val source = start + data + movie(
            track("meta", imageAt + image.size, gps.size),
            box("udta", box("\u00a9xyz", ints(0x001215c7), place.toByteArray())),
            box("meta", "com.apple.quicktime.location.ISO6709$place".toByteArray()),
        ) + box("uuid", ByteArray(16), "<x:xmpmeta>$place".toByteArray()) + "SEFH$place".toByteArray()
        assertTrue(source.holds(place))
        val cleaned = clean(source)!!
        assertEquals(source.size, cleaned.size)
        assertFalse(cleaned.holds(place) || cleaned.holds("GPS") || cleaned.holds("xmpmeta"))
        assertArrayEquals(image, cleaned.copyOfRange(imageAt, imageAt + image.size))
        val second = imageAt + image.size + gps.size
        assertArrayEquals("seules les données du trajet sont vidées", image, cleaned.copyOfRange(second, second + image.size))
        assertTrue("sens et durée gardés", cleaned.holds(String(ByteArray(84) { 7 })) && cleaned.holds(String(ByteArray(100) { 3 })))
        assertArrayEquals("déjà propre : plus rien ne change", cleaned, clean(cleaned))
    }

    @Test
    fun `sans information en trop, le fichier est garde tel quel`() {
        val source = start + data + box("moov", box("mvhd", ByteArray(100)), track("vide", imageAt, image.size), track("soun", imageAt, 4))
        assertArrayEquals(source, clean(source))
    }

    @Test
    fun `les grandes boites et la derniere sans taille sont comprises`() {
        val large = ints(1) + "mdat".toByteArray() + ints(0, 16 + image.size) + image
        val source = start + large + movie(box("udta", place.toByteArray()))
        assertFalse(clean(source)!!.holds(place))
        val open = start + movie(box("udta", place.toByteArray())) + ints(0) + "mdat".toByteArray() + image
        assertFalse(clean(open)!!.holds(place))
    }

    @Test
    fun `ce qu'on ne comprend pas n'est jamais annonce propre`() {
        val moov = movie()
        val unknown = mapOf(
            "pas une vidéo" to "bonjour, ceci est un texte".toByteArray(),
            "webm" to byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(60),
            "vide" to ByteArray(0),
            "coupée" to (start + data + moov).let { it.copyOf(it.size - 10) },
            "en-têtes compressés" to start + data + box("moov", box("cmov", ByteArray(8))),
            "sans images" to start + moov,
            "piste mal rangée" to start + data + movie(track("meta", 1_000_000, gps.size)),
            "morceaux avec un trajet" to start + movie(track("meta", imageAt, 4)) + box("moof", box("traf", box("tfhd", ints(0)))) + data,
        )
        unknown.forEach { (name, bytes) -> assertNull(name, clean(bytes)) }
        assertNotNull("en morceaux, sans trajet", clean(start + movie() + box("moof", box("traf", box("uuid", place.toByteArray()))) + data))
    }

    @Test
    fun `chaque paquet d'un trajet est vide, quelle que soit sa taille`() {
        val secrets = List(5) { "gps$it".repeat(it + 1) }
        val body = image + secrets.fold(ByteArray(0)) { a, b -> a + b.toByteArray() + image }
        val offsets = mutableListOf<Int>()
        var at = imageAt + image.size
        secrets.forEach { offsets += at; at += it.length + image.size }
        // Deux échantillons dans le premier paquet, un dans les suivants.
        val sizes = intArrayOf(2, 2) + secrets.drop(1).map { it.length }
        val path = box(
            "trak", box("tkhd", ByteArray(84)),
            box(
                "mdia", box("hdlr", ints(0, 0), "camm".toByteArray()),
                box(
                    "minf",
                    box(
                        "stbl", box("stsc", ints(0, 2, 1, 2, 1, 2, 1, 1)), box("stsz", ints(0, 0, sizes.size, *sizes)),
                        box("co64", ints(0, offsets.size, *offsets.flatMap { listOf(0, it) }.toIntArray())),
                    ),
                ),
            ),
        )
        val cleaned = clean(start + box("mdat", body) + movie(path))!!
        secrets.forEach { assertFalse(it, cleaned.holds(it)) }
        assertEquals("les images autour restent", 6, offsets.count { o -> cleaned.copyOfRange(o - image.size, o).contentEquals(image) } + 1)
    }
}
