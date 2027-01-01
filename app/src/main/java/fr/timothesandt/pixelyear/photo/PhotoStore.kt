package fr.timothesandt.pixelyear.photo

import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.core.net.toUri
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.Backup
import fr.timothesandt.pixelyear.data.BackupArchive
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodPhotoEntity
import fr.timothesandt.pixelyear.data.PeriodTags
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.StoredPhoto
import fr.timothesandt.pixelyear.domain.PhotoRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Pourquoi une photo ou une vidéo n'a pas été ajoutée. */
enum class CopyFailure {
    UNREADABLE,
    NO_ROOM,

    /** Cette vidéo peut contenir sa position, et son format ne permet pas de la retirer. À la personne de choisir. */
    LOCATION,
}

/** Une copie en cours, en octets. */
data class Copying(val done: Long, val total: Long) {
    val percent: Int get() = if (total <= 0) 0 else (done * 100 / total).toInt().coerceIn(0, 100)
}

/** Ce qu'une adresse choisie demandera. */
data class MediaSize(val videos: Int, val photos: Int, val bytes: Long)

/**
 * Les copies privées des photos et vidéos ajoutées. La base fait foi : un fichier qu'elle ne connaît pas est effacé
 * au prochain passage de [sweep], quelle que soit l'étape où l'app a été arrêtée.
 */
class PhotoStore(private val app: PixelYearApplication) {
    private val folder = File(app.filesDir, "photos")

    /** Une image fixe par vidéo, refaite si Android vide ce dossier. */
    private val posters = File(app.cacheDir, "posters")
    private val dao get() = app.database.photoDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Un ajout, un import et un nettoyage ne se croisent jamais. */
    private val turn = Mutex()

    private val progress = MutableStateFlow<Copying?>(null)

    /** La copie en cours, s'il y en a une : elle continue même si son écran se ferme. */
    val copying: StateFlow<Copying?> = progress.asStateFlow()

    @Volatile
    private var copy: Job? = null

    /** Arrête la copie en cours. Rien de ce qu'elle ajoutait n'est gardé. */
    fun cancelCopy() {
        copy?.cancel()
    }

    fun file(name: String): File = File(folder, name)
    fun file(photo: StoredPhoto): File = file(photo.file)

    private class Copy(val name: String, val duration: Long?)
    private class Refused(val reason: CopyFailure) : IOException(reason.name)

    /** Copie [addresses] sur la journée [date]. Renvoie celles qui n'ont pas pu l'être. */
    suspend fun add(date: LocalDate, addresses: List<String>, keepLocation: Boolean = false): Map<String, CopyFailure> =
        orRefused(addresses) {
            copies(addresses, keepLocation) { copies, _ -> dao.add(copies.map { PhotoEntity(date = date, file = it.name, duration = it.duration) }) }
        }

    /** Copie [addresses] sur la période [id], déjà enregistrée. Renvoie celles qui n'ont pas pu l'être. */
    suspend fun add(id: Long, addresses: List<String>, keepLocation: Boolean = false): Map<String, CopyFailure> =
        orRefused(addresses) {
            copies(addresses, keepLocation) { copies, _ ->
                app.database.periodDao().insertPhotos(copies.map { PeriodPhotoEntity(periodId = id, file = it.name, duration = it.duration) })
            }
        }

    /** La base peut refuser à la fin, par exemple si un import a supprimé la période pendant la copie. */
    private suspend fun orRefused(addresses: List<String>, add: suspend () -> Map<String, CopyFailure>): Map<String, CopyFailure> = try {
        add()
    } catch (_: SQLiteException) {
        addresses.associateWith { CopyFailure.UNREADABLE }
    }

    /**
     * Enregistre [period] avec ses photos et vidéos choisies, en une fois. Si certaines ne peuvent pas être copiées,
     * rien n'est enregistré et elles sont renvoyées, pour que la personne le sache avant.
     */
    suspend fun savePeriod(
        period: PeriodEntity,
        scores: Map<Long, Int>,
        addresses: List<String>,
        keepLocation: Boolean = false,
        tags: PeriodTags? = null,
    ): Map<String, CopyFailure> = copies(addresses, keepLocation) { copies, failures ->
        if (failures.isNotEmpty()) {
            copies.forEach { file(it.name).delete() }
        } else {
            val photos = copies.map { PeriodPhotoEntity(periodId = period.id, file = it.name, duration = it.duration) }
            app.database.periodDao().saveWithPhotos(period, scores, photos, tags)
        }
    }

    /**
     * Copie tout, puis appelle [record] une seule fois. Annulé ou refusé par la base, aucune copie ne reste.
     * Le travail est à l'app, pas à l'écran : quitter celui-ci ne l'arrête pas.
     */
    private suspend fun copies(
        addresses: List<String>,
        keepLocation: Boolean,
        record: suspend (List<Copy>, Map<String, CopyFailure>) -> Unit,
    ): Map<String, CopyFailure> {
        return scope.async {
            turn.withLock {
                val done = mutableListOf<Copy>()
                // Ici, et pas à la demande : une copie qui attend son tour ne doit pas prendre la place de celle en cours.
                copy = currentCoroutineContext()[Job]
                try {
                    val size = measure(addresses)
                    if (size.videos > 0 && size.bytes > room()) return@withLock addresses.associateWith { CopyFailure.NO_ROOM }
                    if (size.videos > 0) progress.value = Copying(0, size.bytes)
                    val failures = mutableMapOf<String, CopyFailure>()
                    addresses.forEach { address ->
                        ensureActive()
                        try {
                            done += if (isVideo(app, address.toUri())) copyVideo(address, keepLocation) else copyPhoto(address)
                        } catch (e: Refused) {
                            failures[address] = e.reason
                        }
                    }
                    ensureActive()
                    withContext(NonCancellable) { record(done, failures) }
                    failures
                } catch (e: Exception) {
                    done.forEach { file(it.name).delete() }
                    throw e
                } finally {
                    copy = null
                    progress.value = null
                }
            }
        }.await()
    }

    private fun copyPhoto(address: String): Copy {
        folder.mkdirs()
        val name = newName("jpg")
        val target = file(name)
        try {
            PhotoFiles.copy(app, address.toUri(), target)
            progress.value?.let { progress.value = it.copy(done = it.done + target.length()) }
            return Copy(name, null)
        } catch (_: Exception) {
            target.delete()
            throw Refused(CopyFailure.UNREADABLE)
        } catch (_: OutOfMemoryError) {
            // Image démesurée : les autres peuvent passer.
            target.delete()
            throw Refused(CopyFailure.UNREADABLE)
        }
    }

    /** D'abord sous un nom provisoire, que [sweep] efface : la position y est encore tant que la copie n'est pas finie. */
    private suspend fun copyVideo(address: String, keepLocation: Boolean): Copy {
        folder.mkdirs()
        val part = file("${UUID.randomUUID()}$PART")
        try {
            // Le savoir avant de copier des gigaoctets, quand le téléphone permet de regarder dans le fichier.
            if (!keepLocation && canClean(address) == false) throw Refused(CopyFailure.LOCATION)
            (app.contentResolver.openInputStream(address.toUri()) ?: throw IOException("Pas de flux")).use { source ->
                part.outputStream().use { target ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = source.read(buffer)
                        if (read < 0) break
                        target.write(buffer, 0, read)
                        progress.value?.let { progress.value = it.copy(done = it.done + read) }
                    }
                }
            }
            val cleaned = RandomAccessFile(part, "rw").use { file ->
                val plan = Mp4Cleaner.plan(file.channel)
                if (plan != null) Mp4Cleaner.clean(file.channel, plan)
                file.fd.sync()
                plan != null
            }
            val duration = app.videoReader.duration(part) ?: throw Refused(CopyFailure.UNREADABLE)
            if (!cleaned && !keepLocation) throw Refused(CopyFailure.LOCATION)
            val name = newName(if (cleaned) "mp4" else extensionOf(address))
            if (!part.renameTo(file(name))) throw IOException("Copie impossible à ranger")
            return Copy(name, duration)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Refused) {
            throw e
        } catch (_: Exception) {
            throw Refused(if (room() <= 0) CopyFailure.NO_ROOM else CopyFailure.UNREADABLE)
        } finally {
            part.delete()
        }
    }

    /** Nul si le fichier ne se laisse lire que d'un bout à l'autre : on le saura après la copie. */
    private fun canClean(address: String): Boolean? = try {
        app.contentResolver.openFileDescriptor(address.toUri(), "r")?.use { descriptor: ParcelFileDescriptor ->
            FileInputStream(descriptor.fileDescriptor).channel.let { if (it.size() > 0) Mp4Cleaner.plan(it) != null else null }
        }
    } catch (_: Exception) {
        null
    }

    private fun extensionOf(address: String): String = when (app.contentResolver.getType(address.toUri())) {
        "video/mp4", "video/quicktime", "video/3gpp" -> "mp4"
        "video/webm" -> "webm"
        "video/x-matroska" -> "mkv"
        else -> "vid"
    }

    /** Ce que la copie de ces [addresses] prendra. Une vidéo est gardée entière, une photo est réduite. */
    suspend fun measure(addresses: List<String>): MediaSize = withContext(Dispatchers.IO) {
        val (videos, photos) = addresses.partition { isVideo(app, it.toUri()) }
        MediaSize(videos.size, photos.size, videos.sumOf(::sizeOf) + photos.sumOf { PhotoRules.copySize(sizeOf(it)) })
    }

    private fun sizeOf(address: String): Long = try {
        val uri = address.toUri()
        app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
            ?: app.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }?.coerceAtLeast(0) ?: 0
    } catch (_: Exception) {
        0
    }

    /** Retire [photo] de sa journée ou de sa période, et efface la copie. L'original n'est pas concerné. */
    suspend fun remove(photo: StoredPhoto) = exclusive {
        when (photo) {
            is PhotoEntity -> dao.remove(photo)
            is PeriodPhotoEntity -> app.database.periodDao().removePhoto(photo)
        }
        erase(photo.file)
    }

    /** Supprime la période [id] avec les copies de ses photos et vidéos. */
    suspend fun removePeriod(id: Long) = exclusive {
        val periods = app.database.periodDao()
        val photos = periods.observePhotos(id).first()
        periods.delete(id)
        photos.forEach { erase(it.file) }
    }

    private fun erase(name: String) {
        file(name).delete()
        poster(name).delete()
    }

    private fun poster(name: String) = File(posters, "$name.jpg")

    /** La copie [name] réduite à [side], ou nul si elle a disparu. Pour une vidéo, une image fixe. */
    suspend fun load(name: String, side: Int): Bitmap? = reading {
        if (!BackupArchive.isVideoName(name)) return@reading PhotoFiles.read(file(name), side)
        val saved = poster(name)
        if (!saved.isFile) {
            val frame = app.videoReader.poster(file(name), PhotoFiles.LONGEST) ?: return@reading null
            posters.mkdirs()
            // Écrite à part puis renommée : une image coupée ne resterait pas.
            val part = File.createTempFile("poster", null, posters)
            part.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            part.renameTo(saved)
        }
        PhotoFiles.read(saved, side)
    }

    /** Une photo ou une vidéo du téléphone choisie mais pas encore copiée. */
    suspend fun loadOriginal(address: String, side: Int): Bitmap? = reading {
        val uri = address.toUri()
        if (isVideo(app, uri)) app.videoReader.poster(app, uri, side) else PhotoFiles.read(app, uri, side)
    }

    private suspend fun reading(read: () -> Bitmap?): Bitmap? = withContext(Dispatchers.IO) {
        try {
            read()
        } catch (_: Exception) {
            null
        }
    }

    /** Photos et vidéos gardées par l'app, et leur taille. */
    suspend fun kept(videos: Boolean): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val files = dao.files().filter { BackupArchive.isVideoName(it) == videos }
        files.size to files.sumOf { file(it).length() }
    }

    private val swept = AtomicBoolean()

    /**
     * Efface les fichiers sans journée ni période, et les restes d'une copie ou d'un import interrompus. Une seule
     * fois par lancement : après une rotation, un import peut attendre sa confirmation.
     */
    fun sweep(): Job = scope.launch { if (!swept.getAndSet(true)) exclusive { sweepNow() } }

    private suspend fun sweepNow() {
        val known = dao.files().toSet()
        folder.listFiles().orEmpty().filter { it.name !in known }.forEach { it.delete() }
        posters.listFiles().orEmpty().filter { it.name.removeSuffix(".jpg") !in known }.forEach { it.delete() }
        app.filesDir.listFiles().orEmpty().filter { it.name.startsWith(STAGING) }.forEach { it.deleteRecursively() }
    }

    /** Place qu'on peut encore prendre sans remplir le téléphone, en octets. */
    fun room(): Long = (StatFs(app.filesDir.path).availableBytes - MARGIN).coerceAtLeast(0)

    /** Reste-t-il de quoi ranger d'autres photos sans remplir le téléphone ? */
    fun hasRoom(): Boolean = room() > 0

    /** Un fichier d'archive est-il bien ce que son nom annonce ? */
    fun isMedia(file: File): Boolean =
        if (BackupArchive.isVideoName(file.name)) app.videoReader.duration(file) != null else PhotoFiles.isImage(file)

    /** Un dossier neuf où préparer un import, sans rien toucher du reste. */
    fun newStaging(): File = File(app.filesDir, "$STAGING${UUID.randomUUID()}").apply { mkdirs() }

    /**
     * Remplace toutes les données par [backup], dont les photos et vidéos attendent dans [staging].
     * Les nouvelles copies ont leur propre nom : rien d'existant n'est écrasé, et tout est rendu si la base refuse.
     */
    suspend fun replaceAll(backup: Backup, staging: File?) = exclusive {
        folder.mkdirs()
        val moved = mutableListOf<File>()
        try {
            fun store(name: String): String {
                val target = file(newName(name.substringAfterLast('.')))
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

    /**
     * Toutes les données, avec les photos et les vidéos demandées dont le fichier existe encore. Peut durer : annuler
     * arrête [write] à sa prochaine écriture. Il reçoit aussi le nombre d'octets à écrire.
     */
    suspend fun export(photos: Boolean, videos: Boolean, write: suspend (Backup, (String) -> File, Long) -> Unit): Int =
        withContext(Dispatchers.IO) {
            turn.withLock {
                val content = app.database.backupDao().readAll()
                val kept = content.withPhotos { (if (BackupArchive.isVideoName(it)) videos else photos) && file(it).isFile }
                write(Backup(kept, app.settings.settings.value), ::file, kept.photoFiles.sumOf { file(it).length() })
                content.days.size
            }
        }

    /** Une fois commencé, le travail va au bout même si l'écran se ferme. */
    private suspend fun <T> exclusive(action: suspend () -> T): T =
        withContext(NonCancellable + Dispatchers.IO) { turn.withLock { action() } }

    private fun newName(extension: String) = "${UUID.randomUUID()}.$extension"

    private companion object {
        const val STAGING = "import-"
        const val PART = ".part"
        const val BUFFER = 256 * 1024
        const val MARGIN = 100L * 1024 * 1024
    }
}
