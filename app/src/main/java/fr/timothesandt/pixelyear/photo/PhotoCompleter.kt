package fr.timothesandt.pixelyear.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import androidx.room.withTransaction
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.IncompleteMedia
import fr.timothesandt.pixelyear.data.MediaSearchEntity
import fr.timothesandt.pixelyear.data.SearchReason
import fr.timothesandt.pixelyear.data.SearchState
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.domain.MediaInfo
import fr.timothesandt.pixelyear.domain.PhotoMatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * Retrouve dans la galerie l'original des photos ajoutées avant que l'app garde leurs informations, et les recopie.
 * L'image gardée par l'app ne change jamais. Ne regarde que les lignes « à compléter » : une photo ajoutée depuis
 * n'est jamais cherchée, même s'il lui manque quelque chose.
 */
class PhotoCompleter(private val app: PixelYearApplication) {
    data class Progress(val done: Int, val total: Int)

    private val dao get() = app.database.mediaSearchDao()

    // Un seul fil : la recherche ne doit ni gêner l'app, ni vider la batterie.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val preferences = app.getSharedPreferences("photo_completer", android.content.Context.MODE_PRIVATE)
    private val state = MutableStateFlow<Progress?>(null)

    /** Nul si rien n'est en cours. */
    val progress: StateFlow<Progress?> = state.asStateFlow()
    private var work: Job? = null

    /** Toutes celles qui restent à compléter, avec ce qu'on en sait. */
    val remaining: Flow<List<IncompleteMedia>> get() = dao.observe()

    /** À proposer une seule fois, hors des réglages. */
    val wasOffered: Boolean get() = preferences.getBoolean(OFFERED, false)
    fun markOffered() = preferences.edit { putBoolean(OFFERED, true) }

    /** Cherche toutes celles qui ne l'ont pas encore été. Interrompue, la recherche reprend où elle en était. */
    fun start(again: Boolean = false): Job {
        work?.takeIf { it.isActive }?.let { return it }
        return scope.launch {
            try {
                if (again) dao.retryNotFound()
                val waiting = dao.observe().first().filter { it.state == null }
                waiting.forEachIndexed { index, media ->
                    state.value = Progress(index, waiting.size)
                    currentCoroutineContext().ensureActive()
                    complete(media)
                }
            } finally {
                thumbnails.clear()
                files.clear()
                state.value = null
            }
        }.also { work = it }
    }

    fun cancel() {
        work?.cancel()
    }

    /** Ce que [choose] a changé, pour pouvoir y revenir juste après. */
    class Choice internal constructor(internal val from: String, val to: String, internal val search: MediaSearchEntity?)

    private val last = MutableStateFlow<Choice?>(null)

    /** Le dernier choix, tant qu'on peut encore l'annuler. */
    val lastChoice: StateFlow<Choice?> = last.asStateFlow()

    /**
     * La personne a reconnu l'original de [file], ou en a choisi un : c'est elle qui sait. Seules les informations sont
     * reprises, sauf si elle veut aussi [withImage]. L'ancienne copie reste alors jusqu'au
     * choix suivant ou au prochain lancement.
     */
    suspend fun choose(file: String, address: String, withImage: Boolean = false) = withContext(Dispatchers.IO) {
        val uri = address.toUri()
        // Une image illisible n'a rien à dire : la photo ne doit pas passer pour complétée.
        PhotoFiles.read(app, uri, THUMBNAIL)
        val info = MediaInfoReader.photo(app, uri)
        // Écrite et relue avant de toucher à quoi que ce soit.
        val kept = if (withImage) app.photos.copyAgain(address) else file
        val before = dao.find(file)
        app.database.withTransaction {
            if (kept != file) {
                dao.renameDay(file, kept)
                dao.renamePeriod(file, kept)
                app.database.tagDao().renameMedia(file, kept)
            }
            complete(kept, info)
            dao.forget(file)
            app.database.mediaInfoDao().deleteOrphanPlaces()
        }
        last.getAndUpdate { Choice(file, kept, before) }?.let { if (it.to != it.from) app.photos.discard(it.from) }
    }

    /** Annule [choice] : la photo redevient à compléter, avec son ancienne image. */
    suspend fun undo(choice: Choice) = withContext(Dispatchers.IO) {
        if (!last.compareAndSet(choice, null)) return@withContext
        app.database.withTransaction {
            if (choice.to != choice.from) {
                dao.renameDay(choice.to, choice.from)
                dao.renamePeriod(choice.to, choice.from)
                app.database.tagDao().renameMedia(choice.to, choice.from)
            }
            // Aucune ligne : la photo a été retirée entre-temps.
            val exists = dao.reopenDay(choice.from) + dao.reopenPeriod(choice.from) > 0
            app.database.mediaInfoDao().delete(choice.from)
            app.database.mediaInfoDao().deletePlace(choice.from)
            app.database.mediaInfoDao().deleteOrphans()
            app.database.mediaInfoDao().deleteOrphanPlaces()
            choice.search?.takeIf { exists }?.let { dao.put(it) }
        }
        app.photos.readPlace(choice.from)
        if (choice.to != choice.from) app.photos.discard(choice.to)
    }

    /** Aucun des candidats n'est le bon. */
    suspend fun reject(media: IncompleteMedia) =
        dao.put(MediaSearchEntity(media.file, SearchState.NOT_FOUND, media.candidates.orEmpty(), SearchReason.REJECTED))

    /** La laisser comme elle est. */
    suspend fun ignore(file: String) = dao.ignore(file)
    suspend fun ignoreNotFound() = dao.ignoreNotFound()

    /** L'image à [address] montre-t-elle la même chose que la copie [file] ? Seulement pour prévenir la personne. */
    suspend fun compare(file: String, address: String): PhotoMatch.Verdict = withContext(Dispatchers.Default) {
        try {
            val search = PhotoSearch(app.photos.file(file))
            val redone = PhotoFiles.read(PhotoFiles.LONGEST) { ByteArrayOutputStream().also { PhotoFiles.reduce(app, address.toUri(), it) }.toByteArray().inputStream() }
            search.verdict(redone)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PhotoMatch.Verdict.OTHER
        }
    }

    private suspend fun save(media: IncompleteMedia, info: MediaInfo) = app.database.withTransaction { complete(media.file, info) }

    /** Dans une transaction. */
    private suspend fun complete(file: String, info: MediaInfo) {
        app.database.mediaInfoDao().save(file, info)
        dao.completeDay(file)
        dao.completePeriod(file)
        dao.forget(file)
    }

    private suspend fun complete(media: IncompleteMedia) {
        val copy = app.photos.file(media.file)
        if (media.duration != null) return completeVideo(media, copy)
        val search = try {
            PhotoSearch(copy)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return dao.put(MediaSearchEntity(media.file, SearchState.NOT_FOUND, reason = SearchReason.UNREADABLE))
        }
        for ((from, to) in windows(media, search.takenAt)) {
            app.photoLibrary.between(from, to).filter { it.duration == null }.let { search.look(it, closely = from != Instant.EPOCH) }
            // Une ressemblante proche dans le temps suffit pour demander : inutile de fouiller toute la galerie.
            if (search.same.isNotEmpty() || search.close.isNotEmpty()) break
        }
        val infos = search.same.associateWith { infoOf(media, it.address) }
        // Plusieurs fois la même image : sans importance si elles disent la même chose.
        val distinct = infos.entries.distinctBy { (_, info) -> info.fields - OF_THE_FILE }
        when {
            distinct.size == 1 -> save(media, distinct.single().value)
            distinct.size > 1 -> ask(media, distinct.map { it.key.address })
            search.close.isNotEmpty() -> ask(media, search.close.sortedBy { it.second }.take(CHOICES).map { it.first.address })
            else -> dao.put(MediaSearchEntity(media.file, SearchState.NOT_FOUND, reason = reasonOf(search)))
        }
    }

    private fun reasonOf(search: PhotoSearch): SearchReason = when {
        app.photoLibrary.access() != PhotoAccess.FULL -> SearchReason.PARTIAL_ACCESS
        search.looked == 0 -> SearchReason.NO_PHOTO
        search.sameShape == 0 -> SearchReason.NO_SAME_SHAPE
        else -> SearchReason.NO_LOOKALIKE
    }

    private suspend fun ask(media: IncompleteMedia, addresses: List<String>) =
        dao.put(MediaSearchEntity(media.file, SearchState.TO_CHOOSE, addresses.joinToString("\n")))

    /** Une vidéo est copiée entière : elle dit tout elle-même, sauf le lieu si Android le cachait ce jour-là. */
    private suspend fun completeVideo(media: IncompleteMedia, copy: File) {
        val own = MediaInfo.of(app.videoReader.fields(copy))
        if (own.place == null) {
            for ((from, to) in windows(media, null)) {
                val original = app.photoLibrary.between(from, to)
                    .find { it.duration != null && it.size == copy.length() && isSameVideo(copy, it.address) } ?: continue
                return save(media, infoOf(media, original.address))
            }
        }
        // Introuvable, il ne manque que le lieu : rien d'autre ne viendrait de la galerie.
        save(media, own)
    }

    private suspend fun isSameVideo(copy: File, address: String): Boolean = try {
        openOriginal(app, address.toUri()).buffered(BUFFER).use { original ->
            copy.inputStream().buffered(BUFFER).use { own -> differences(original, own) <= HIDDEN_BYTES }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** Nombre d'octets différents, sans aller plus loin que ce que peut cacher Android. */
    private suspend fun differences(a: InputStream, b: InputStream): Int {
        var count = 0
        val (left, right) = ByteArray(BUFFER) to ByteArray(BUFFER)
        while (count <= HIDDEN_BYTES) {
            currentCoroutineContext().ensureActive()
            val (read, other) = a.readFully(left) to b.readFully(right)
            if (read != other) return Int.MAX_VALUE
            if (read == 0) break
            for (i in 0 until read) if (left[i] != right[i]) count++
        }
        return count
    }

    private fun InputStream.readFully(buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    private fun infoOf(media: IncompleteMedia, address: String): MediaInfo {
        val uri = address.toUri()
        if (media.duration == null) return MediaInfoReader.photo(app, uri)
        val place = app.videoReader.place(app, uri)
        val fields = app.videoReader.fields(app.photos.file(media.file)) + mapOf(
            MediaInfo.Key.LATITUDE to place?.latitude?.toString(),
            MediaInfo.Key.LONGITUDE to place?.longitude?.toString(),
            MediaInfo.Key.ALTITUDE to place?.altitude?.toString(),
        )
        return MediaInfoReader.video(app, uri, fields)
    }

    /** Où chercher, du plus probable au plus large. Fins non comprises. */
    private fun windows(media: IncompleteMedia, takenAt: LocalDateTime?): List<Pair<Instant, Instant>> {
        fun days(first: LocalDate, last: LocalDate) =
            first.atStartOfDay(ZoneId.systemDefault()).toInstant() to last.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()
        return listOfNotNull(
            // Un jour de marge de chaque côté : la photo a pu être prise dans un autre fuseau.
            takenAt?.toLocalDate()?.let { days(it.minusDays(1), it.plusDays(1)) },
            days(media.first.minusDays(1), media.last.plusDays(8)),
            days(media.first.minusDays(45), media.last.plusDays(90)),
            // En dernier : une photo choisie à la main peut dater de n'importe quand.
            Instant.EPOCH to Instant.ofEpochSecond(FAR),
        )
    }

    /** La comparaison d'une copie à des candidats, qui ne regarde jamais deux fois le même. */
    private inner class PhotoSearch(copy: File) {
        private val bytes = copy.readBytes()
        private val image = PhotoFiles.read(copy, PhotoFiles.LONGEST)
        private val size = image.width to image.height
        private val print = printOf(image)
        private val pixels by lazy { image.pixels() }
        private val body = PhotoMatch.imageBytes(bytes)
        private val seen = mutableSetOf<String>()
        val takenAt: LocalDateTime? = MediaInfo.of(
            mapOf("DateTimeOriginal" to ExifInterface(copy).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)),
        ).takenAt?.first
        val same = mutableListOf<LibraryPhoto>()
        val close = mutableListOf<Pair<LibraryPhoto, Double>>()

        /** Combien de photos différentes ont été regardées, et combien avaient la bonne forme. */
        val looked: Int get() = seen.size
        var sameShape = 0
            private set

        /** [closely] : relire le fichier quand sa vignette ne ressemble à rien. Trop long pour toute la galerie. */
        suspend fun look(candidates: List<LibraryPhoto>, closely: Boolean) {
            for (candidate in candidates) {
                currentCoroutineContext().ensureActive()
                if (!seen.add(candidate.address)) continue
                if (candidate.dimensions?.let { (width, height) -> PhotoMatch.fits(width, height, size, PhotoFiles.LONGEST) } == false) continue
                sameShape++
                if (!resembles(candidate.address, closely)) continue
                val reduced = reduce(candidate.address) ?: continue
                if (body != null && PhotoMatch.imageBytes(reduced).contentEquals(body)) {
                    same += candidate
                    continue
                }
                val redone = try {
                    PhotoFiles.read(PhotoFiles.LONGEST) { reduced.inputStream() }
                } catch (_: Exception) {
                    continue
                }
                val difference = difference(redone)
                when (PhotoMatch.verdict(difference)) {
                    PhotoMatch.Verdict.SAME -> same += candidate
                    PhotoMatch.Verdict.CLOSE -> close += candidate to checkNotNull(difference).mean
                    PhotoMatch.Verdict.OTHER -> Unit
                }
            }
        }

        /**
         * La vignette vient souvent de l'appareil photo lui-même : bandes noires autour d'une photo en 16:9, ou image
         * d'avant une retouche. Elle ne suffit pas à écarter une photo qu'on peut encore relire.
         */
        private suspend fun resembles(address: String, closely: Boolean): Boolean {
            val (small, sameShape) = thumbnailOf(address)
            if (small != null && PhotoMatch.resemblance(print, small) != null) return true
            if (small != null && sameShape && !closely) return false
            return PhotoMatch.resemblance(print, fromFile(address) ?: return false) != null
        }

        private fun thumbnailShape(shape: Float) = abs(shape - size.first.toFloat() / size.second) < SHAPE_MARGIN

        private suspend fun thumbnailOf(address: String): Pair<IntArray?, Boolean> {
            val (small, shape) = thumbnails.getOrPut(address) {
                app.photoLibrary.thumbnail(address, THUMBNAIL).let { it?.let(::printOf) to (it?.let { image -> image.width.toFloat() / image.height } ?: 0f) }
            }
            return small to thumbnailShape(shape)
        }

        private fun difference(redone: Bitmap): PhotoMatch.Difference? =
            if (redone.width to redone.height == size) PhotoMatch.difference(pixels, redone.pixels()) else null

        fun verdict(redone: Bitmap): PhotoMatch.Verdict = PhotoMatch.verdict(difference(redone))

        private fun reduce(address: String): ByteArray? = try {
            ByteArrayOutputStream().also { PhotoFiles.reduce(app, address.toUri(), it) }.toByteArray()
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** Empreintes déjà calculées pendant cette recherche : toute la galerie peut servir pour chaque photo. */
    private val thumbnails = mutableMapOf<String, Pair<IntArray?, Float>>()
    private val files = mutableMapOf<String, Result<IntArray>>()

    private fun fromFile(address: String): IntArray? =
        files.getOrPut(address) { runCatching { printOf(PhotoFiles.read(app, address.toUri(), THUMBNAIL)) } }.getOrNull()

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    private fun printOf(image: Bitmap): IntArray {
        // Une vignette peut être rangée dans la mémoire graphique, illisible point par point.
        val readable = if (image.config == Bitmap.Config.HARDWARE) image.copy(Bitmap.Config.ARGB_8888, false) else image
        // Sur fond blanc, comme la copie : sinon une image transparente ne ressemblerait pas à elle-même.
        val opaque = createBitmap(PhotoMatch.PRINT, PhotoMatch.PRINT)
        Canvas(opaque).run {
            drawColor(Color.WHITE)
            drawBitmap(readable.scale(PhotoMatch.PRINT, PhotoMatch.PRINT), 0f, 0f, null)
        }
        return opaque.pixels()
    }

    private companion object {
        const val OFFERED = "offered"
        const val THUMBNAIL = 128
        const val CHOICES = 4

        /** Écart permis entre les proportions d'une photo et celles de sa vignette, arrondies au point près. */
        const val SHAPE_MARGIN = 0.03f
        const val BUFFER = 64 * 1024

        /** Place que prend un lieu caché par Android dans une vidéo, avec de la marge. */
        const val HIDDEN_BYTES = 4 * 1024

        /** 1er janvier 2100. */
        const val FAR = 4_102_444_800L

        /** Ce qui change d'un fichier à l'autre pour une même photo. */
        val OF_THE_FILE = setOf(MediaInfo.Key.NAME, MediaInfo.Key.GALLERY_DATE, MediaInfo.Key.SIZE)
    }
}
