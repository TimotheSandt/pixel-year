package fr.timothesandt.pixelyear.photo

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

/** Ce que la personne laisse voir de ses photos. Relu à chaque fois : cela se change dans les réglages d'Android. */
enum class PhotoAccess { FULL, PARTIAL, DENIED }

/** Les photos du téléphone, en lecture seule. Remplacée dans les tests. */
interface PhotoLibrary {
    fun access(): PhotoAccess

    /** Photos prises, ou à défaut arrivées, de [from] inclus à [to] exclu. */
    suspend fun between(from: Instant, to: Instant): List<LibraryPhoto>

    /** Petite image de [address], ou nul si elle n'est plus lisible. */
    suspend fun thumbnail(address: String, side: Int): Bitmap?
}

class MediaStoreLibrary(private val context: Context) : PhotoLibrary {
    override fun access(): PhotoAccess = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ->
            if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) PhotoAccess.FULL else PhotoAccess.DENIED
        granted(Manifest.permission.READ_MEDIA_IMAGES) -> PhotoAccess.FULL
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> PhotoAccess.PARTIAL
        else -> PhotoAccess.DENIED
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override suspend fun between(from: Instant, to: Instant): List<LibraryPhoto> = withContext(Dispatchers.IO) {
        val taken = MediaStore.Images.Media.DATE_TAKEN
        val added = MediaStore.Images.Media.DATE_ADDED
        // La prise de vue est en millisecondes, l'arrivée en secondes.
        val selection = "($taken >= ? AND $taken < ?) OR (($taken IS NULL OR $taken <= 0) AND $added >= ? AND $added < ?)"
        val limits = listOf(from.toEpochMilli(), to.toEpochMilli(), from.epochSecond, to.epochSecond).map(Long::toString)
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Images.Media._ID, taken, added)
        context.contentResolver.query(images, columns, selection, limits.toTypedArray(), null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        LibraryPhoto(
                            address = ContentUris.withAppendedId(images, cursor.getLong(0)).toString(),
                            takenAt = cursor.getLong(1).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
                            addedAt = Instant.ofEpochSecond(cursor.getLong(2)),
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    override suspend fun thumbnail(address: String, side: Int): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val uri: Uri = address.toUri()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, Size(side, side), null)
            } else {
                PhotoFiles.read(context, uri, side)
            }
        } catch (_: Exception) {
            // Supprimée ou retirée de l'accès entre-temps.
            null
        }
    }

    companion object {
        /** À demander ensemble : Android 14 propose alors aussi de n'en montrer que certaines. */
        val PERMISSIONS: Array<String> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}
