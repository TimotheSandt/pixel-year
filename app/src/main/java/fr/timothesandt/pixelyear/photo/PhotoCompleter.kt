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
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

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
    fun start(everywhere: Boolean = false): Job {
        work?.takeIf { it.isActive }?.let { return it }
        return scope.launch {
            try {
                if (everywhere) dao.retryNotFound()
                val waiting = dao.observe().first().filter { it.state == null }
                waiting.forEachIndexed { index, media ->
                    state.value = Progress(index, waiting.size)
                    currentCoroutineContext().ensureActive()
                    complete(media, everywhere)
                }
            } finally {
                state.value = null
            }
        }.also { work = it }
    }

    fun cancel() {
        work?.cancel()
    }

    /** La personne a reconnu l'original. */
    suspend fun choose(media: IncompleteMedia, address: String) = save(media, infoOf(media, address))

    /** Aucun des candidats n'est le bon. */
    suspend fun reject(media: IncompleteMedia) = dao.put(MediaSearchEntity(media.file, SearchState.NOT_FOUND))

    suspend fun ignoreNotFound() = dao.ignoreNotFound()

    private suspend fun save(media: IncompleteMedia, info: MediaInfo) = app.database.withTransaction {
        app.database.mediaInfoDao().save(media.file, info)
        dao.completeDay(media.file)
        dao.completePeriod(media.file)
        dao.forget(media.file)
    }

    private suspend fun complete(media: IncompleteMedia, everywhere: Boolean) {
        val copy = app.photos.file(media.file)
        if (media.duration != null) return completeVideo(media, copy, everywhere)
        val search = try {
            PhotoSearch(copy)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return dao.put(MediaSearchEntity(media.file, SearchState.NOT_FOUND))
        }
        for ((from, to) in windows(media, search.takenAt, everywhere)) {
            app.photoLibrary.between(from, to).filter { it.duration == null }.let { search.look(it) }
            if (search.same.isNotEmpty()) break
        }
        val infos = search.same.associateWith { infoOf(media, it.address) }
        // Plusieurs fois la même image : sans importance si elles disent la même chose.
        val distinct = infos.entries.distinctBy { (_, info) -> info.fields - OF_THE_FILE }
        when {
            distinct.size == 1 -> save(media, distinct.single().value)
            distinct.size > 1 -> ask(media, distinct.map { it.key.address })
            search.close.isNotEmpty() -> ask(media, search.close.sortedBy { it.second }.take(CHOICES).map { it.first.address })
            else -> dao.put(MediaSearchEntity(media.file, SearchState.NOT_FOUND))
        }
    }

    private suspend fun ask(media: IncompleteMedia, addresses: List<String>) =
        dao.put(MediaSearchEntity(media.file, SearchState.TO_CHOOSE, addresses.joinToString("\n")))

    /** Une vidéo est copiée entière : elle dit tout elle-même, sauf le lieu si Android le cachait ce jour-là. */
    private suspend fun completeVideo(media: IncompleteMedia, copy: File, everywhere: Boolean) {
        val own = MediaInfo.of(app.videoReader.fields(copy))
        if (own.place == null) {
            for ((from, to) in windows(media, null, everywhere)) {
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
    private fun windows(media: IncompleteMedia, takenAt: LocalDateTime?, everywhere: Boolean): List<Pair<Instant, Instant>> {
        fun days(first: LocalDate, last: LocalDate) =
            first.atStartOfDay(ZoneId.systemDefault()).toInstant() to last.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()
        return listOfNotNull(
            // Un jour de marge de chaque côté : la photo a pu être prise dans un autre fuseau.
            takenAt?.toLocalDate()?.let { days(it.minusDays(1), it.plusDays(1)) },
            days(media.first.minusDays(1), media.last.plusDays(8)),
            days(media.first.minusDays(45), media.last.plusDays(90)),
            (Instant.EPOCH to Instant.ofEpochSecond(FAR)).takeIf { everywhere },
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

        suspend fun look(candidates: List<LibraryPhoto>) {
            for (candidate in candidates) {
                currentCoroutineContext().ensureActive()
                if (!seen.add(candidate.address)) continue
                if (candidate.dimensions?.let { (width, height) -> PhotoMatch.fits(width, height, size, PhotoFiles.LONGEST) } == false) continue
                val small = app.photoLibrary.thumbnail(candidate.address, THUMBNAIL) ?: continue
                PhotoMatch.resemblance(print, printOf(small)) ?: continue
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
                if (redone.width to redone.height != size) continue
                val difference = PhotoMatch.difference(pixels, redone.pixels())
                when (PhotoMatch.verdict(difference)) {
                    PhotoMatch.Verdict.SAME -> same += candidate
                    PhotoMatch.Verdict.CLOSE -> close += candidate to checkNotNull(difference).mean
                    PhotoMatch.Verdict.OTHER -> Unit
                }
            }
        }

        private fun reduce(address: String): ByteArray? = try {
            ByteArrayOutputStream().also { PhotoFiles.reduce(app, address.toUri(), it) }.toByteArray()
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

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
        const val BUFFER = 64 * 1024

        /** Place que prend un lieu caché par Android dans une vidéo, avec de la marge. */
        const val HIDDEN_BYTES = 4 * 1024

        /** 1er janvier 2100. */
        const val FAR = 4_102_444_800L

        /** Ce qui change d'un fichier à l'autre pour une même photo. */
        val OF_THE_FILE = setOf(MediaInfo.Key.NAME, MediaInfo.Key.GALLERY_DATE, MediaInfo.Key.SIZE)
    }
}
