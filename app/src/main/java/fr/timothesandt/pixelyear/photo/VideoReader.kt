package fr.timothesandt.pixelyear.photo

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.io.File

/** Ce que le téléphone sait lire d'une vidéo. Remplacée dans les tests. À appeler hors du fil de l'interface. */
interface VideoReader {
    /** Durée en millisecondes, ou nul si [file] n'est pas une vidéo que ce téléphone comprend. */
    fun duration(file: File): Long?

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
