package fr.timothesandt.pixelyear.photo

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import fr.timothesandt.pixelyear.domain.MediaInfo.Key
import fr.timothesandt.pixelyear.domain.Place
import java.io.File

/** Ce que le téléphone sait lire d'une vidéo. Remplacée dans les tests. À appeler hors du fil de l'interface. */
interface VideoReader {
    /** Durée en millisecondes, ou nul si [file] n'est pas une vidéo que ce téléphone comprend. */
    fun duration(file: File): Long?

    /** Tout ce que la vidéo dit d'elle-même, sous les noms de `MediaInfo`. Vide si elle ne se lit pas. */
    fun fields(file: File): Map<String, String?>

    /** Le lieu que dit l'original à [address], si la personne accepte que l'app le lise. */
    fun place(context: Context, address: Uri): Place?

    /** Une image du début, droite, dont le plus grand côté fait [side] au plus. */
    fun poster(file: File, side: Int): Bitmap?
    fun poster(context: Context, address: Uri, side: Int): Bitmap?
}

object SystemVideoReader : VideoReader {
    override fun duration(file: File): Long? = reading({ it.setDataSource(file.path) }) { retriever ->
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?.takeIf { retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes" }
    }

    override fun poster(file: File, side: Int): Bitmap? = reading({ it.setDataSource(file.path) }) { frame(it, side) }

    override fun poster(context: Context, address: Uri, side: Int): Bitmap? =
        reading({ it.setDataSource(context, address) }) { frame(it, side) }

    override fun fields(file: File): Map<String, String?> = general(file) + tracks(file)

    override fun place(context: Context, address: Uri): Place? = reading({ it.setDataSource(context, originalAddress(context, address)) }) {
        it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(Place::ofIso6709)
    }

    private fun general(file: File): Map<String, String?> = reading({ it.setDataSource(file.path) }) { retriever ->
        fun read(key: Int) = retriever.extractMetadata(key)
        val duration = read(MediaMetadataRetriever.METADATA_KEY_DURATION)
        val place = read(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(Place::ofIso6709)
        mapOf(
            Key.WIDTH to read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
            Key.HEIGHT to read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
            Key.ROTATION to read(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),
            Key.DURATION to duration,
            Key.BITRATE to read(MediaMetadataRetriever.METADATA_KEY_BITRATE),
            Key.FRAME_RATE to frameRate(retriever, duration?.toLongOrNull()),
            Key.VIDEO_DATE to read(MediaMetadataRetriever.METADATA_KEY_DATE),
            Key.LATITUDE to place?.latitude?.toString(),
            Key.LONGITUDE to place?.longitude?.toString(),
            Key.ALTITUDE to place?.altitude?.toString(),
            "Title" to read(MediaMetadataRetriever.METADATA_KEY_TITLE),
            "Author" to read(MediaMetadataRetriever.METADATA_KEY_AUTHOR),
        )
    }.orEmpty()

    /** Le nombre réel d'images sur la durée : la cadence annoncée est parfois celle de l'écran. */
    private fun frameRate(retriever: MediaMetadataRetriever, duration: Long?): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || duration == null || duration <= 0) return null
        val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: return null
        return "${frames * 1000.0 / duration}"
    }

    /** Codecs et HDR ne se lisent que piste par piste. */
    private fun tracks(file: File): Map<String, String?> {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            buildMap {
                for (format in List(extractor.trackCount, extractor::getTrackFormat)) {
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    val key = if (mime.startsWith("video/")) Key.VIDEO_CODEC else if (mime.startsWith("audio/")) Key.AUDIO_CODEC else continue
                    if (key !in this) put(key, MediaInfoReader.codec(mime))
                    if (key == Key.VIDEO_CODEC && format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                        when (format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)) {
                            MediaFormat.COLOR_TRANSFER_ST2084 -> put(Key.HDR, "HDR10")
                            MediaFormat.COLOR_TRANSFER_HLG -> put(Key.HDR, "HDR HLG")
                        }
                    }
                }
            }
        } catch (_: Exception) {
            emptyMap()
        } finally {
            extractor.release()
        }
    }

    private fun frame(retriever: MediaMetadataRetriever, side: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side, side)
        } else {
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }

    private fun <T> reading(open: (MediaMetadataRetriever) -> Unit, read: (MediaMetadataRetriever) -> T?): T? {
        val retriever = MediaMetadataRetriever()
        return try {
            open(retriever)
            read(retriever)
        } catch (_: RuntimeException) {
            // Android signale ainsi un fichier qu'il ne sait pas lire.
            null
        } finally {
            retriever.release()
        }
    }
}
