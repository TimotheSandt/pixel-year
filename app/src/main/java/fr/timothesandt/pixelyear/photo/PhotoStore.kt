package fr.timothesandt.pixelyear.photo

import android.graphics.Bitmap
import android.os.StatFs
import androidx.core.net.toUri
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.Backup
import fr.timothesandt.pixelyear.data.BackupArchive
import fr.timothesandt.pixelyear.data.PhotoEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Les copies privées des photos ajoutées. La base fait foi : un fichier qu'elle ne connaît pas est effacé
 * au prochain passage de [sweep], quelle que soit l'étape où l'app a été arrêtée.
 */
class PhotoStore(private val app: PixelYearApplication) {
    private val folder = File(app.filesDir, "photos")
    private val dao get() = app.database.photoDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Un ajout, un import et un nettoyage ne se croisent jamais. */
    private val turn = Mutex()

    fun file(photo: PhotoEntity): File = File(folder, photo.file)

    /** Copie [addresses] sur la journée [date]. Renvoie combien n'ont pas pu être lues. */
    suspend fun add(date: LocalDate, addresses: List<String>): Int = exclusive {
        folder.mkdirs()
        addresses.count { address ->
            val name = newName()
            val target = File(folder, name)
            try {
                PhotoFiles.copy(app, address.toUri(), target)
                dao.add(PhotoEntity(date = date, file = name))
                false
            } catch (_: Exception) {
                target.delete()
                true
            } catch (_: OutOfMemoryError) {
                // Image démesurée : les autres peuvent passer.
                target.delete()
                true
            }
        }
    }

    /** Retire [photo] de sa journée et efface la copie. L'original n'est pas concerné. */
    suspend fun remove(photo: PhotoEntity) = exclusive {
        dao.remove(photo)
        file(photo).delete()
        Unit
    }

    /** La copie de [photo] réduite à [side], ou nul si le fichier a disparu. */
    suspend fun load(photo: PhotoEntity, side: Int): Bitmap? = withContext(Dispatchers.IO) {
        try {
            PhotoFiles.read(file(photo), side)
        } catch (_: Exception) {
            null
        }
    }

    /** Taille des copies, en octets. */
    suspend fun size(): Long = withContext(Dispatchers.IO) { dao.all().sumOf { file(it).length() } }

    private val swept = AtomicBoolean()

    /**
     * Efface les fichiers sans journée et les restes d'un import interrompu. Une seule fois par lancement :
     * après une rotation, un import peut attendre sa confirmation.
     */
    fun sweep(): Job = scope.launch { if (!swept.getAndSet(true)) exclusive { sweepNow() } }

    private suspend fun sweepNow() {
        val known = dao.all().map { it.file }.toSet()
        folder.listFiles().orEmpty().filter { it.name !in known }.forEach { it.delete() }
        app.filesDir.listFiles().orEmpty().filter { it.name.startsWith(STAGING) }.forEach { it.deleteRecursively() }
    }

    /** Reste-t-il de quoi ranger d'autres photos sans remplir le téléphone ? */
    fun hasRoom(): Boolean = StatFs(app.filesDir.path).availableBytes > MARGIN

    /** Un dossier neuf où préparer un import, sans rien toucher du reste. */
    fun newStaging(): File = File(app.filesDir, "$STAGING${UUID.randomUUID()}").apply { mkdirs() }

    /**
     * Remplace toutes les données par [backup], dont les photos attendent dans [staging].
     * Les nouvelles copies ont leur propre nom : rien d'existant n'est écrasé, et tout est rendu si la base refuse.
     */
    suspend fun replaceAll(backup: Backup, staging: File?) = exclusive {
        folder.mkdirs()
        val moved = mutableListOf<File>()
        try {
            val photos = backup.content.photos.map { photo ->
                val target = File(folder, newName())
                moved += target
                check(File(checkNotNull(staging), photo.file).renameTo(target)) { "Photo impossible à ranger" }
                photo.copy(id = 0, file = target.name)
            }
            app.database.backupDao().replaceAll(backup.content.copy(photos = photos))
        } catch (e: Exception) {
            moved.forEach { it.delete() }
            throw e
        }
        sweepNow()
    }

    /** Toutes les données, avec les photos dont le fichier existe encore, ou aucune. */
    suspend fun export(withPhotos: Boolean, write: suspend (Backup, (String) -> File) -> Unit): Int = exclusive {
        val content = app.database.backupDao().readAll()
        val photos = if (withPhotos) content.photos.filter { file(it).isFile } else emptyList()
        write(Backup(content.copy(photos = photos), app.settings.settings.value)) { File(folder, it) }
        content.days.size
    }

    /** Une fois commencé, le travail va au bout même si l'écran se ferme. */
    private suspend fun <T> exclusive(action: suspend () -> T): T =
        withContext(NonCancellable + Dispatchers.IO) { turn.withLock { action() } }

    private fun newName() = "${UUID.randomUUID()}${BackupArchive.EXTENSION}"

    private companion object {
        const val STAGING = "import-"
        const val MARGIN = 100L * 1024 * 1024
    }
}
