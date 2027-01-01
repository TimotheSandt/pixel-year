package fr.timothesandt.pixelyear.photo

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.graphics.createBitmap
import fr.timothesandt.pixelyear.domain.Place
import java.io.File
import java.nio.ByteBuffer

/** De fausses vidéos, mais de vraies boîtes MP4 : Robolectric ne sait pas lire une vraie vidéo. */
object FakeVideos : VideoReader {
    const val PLACE = "+48.8584+002.2945/"
    const val LENGTH = 12_000L

    override fun duration(file: File): Long? = LENGTH.takeIf { file.readText(Charsets.ISO_8859_1).contains("IMAGES") }
    override fun fields(file: File): Map<String, String?> = if (duration(file) == null) emptyMap() else mapOf(
        "Width" to "1920", "Height" to "1080", "Rotation" to "90", "Duration" to "$LENGTH", "VideoCodec" to "H.265", "FrameRate" to "29.97",
        "VideoDate" to "20260916T123000.000Z", "Latitude" to "48.8584", "Longitude" to "2.2945",
    )
    override fun place(context: Context, address: Uri): Place? = Place(48.8584, 2.2945)
    override fun poster(file: File, side: Int): Bitmap? = createBitmap(32, 18).takeIf { duration(file) != null }
    override fun poster(context: Context, address: Uri, side: Int): Bitmap = createBitmap(32, 18)

    private fun box(type: String, vararg content: ByteArray): ByteArray {
        val body = content.fold(ByteArray(0)) { a, b -> a + b }
        return ByteBuffer.allocate(8).putInt(body.size + 8).put(type.toByteArray()).array() + body
    }

    /** Une vidéo qui dit où elle a été prise. */
    fun mp4(size: Int = 1_000): ByteArray {
        val stbl = box("stbl", box("stsd", ByteArray(8)))
        val track = box("trak", box("tkhd", ByteArray(84)), box("mdia", box("hdlr", ByteArray(8), "vide".toByteArray()), box("minf", stbl)))
        return box("ftyp", "isom".toByteArray(), ByteArray(4)) + box("mdat", "IMAGES".toByteArray(), ByteArray(size)) +
            box("moov", box("mvhd", ByteArray(100)), track, box("udta", PLACE.toByteArray()))
    }

    /** Lisible, mais dans un format dont on ne sait pas retirer la position. */
    fun webm() = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + "IMAGES $PLACE".toByteArray()
}
