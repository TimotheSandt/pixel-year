package fr.timothesandt.pixelyear.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import fr.timothesandt.pixelyear.domain.PhotoRules
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Lecture et réduction des images. À appeler hors du fil de l'interface. */
object PhotoFiles {
    /** Plus grand côté d'une copie, en pixels : net sur un grand écran, pour moins d'un mégaoctet en général. */
    const val LONGEST = 2048
    private const val QUALITY = 85

    /** Une image droite, réduite à [longest]. Lève [IOException] si ce n'en est pas une. */
    fun read(longest: Int, open: () -> InputStream): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Pas une image")
        val options = BitmapFactory.Options().apply {
            inSampleSize = PhotoRules.sampling(bounds.outWidth, bounds.outHeight, longest)
        }
        val raw = open().use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException("Image illisible")
        val (width, height) = PhotoRules.fit(raw.width, raw.height, longest)
        val matrix = Matrix().apply {
            postScale(width.toFloat() / raw.width, height.toFloat() / raw.height)
            postConcat(orientation(open))
        }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    }

    fun read(context: Context, address: Uri, longest: Int): Bitmap =
        read(longest) { context.contentResolver.openInputStream(address) ?: throw IOException("Pas de flux") }

    fun read(file: File, longest: Int): Bitmap = read(longest) { file.inputStream() }

    /**
     * Écrit une copie de [address] dans [target], avec son lieu et sa date de prise de vue si on peut les lire.
     * Rien d'autre ne passe, pas même l'appareil. L'original n'est que lu.
     */
    fun copy(context: Context, address: Uri, target: File) {
        target.outputStream().use { reduce(context, address, it) }
        keepPlaceAndDate(context, address, target)
    }

    /**
     * La réduction elle-même. Elle sert aussi à reconnaître l'original d'une ancienne copie : la changer, même un
     * peu, rendrait toutes ces recherches douteuses.
     */
    fun reduce(context: Context, address: Uri, output: OutputStream) {
        val image = read(context, address, LONGEST)
        // Un JPEG n'a pas de transparence : sans fond, elle deviendrait noire.
        val opaque = if (!image.hasAlpha()) {
            image
        } else {
            createBitmap(image.width, image.height).also {
                Canvas(it).run {
                    drawColor(Color.WHITE)
                    drawBitmap(image, 0f, 0f, null)
                }
            }
        }
        if (!opaque.compress(Bitmap.CompressFormat.JPEG, QUALITY, output)) throw IOException("Copie impossible")
    }

    private fun keepPlaceAndDate(context: Context, address: Uri, target: File) {
        try {
            val original = openOriginal(context, address).use { ExifInterface(it) }
            val kept = (if (original.hasPlace()) PLACE + DATE else DATE).mapNotNull { tag -> original.getAttribute(tag)?.let { tag to it } }
            if (kept.isEmpty()) return
            ExifInterface(target).run {
                kept.forEach { (tag, value) -> setAttribute(tag, value) }
                saveAttributes()
            }
        } catch (_: IOException) {
            // Format sans ces informations : la photo compte plus qu'elles.
        }
    }

    private val PLACE = listOf(
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
    )
    private val DATE = listOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_ORIGINAL)

    /** Vrai si [file] est une image qu'on saura montrer, sans la charger en entier. */
    fun isImage(file: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    /** Un appareil photo tenu de côté note le sens au lieu de tourner l'image. */
    private fun orientation(open: () -> InputStream): Matrix {
        val matrix = Matrix()
        val value = try {
            open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        } catch (_: IOException) {
            // Certains formats n'ont pas ces informations : l'image est alors déjà droite.
            ExifInterface.ORIENTATION_NORMAL
        }
        when (value) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        }
        return matrix
    }
}

/** Quand Android cache le lieu, il laisse des zéros sans hémisphère : ce n'est pas un endroit. */
internal fun ExifInterface.hasPlace(): Boolean = latLong != null &&
    getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF) in setOf("N", "S") &&
    getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF) in setOf("E", "W")
