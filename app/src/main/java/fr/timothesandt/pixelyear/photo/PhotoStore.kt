package fr.timothesandt.pixelyear.photo

import android.graphics.Bitmap
import android.os.StatFs
import androidx.core.net.toUri
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.Backup
import fr.timothesandt.pixelyear.data.BackupArchive
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodPhotoEntity
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.StoredPhoto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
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

    fun file(photo: StoredPhoto): File = File(folder, photo.file)

    /** Copie [addresses] sur la journée [date]. Renvoie combien n'ont pas pu être lues. */
    suspend fun add(date: LocalDate, addresses: List<String>): Int =
        addEach(addresses) { dao.add(PhotoEntity(date = date, file = it)) }

    /** Copie [addresses] sur la période [id], déjà enregistrée. Renvoie combien n'ont pas pu l'être. */
    suspend fun add(id: Long, addresses: List<String>): Int =
        addEach(addresses) { app.database.periodDao().insertPhotos(listOf(PeriodPhotoEntity(periodId = id, file = it))) }

    private suspend fun addEach(addresses: List<String>, record: suspend (String) -> Unit): Int = exclusive {
        addresses.count { address ->
            val name = copy(address) ?: return@count true
            try {
                record(name)
                false
            } catch (_: Exception) {
                File(folder, name).delete()
                true
            }
        }
    }

    /** Copie [address] sous un nouveau nom, ou renvoie nul sans rien laisser si elle est illisible. */
    private fun copy(address: String): String? {
        folder.mkdirs()
        val name = newName()
        val target = File(folder, name)
        return try {
            PhotoFiles.copy(app, address.toUri(), target)
            name
        } catch (_: Exception) {
            target.delete()
            null
        } catch (_: OutOfMemoryError) {
            // Image démesurée : les autres peuvent passer.
            target.delete()
            null
        }
    }

    /**
     * Enregistre [period] avec ses photos choisies, en une fois. Si certaines ne se lisent plus, rien n'est
     * enregistré et leurs adresses sont renvoyées, pour que la personne le sache avant.
     */
    suspend fun savePeriod(period: PeriodEntity, scores: Map<Long, Int>, addresses: List<String>): Set<String> = exclusive {
        val copies = addresses.associateWith(::copy)
        val names = copies.values.filterNotNull()
        val unreadable = copies.filterValues { it == null }.keys
        try {
            if (unreadable.isEmpty()) app.database.periodDao().saveWithPhotos(period, scores, names)
        } catch (e: Exception) {
            names.forEach { File(folder, it).delete() }
            throw e
        }
        if (unreadable.isNotEmpty()) names.forEach { File(folder, it).delete() }
        unreadable
    }

    /** Retire [photo] de sa journée ou de sa période, et efface la copie. L'original n'est pas concerné. */
    suspend fun remove(photo: StoredPhoto) = exclusive {
        when (photo) {
            is PhotoEntity -> dao.remove(photo)
            is PeriodPhotoEntity -> app.database.periodDao().removePhoto(photo)
        }
        file(photo).delete()
        Unit
    }

    /** Supprime la période [id] avec les copies de ses photos. */
    suspend fun removePeriod(id: Long) = exclusive {
        val periods = app.database.periodDao()
        val photos = periods.observePhotos(id).first()
        periods.delete(id)
        photos.forEach { file(it).delete() }
    }

    /** La copie [file] réduite à [side], ou nul si elle a disparu. */
    suspend fun load(file: String, side: Int): Bitmap? = reading { PhotoFiles.read(File(folder, file), side) }

    /** Une photo du téléphone choisie mais pas encore copiée. */
    suspend fun loadOriginal(address: String, side: Int): Bitmap? = reading { PhotoFiles.read(app, address.toUri(), side) }

    private suspend fun reading(read: () -> Bitmap?): Bitmap? = withContext(Dispatchers.IO) {
        try {
            read()
        } catch (_: Exception) {
            null
        }
    }

    /** Taille des copies, en octets. */
    suspend fun size(): Long = withContext(Dispatchers.IO) { dao.files().sumOf { File(folder, it).length() } }

    private val swept = AtomicBoolean()

    /**
     * Efface les fichiers sans journée ni période, et les restes d'un import interrompu. Une seule fois par lancement :
     * après une rotation, un import peut attendre sa confirmation.
     */
    fun sweep(): Job = scope.launch { if (!swept.getAndSet(true)) exclusive { sweepNow() } }

    private suspend fun sweepNow() {
        val known = dao.files().toSet()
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
            fun store(name: String): String {
                val target = File(folder, newName())
                moved += target
                check(File(checkNotNull(staging), name).renameTo(target)) { "Photo impossible à ranger" }
                return target.name
            }
            val content = backup.content
            app.database.backupDao().replaceAll(
                content.copy(
                    photos = content.photos.map { it.copy(id = 0, file = store(it.file)) },
                    periodPhotos = content.periodPhotos.map { it.copy(id = 0, file = store(it.file)) },
                ),
            )
        } catch (e: Exception) {
            moved.forEach { it.delete() }
            throw e
        }
        sweepNow()
    }

    /** Toutes les données, avec les photos dont le fichier existe encore, ou aucune. */
    suspend fun export(withPhotos: Boolean, write: suspend (Backup, (String) -> File) -> Unit): Int = exclusive {
        val content = app.database.backupDao().readAll()
        val kept = content.withPhotos { withPhotos && File(folder, it).isFile }
        write(Backup(kept, app.settings.settings.value)) { File(folder, it) }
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
