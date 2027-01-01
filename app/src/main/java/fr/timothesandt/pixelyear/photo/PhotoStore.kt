package fr.timothesandt.pixelyear.photo

import android.content.Context
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.room.withTransaction
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.Backup
import fr.timothesandt.pixelyear.data.BackupArchive
import fr.timothesandt.pixelyear.data.MediaPlaceEntity
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodPhotoEntity
import fr.timothesandt.pixelyear.data.PeriodTags
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.StoredPhoto
import fr.timothesandt.pixelyear.data.decodeInfo
import fr.timothesandt.pixelyear.domain.MediaInfo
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
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Pourquoi une photo ou une vidéo n'a pas été ajoutée. */
enum class CopyFailure {
    UNREADABLE,
    NO_ROOM,
}

/** Une copie en cours, en octets. */
data class Copying(val done: Long, val total: Long) {
    val percent: Int get() = if (total <= 0) 0 else (done * 100 / total).toInt().coerceIn(0, 100)
}

/** Ce qu'on sait d'une photo. [copy] : dimensions de la copie réduite. [complete] : [info] vient de l'original. */
data class MediaDescription(val info: MediaInfo, val copy: Pair<Int, Int>?, val complete: Boolean)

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

    private class Copy(val name: String, val duration: Long?, val info: MediaInfo)
    private class Refused(val reason: CopyFailure) : IOException(reason.name)

    /**
     * Copie [addresses] sur la journée [date], et dans son [moment] s'il existe encore à la fin. Renvoie celles qui n'ont pas
     * pu l'être.
     */
    suspend fun add(date: LocalDate, addresses: List<String>, moment: Long? = null): Map<String, CopyFailure> =
        orRefused(addresses) {
            copies(addresses) { copies, _ ->
                val kept = moment?.takeIf { dao.isMomentOf(date, it) }
                dao.add(copies.map { PhotoEntity(date = date, file = it.name, duration = it.duration, momentId = kept) })
            }
        }

    /** Copie [addresses] sur la période [id], déjà enregistrée. Renvoie celles qui n'ont pas pu l'être. */
    suspend fun add(id: Long, addresses: List<String>): Map<String, CopyFailure> =
        orRefused(addresses) {
            copies(addresses) { copies, _ ->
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
        tags: PeriodTags? = null,
    ): Map<String, CopyFailure> = copies(addresses) { copies, failures ->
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
                            done += if (isVideo(app, address.toUri())) copyVideo(address) else copyPhoto(address)
                        } catch (e: Refused) {
                            failures[address] = e.reason
                        }
                    }
                    ensureActive()
                    withContext(NonCancellable) {
                        app.database.withTransaction {
                            record(done, failures)
                            done.forEach { app.database.mediaInfoDao().save(it.name, it.info) }
                            // Rien n'a été enregistré si une période attend que la personne sache ce qui manque.
                            forgetRemoved()
                        }
                    }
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
            return Copy(name, null, MediaInfoReader.photo(app, address.toUri()))
        } catch (_: Exception) {
            target.delete()
            throw Refused(CopyFailure.UNREADABLE)
        } catch (_: OutOfMemoryError) {
            // Image démesurée : les autres peuvent passer.
            target.delete()
            throw Refused(CopyFailure.UNREADABLE)
        }
    }

    /** Une nouvelle copie de l'image à [address], pas encore connue de la base : elle serait effacée au prochain lancement. */
    suspend fun copyAgain(address: String): String = exclusive { copyPhoto(address).name }

    /** Efface la copie [name], que la base ne connaît plus. */
    suspend fun discard(name: String) = exclusive { if (name !in dao.files()) erase(name) }

    /** D'abord sous un nom provisoire, que [sweep] efface. Le fichier est gardé tel quel, lieu, son et couleurs compris. */
    private suspend fun copyVideo(address: String): Copy {
        folder.mkdirs()
        val part = file("${UUID.randomUUID()}$PART")
        try {
            openOriginal(app, address.toUri()).use { source ->
                part.outputStream().use { target ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = source.read(buffer)
                        if (read < 0) break
                        target.write(buffer, 0, read)
                        progress.value?.let { progress.value = it.copy(done = it.done + read) }
                    }
                    target.fd.sync()
                }
            }
            val duration = app.videoReader.duration(part) ?: throw Refused(CopyFailure.UNREADABLE)
            val info = MediaInfoReader.video(app, address.toUri(), app.videoReader.fields(part))
            val name = newName(extensionOf(address))
            if (!part.renameTo(file(name))) throw IOException("Copie impossible à ranger")
            return Copy(name, duration, info)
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

    private fun extensionOf(address: String): String = when (app.contentResolver.getType(address.toUri())) {
        "video/mp4", "video/quicktime", "video/3gpp" -> "mp4"
        "video/webm" -> "webm"
        "video/x-matroska" -> "mkv"
        // Le téléphone ne dit pas le format : le nom de l'original, s'il est connu.
        else -> address.substringAfterLast('.').lowercase().takeIf { BackupArchive.isVideoName(newName(it)) } ?: "vid"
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

    /**
     * Retire [photos] de leur journée ou de leur période, puis efface les copies. Les originaux ne sont pas concernés.
     * La base d'abord : coupé au milieu, il ne reste que des fichiers inconnus d'elle, effacés par [sweep].
     */
    suspend fun remove(photos: List<StoredPhoto>) = exclusive {
        app.database.withTransaction {
            dao.remove(photos.filterIsInstance<PhotoEntity>())
            app.database.periodDao().removePhotos(photos.filterIsInstance<PeriodPhotoEntity>())
            forgetRemoved()
        }
        photos.forEach { erase(it.file) }
    }

    suspend fun remove(photo: StoredPhoto) = remove(listOf(photo))

    /** Ce qu'on savait de photos qui n'existent plus. Dans la transaction qui les retire. */
    private suspend fun forgetRemoved() {
        app.database.mediaInfoDao().deleteOrphans()
        app.database.mediaSearchDao().deleteOrphans()
        app.database.mediaInfoDao().deleteOrphanPlaces()
        app.database.tagDao().deleteOrphanMedia()
    }

    /** Place que prennent ces copies, en octets. */
    suspend fun sizeOf(photos: List<StoredPhoto>): Long = withContext(Dispatchers.IO) { photos.sumOf { file(it).length() } }

    /** Supprime la période [id] avec les copies de ses photos et vidéos. */
    suspend fun removePeriod(id: Long) = exclusive {
        val periods = app.database.periodDao()
        val photos = periods.observePhotos(id).first()
        app.database.withTransaction {
            periods.delete(id)
            forgetRemoved()
        }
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

    /** Les informations de l'original, en JSON, pour l'export. */
    suspend fun infoOf(name: String): String? = app.database.mediaInfoDao().fieldsOf(name)

    /**
     * Ce qu'on sait de [photo] et de l'image que l'app en garde. Sans informations de l'original, on lit la copie :
     * une vidéo est entière, une photo réduite n'a au mieux que sa date et son lieu.
     */
    suspend fun describe(photo: StoredPhoto): MediaDescription = withContext(Dispatchers.IO) {
        val own = fieldsOfCopy(photo.file)
        val inCopy = MediaInfo.of(own)
        val original = app.database.mediaInfoDao().find(photo.file)
        MediaDescription(
            info = original ?: if (photo.duration != null) inCopy else MediaInfo.of(own - COPY_ONLY),
            copy = inCopy.dimensions.takeIf { photo.duration == null },
            complete = original != null,
        )
    }

    /** Photo ou vidéo choisie mais pas encore copiée. */
    suspend fun describe(address: String): MediaDescription = withContext(Dispatchers.IO) {
        val uri = address.toUri()
        val info = if (isVideo(app, uri)) MediaInfoReader.video(app, uri, emptyMap()) else MediaInfoReader.photo(app, uri)
        MediaDescription(info, copy = null, complete = true)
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
    fun sweep(): Job = scope.launch {
        if (swept.getAndSet(true)) return@launch
        exclusive { sweepNow() }
        if (!preferences.getBoolean(PLACES_READ, false)) readPlaces()
    }

    private val preferences = app.getSharedPreferences("photos", Context.MODE_PRIVATE)

    /**
     * Range le lieu des photos et vidéos gardées avant que la base ait une place pour lui. Une fois suffit : toute
     * nouvelle photo range le sien en entrant. Sans hâte, une par une : rien ne l'attend.
     */
    private suspend fun readPlaces() {
        val dao = app.database.mediaInfoDao()
        dao.withoutPlace().forEach { name ->
            currentCoroutineContext().ensureActive()
            readPlace(name)
        }
        dao.deleteOrphanPlaces()
        preferences.edit { putBoolean(PLACES_READ, true) }
    }

    /** Range le lieu de [name] que l'original ou la copie connaît. */
    internal suspend fun readPlace(name: String) {
        val dao = app.database.mediaInfoDao()
        if (!file(name).isFile || name !in this.dao.files()) return
        val place = (dao.find(name) ?: MediaInfo.of(fieldsOfCopy(name))).place ?: return
        dao.putPlace(MediaPlaceEntity(name, place.latitude, place.longitude))
    }

    private fun fieldsOfCopy(name: String): Map<String, String?> =
        if (BackupArchive.isVideoName(name)) app.videoReader.fields(file(name)) else MediaInfoReader.imageFields { file(name).inputStream() }

    private suspend fun sweepNow() {
        forgetRemoved()
        val known = dao.files().toSet()
        folder.listFiles().orEmpty().filter { it.name !in known }.forEach { it.delete() }
        posters.listFiles().orEmpty().filter { it.name.removeSuffix(".jpg") !in known }.forEach { it.delete() }
        app.localAi.forgetAllBut(known)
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
            val infos = mutableMapOf<String, String>()
            val renamed = mutableMapOf<String, String>()
            fun store(name: String): String {
                val target = file(newName(name.substringAfterLast('.')))
                moved += target
                renamed[name] = target.name
                check(File(checkNotNull(staging), name).renameTo(target)) { "Photo impossible à ranger" }
                BackupArchive.infoFile(staging, name).takeIf { it.isFile }?.let { infos[target.name] = it.path }
                return target.name
            }
            val content = backup.content
            val stored = content.copy(
                photos = content.photos.map { it.copy(id = 0, file = store(it.file)) },
                periodPhotos = content.periodPhotos.map { it.copy(id = 0, file = store(it.file)) },
            ).let { all ->
                all.copy(
                    mediaTags = all.mediaTags.map { it.copy(file = renamed.getValue(it.file)) },
                    mediaTagRefusals = all.mediaTagRefusals.map { it.copy(file = renamed.getValue(it.file)) },
                )
            }
            app.database.withTransaction {
                app.database.backupDao().replaceAll(stored)
                // Une à une : elles peuvent être des milliers. Illisibles, elles manquent sans gêner la photo.
                infos.forEach { (name, path) -> decodeInfo(File(path).readText())?.let { app.database.mediaInfoDao().save(name, it) } }
            }
        } catch (e: Exception) {
            moved.forEach { it.delete() }
            throw e
        }
        sweepNow()
        // Un ancien export n'a pas rangé les lieux.
        scope.launch { readPlaces() }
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
        const val PLACES_READ = "places_read"

        /** Dans une copie réduite, ces champs parlent d'elle et pas de l'original. */
        val COPY_ONLY = setOf(MediaInfo.Key.WIDTH, MediaInfo.Key.HEIGHT, "ImageWidth", "ImageLength", "PixelXDimension", "PixelYDimension", "Orientation", "LightSource")
        const val PART = ".part"
        const val BUFFER = 256 * 1024
        const val MARGIN = 100L * 1024 * 1024
    }
}
