package fr.timothesandt.pixelyear.photo

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import fr.timothesandt.pixelyear.domain.MediaInfo
import fr.timothesandt.pixelyear.domain.MediaInfo.Key
import java.io.InputStream
import java.util.Locale

/**
 * Lit tout ce qu'un fichier dit de lui-même. Il vient d'ailleurs : chaque lecture peut échouer sans gêner les autres.
 * À appeler hors du fil de l'interface.
 */
object MediaInfoReader {
    /** D'après l'original à [address], lieu compris si la personne l'accepte. */
    fun photo(context: Context, address: Uri): MediaInfo =
        MediaInfo.of(fileFields(context, address) + imageFields { openOriginal(context, address) })

    /** [fromFile] : ce que la vidéo copiée, identique à l'original, dit d'elle-même. */
    fun video(context: Context, address: Uri, fromFile: Map<String, String?>): MediaInfo =
        MediaInfo.of(fileFields(context, address) + fromFile)

    /** Ce que dit une image, sans rien savoir du fichier d'origine. */
    fun imageFields(open: () -> InputStream): Map<String, String?> = buildMap {
        attempt {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it, null, bounds) }
            put(Key.WIDTH, bounds.outWidth.takeIf { it > 0 }?.toString())
            put(Key.HEIGHT, bounds.outHeight.takeIf { it > 0 }?.toString())
        }
        attempt {
            val exif = open().use { ExifInterface(it) }
            val hidden = !exif.hasPlace()
            if (!hidden) {
                exif.latLong?.let { (latitude, longitude) ->
                    put(Key.LATITUDE, latitude.toString())
                    put(Key.LONGITUDE, longitude.toString())
                }
                exif.getAltitude(Double.NaN).takeIf { it.isFinite() }?.let { put(Key.ALTITUDE, it.toString()) }
            }
            for (tag in TAGS) {
                // Le lieu caché par Android laisse des zéros, qui auraient l'air d'un endroit.
                if (hidden && tag.startsWith("GPSL")) continue
                attempt { put(tag, exif.getAttribute(tag)) }
            }
            // Propre à chaque fabricant et illisible : on dit seulement qu'il y en avait.
            attempt { exif.getAttributeBytes(ExifInterface.TAG_MAKER_NOTE)?.let { put(ExifInterface.TAG_MAKER_NOTE, "${it.size} octets") } }
            attempt { exif.getAttributeBytes(ExifInterface.TAG_XMP)?.let { put(ExifInterface.TAG_XMP, it.decodeToString()) } }
        }
    }

    private fun fileFields(context: Context, address: Uri): Map<String, String?> = buildMap {
        attempt { put(Key.TYPE, context.contentResolver.getType(address)) }
        attempt {
            context.contentResolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) {
                    put(Key.NAME, it.getString(0))
                    put(Key.SIZE, it.getString(1))
                }
            }
        }
        attempt {
            context.contentResolver.query(address, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)?.use {
                if (it.moveToFirst()) put(Key.GALLERY_DATE, it.getString(0))
            }
        }
    }

    /** « video/hevc » se dit H.265. Un format inconnu garde son nom technique. */
    fun codec(mime: String): String = when (mime.lowercase(Locale.ROOT)) {
        "video/avc" -> "H.264"
        "video/hevc" -> "H.265"
        "video/av01" -> "AV1"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/dolby-vision" -> "Dolby Vision"
        "audio/mp4a-latm" -> "AAC"
        "audio/opus" -> "Opus"
        "audio/3gpp", "audio/amr-wb" -> "AMR"
        else -> mime.substringAfter('/')
    }

    private inline fun attempt(read: () -> Unit) {
        try {
            read()
        } catch (_: Exception) {
            // Champ absent, abîmé, ou que ce fournisseur refuse.
        } catch (_: OutOfMemoryError) {
            // Taille annoncée absurde.
        }
    }

    /** Les champs EXIF lisibles. Ceux qui ne sont que des adresses ou des tables dans le fichier n'y sont pas. */
    private val TAGS = listOf(
        "ImageWidth", "ImageLength", "BitsPerSample", "Compression", "PhotometricInterpretation", "Orientation", "SamplesPerPixel",
        "PlanarConfiguration", "YCbCrSubSampling", "YCbCrPositioning", "XResolution", "YResolution", "ResolutionUnit", "RowsPerStrip",
        "WhitePoint", "PrimaryChromaticities", "YCbCrCoefficients", "ReferenceBlackWhite", "DateTime", "ImageDescription", "Make",
        "Model", "Software", "Artist", "Copyright", "ExifVersion", "FlashpixVersion", "ColorSpace", "Gamma", "PixelXDimension",
        "PixelYDimension", "ComponentsConfiguration", "CompressedBitsPerPixel", "UserComment", "RelatedSoundFile", "DateTimeOriginal",
        "DateTimeDigitized", "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized", "SubSecTime", "SubSecTimeOriginal",
        "SubSecTimeDigitized", "ExposureTime", "FNumber", "ExposureProgram", "SpectralSensitivity", "PhotographicSensitivity",
        "SensitivityType", "StandardOutputSensitivity", "RecommendedExposureIndex", "ISOSpeed", "ISOSpeedLatitudeyyy",
        "ISOSpeedLatitudezzz", "ShutterSpeedValue", "ApertureValue", "BrightnessValue", "ExposureBiasValue", "MaxApertureValue",
        "SubjectDistance", "MeteringMode", "LightSource", "Flash", "SubjectArea", "FocalLength", "FlashEnergy", "FocalPlaneXResolution",
        "FocalPlaneYResolution", "FocalPlaneResolutionUnit", "SubjectLocation", "ExposureIndex", "SensingMethod", "FileSource",
        "SceneType", "CustomRendered", "ExposureMode", "WhiteBalance", "DigitalZoomRatio", "FocalLengthIn35mmFilm", "SceneCaptureType",
        "GainControl", "Contrast", "Saturation", "Sharpness", "SubjectDistanceRange", "ImageUniqueID", "CameraOwnerName",
        "BodySerialNumber", "LensSpecification", "LensMake", "LensModel", "LensSerialNumber", "GPSVersionID", "GPSLatitudeRef",
        "GPSLatitude", "GPSLongitudeRef", "GPSLongitude", "GPSAltitudeRef", "GPSAltitude", "GPSTimeStamp", "GPSSatellites", "GPSStatus",
        "GPSMeasureMode", "GPSDOP", "GPSSpeedRef", "GPSSpeed", "GPSTrackRef", "GPSTrack", "GPSImgDirectionRef", "GPSImgDirection",
        "GPSMapDatum", "GPSDestLatitudeRef", "GPSDestLatitude", "GPSDestLongitudeRef", "GPSDestLongitude", "GPSDestBearingRef",
        "GPSDestBearing", "GPSDestDistanceRef", "GPSDestDistance", "GPSProcessingMethod", "GPSAreaInformation", "GPSDateStamp",
        "GPSDifferential", "GPSHPositioningError", "InteroperabilityIndex", "ThumbnailImageLength", "ThumbnailImageWidth",
        "ThumbnailOrientation", "DNGVersion", "DefaultCropSize", "NewSubfileType", "SubfileType",
    )
}
