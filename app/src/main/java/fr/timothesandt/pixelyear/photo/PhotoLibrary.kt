package fr.timothesandt.pixelyear.photo

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.time.Instant

/** Ce que la personne laisse voir de ses photos. Relu à chaque fois : cela se change dans les réglages d'Android. */
enum class PhotoAccess { FULL, PARTIAL, DENIED }

/** Les photos du téléphone, en lecture seule. Remplacée dans les tests. */
interface PhotoLibrary {
    fun access(): PhotoAccess

    /** L'accès aux vidéos se donne à part à partir d'Android 13. */
    fun videoAccess(): PhotoAccess

    /** Android laisse-t-il lire où une photo a été prise ? Sans cela, il le cache et la copie ne l'aura pas. */
    fun showsPlaces(): Boolean

    /** Photos et vidéos prises, ou à défaut arrivées, de [from] inclus à [to] exclu. Seulement celles qu'on peut voir. */
    suspend fun between(from: Instant, to: Instant): List<LibraryPhoto>

    /** Petite image de [address], ou nul si elle n'est plus lisible. */
    suspend fun thumbnail(address: String, side: Int): Bitmap?
}

class MediaStoreLibrary(private val context: Context) : PhotoLibrary {
    /** Peu à la fois : en faisant défiler des milliers de photos, seules les dernières comptent. */
    private val thumbnails = Dispatchers.IO.limitedParallelism(4)

    override fun access(): PhotoAccess = access(video = false)
    override fun videoAccess(): PhotoAccess = access(video = true)

    override fun showsPlaces(): Boolean = canReadPlaces(context)

    private fun access(video: Boolean): PhotoAccess = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ->
            if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) PhotoAccess.FULL else PhotoAccess.DENIED
        granted(if (video) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_MEDIA_IMAGES) -> PhotoAccess.FULL
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> PhotoAccess.PARTIAL
        else -> PhotoAccess.DENIED
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override suspend fun between(from: Instant, to: Instant): List<LibraryPhoto> = withContext(Dispatchers.IO) {
        val photos = if (access() == PhotoAccess.DENIED) emptyList() else query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, from, to)
        val videos = if (videoAccess() == PhotoAccess.DENIED) emptyList() else query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, from, to)
        photos + videos
    }

    private fun query(media: Uri, from: Instant, to: Instant): List<LibraryPhoto> {
        // La prise de vue est en millisecondes, l'arrivée en secondes.
        val selection = "($TAKEN >= ? AND $TAKEN < ?) OR (($TAKEN IS NULL OR $TAKEN <= 0) AND $ADDED >= ? AND $ADDED < ?)"
        val limits = listOf(from.toEpochMilli(), to.toEpochMilli(), from.epochSecond, to.epochSecond).map(Long::toString)
        val video = media == MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        return context.contentResolver.query(media, columns(Build.VERSION.SDK_INT, video), selection, limits.toTypedArray(), null)
            ?.use { cursor -> read(cursor) { ContentUris.withAppendedId(media, it).toString() } }.orEmpty()
    }

    override suspend fun thumbnail(address: String, side: Int): Bitmap? = withContext(thumbnails) {
        try {
            val uri: Uri = address.toUri()
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return@withContext context.contentResolver.loadThumbnail(uri, Size(side, side), null)
            } catch (_: IOException) {
                // La galerie ne sait pas toujours réduire un fichier qui se lit pourtant très bien.
            }
            if (isVideo(context, uri)) SystemVideoReader.poster(context, uri, side) else PhotoFiles.read(context, uri, side)
        } catch (_: Exception) {
            // Supprimée ou retirée de l'accès entre-temps.
            null
        }
    }

    companion object {
        /** Les favoris n'existent qu'à partir d'Android 11 : avant, la colonne ferait échouer la recherche. */
        internal fun columns(sdk: Int, video: Boolean): Array<String> = listOfNotNull(
            MediaStore.MediaColumns._ID,
            TAKEN,
            ADDED,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            DURATION.takeIf { video },
            FAVORITE.takeIf { sdk >= Build.VERSION_CODES.R },
        ).toTypedArray()

        /** Sans la colonne des favoris, aucune photo n'en est un. Sans celle de la durée, ce sont des photos. */
        internal fun read(cursor: Cursor, address: (Long) -> String): List<LibraryPhoto> {
            val favorite = cursor.getColumnIndex(FAVORITE)
            val duration = cursor.getColumnIndex(DURATION)
            return buildList {
                while (cursor.moveToNext()) {
                    add(
                        LibraryPhoto(
                            address = address(cursor.getLong(0)),
                            takenAt = cursor.getLong(1).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
                            addedAt = Instant.ofEpochSecond(cursor.getLong(2)),
                            size = cursor.getLong(3),
                            dimensions = (cursor.getInt(4) to cursor.getInt(5)).takeIf { (width, height) -> width > 0 && height > 0 },
                            duration = if (duration >= 0) cursor.getLong(duration) else null,
                            favorite = favorite >= 0 && cursor.getInt(favorite) == 1,
                        ),
                    )
                }
            }
        }

        /** Les mêmes noms pour les photos et les vidéos ; ces constantes n'existent pas sur les anciens Android. */
        private const val TAKEN = MediaStore.Images.Media.DATE_TAKEN
        private const val ADDED = MediaStore.MediaColumns.DATE_ADDED
        private const val DURATION = MediaStore.Video.Media.DURATION

        /** `MediaStore.MediaColumns.IS_FAVORITE`, écrite ici car elle n'existe pas sur les anciens Android. */
        private const val FAVORITE = "is_favorite"

        /** À demander ensemble : Android 14 propose alors aussi de n'en montrer que certaines. */
        val PERMISSIONS: Array<String> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.ACCESS_MEDIA_LOCATION,
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION, Manifest.permission.READ_EXTERNAL_STORAGE)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}

/** Avant Android 10, le lieu n'est jamais caché. */
private fun canReadPlaces(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * Le fichier de [address] tel qu'il est, lieu compris si la personne l'accepte. Sinon, ou si cette adresse ne le
 * permet pas, celui qu'Android veut bien donner, où le lieu est effacé.
 */
internal fun openOriginal(context: Context, address: Uri): InputStream {
    val resolver = context.contentResolver
    val original = originalAddress(context, address)
    if (original != address) {
        try {
            resolver.openInputStream(original)?.let { return it }
        } catch (_: Exception) {
            // Adresse du sélecteur d'Android, ou accès retiré entre-temps.
        }
    }
    return resolver.openInputStream(address) ?: throw IOException("Pas de flux")
}

/** L'adresse qui demande à Android de ne rien cacher, ou [address] si cela ne sert à rien. */
internal fun originalAddress(context: Context, address: Uri): Uri =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && address.authority == MediaStore.AUTHORITY && canReadPlaces(context)) {
        MediaStore.setRequireOriginal(address)
    } else {
        address
    }

/** [address] désigne-t-elle une vidéo ? Le nom ne sert que si le téléphone ne dit rien. */
fun isVideo(context: Context, address: Uri): Boolean {
    val type = context.contentResolver.getType(address)
        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(address.lastPathSegment.orEmpty().substringAfterLast('.').lowercase())
        ?: return address.lastPathSegment.orEmpty().endsWith(".mp4")
    return type.startsWith("video/")
}
