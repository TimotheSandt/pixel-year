package fr.timothesandt.pixelyear.place

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.DetailedMap
import fr.timothesandt.pixelyear.domain.DownloadRules
import fr.timothesandt.pixelyear.domain.MapBounds
import fr.timothesandt.pixelyear.domain.RegionRules
import fr.timothesandt.pixelyear.download.DownloadFailure
import fr.timothesandt.pixelyear.download.Installer
import fr.timothesandt.pixelyear.download.Mover
import fr.timothesandt.pixelyear.photo.Copying
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/** Une carte détaillée gardée sur le téléphone. [land] : les zones qu'elle couvre vraiment. */
data class Region(val file: File, val name: String, val bytes: Long, val bounds: MapBounds, val land: List<MapBounds>)

/** Pourquoi un fichier n'a pas été ajouté. */
enum class RegionFailure { UNREADABLE, NOT_A_MAP, NO_ROOM }

/**
 * Les cartes détaillées que la personne a demandées, au format MBTiles et au schéma Shortbread. Copiées
 * dans l'app, car la carte ne sait pas lire l'adresse d'un autre dossier. Jamais dans l'export.
 */
class Regions(private val app: PixelYearApplication) : Installer {
    private val folder = File(app.filesDir, "regions")
    private val names = app.getSharedPreferences("regions", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turn = Mutex()
    private val state = MutableStateFlow<List<Region>?>(null)
    private val progress = MutableStateFlow<Copying?>(null)
    private val failed = MutableStateFlow<RegionFailure?>(null)

    /** Nul tant que le dossier n'a pas été lu. */
    val all: StateFlow<List<Region>?> = state.asStateFlow()
    val copying: StateFlow<Copying?> = progress.asStateFlow()

    /** Pourquoi le dernier ajout a échoué, jusqu'au suivant. */
    val failure: StateFlow<RegionFailure?> = failed.asStateFlow()

    @Volatile
    private var copy: Job? = null

    /** Lit le dossier, une fois, et efface ce qu'une copie interrompue a laissé. */
    fun load(): Job = scope.launch { turn.withLock { loadNow() } }

    private fun loadNow() {
        if (state.value != null) return
        val files = folder.listFiles().orEmpty()
        // Sauf un téléchargement dont le rangement a été coupé : il sera repris.
        files.filter { it.extension != EXTENSION && it.extension != MOVING }.forEach { it.delete() }
        state.value = files.filter { it.extension == EXTENSION }.mapNotNull(::read).sortedBy { it.name }
    }

    /** Copie le fichier à l'adresse [from]. Quitter l'écran ne l'arrête pas. */
    fun add(from: Uri): Job = scope.launch {
        turn.withLock {
            loadNow()
            failed.value = null
            val work = scope.async { bring(from) }
            copy = work
            try {
                failed.value = work.await()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
            } finally {
                copy = null
                progress.value = null
            }
        }
    }

    fun cancel() {
        copy?.cancel()
    }

    fun delete(region: Region): Job = scope.launch { turn.withLock { erase(region) } }

    private fun erase(region: Region) {
        // Vidé d'abord : si la bibliothèque de la carte le tenait encore ouvert, sa place ne serait pas rendue.
        try {
            region.file.outputStream().close()
        } catch (_: IOException) {
            // Il n'est peut-être déjà plus là : l'effacer suffit.
        }
        region.file.delete()
        names.edit { remove(region.file.name) }
        state.value = state.value.orEmpty().filter { it.file != region.file }
    }

    /** Nul si tout s'est bien passé. */
    private suspend fun bring(from: Uri): RegionFailure? {
        val (shown, size) = describe(from)
        if (size != null && size > app.photos.room()) return RegionFailure.NO_ROOM
        folder.mkdirs()
        val part = File(folder, "${UUID.randomUUID()}.part")
        try {
            val input = app.contentResolver.openInputStream(from) ?: return RegionFailure.UNREADABLE
            input.use { copyTo(part, it, size)?.let { refused -> return refused } }
            // À défaut, certaines applications mettent le nom du fichier dans son adresse.
            val named = shown ?: from.lastPathSegment?.takeIf { it.endsWith(".$EXTENSION") }
            return if (keep(part, named?.let(RegionRules::nameOf))) null else RegionFailure.NOT_A_MAP
        } catch (_: FileNotFoundException) {
            return RegionFailure.UNREADABLE
        } catch (_: IOException) {
            return if (app.photos.room() == 0L) RegionFailure.NO_ROOM else RegionFailure.UNREADABLE
        } catch (_: SecurityException) {
            return RegionFailure.UNREADABLE
        } finally {
            part.delete()
        }
    }

    /** Garde [part] sous le nom [name] si c'est bien une carte. [id] : le téléchargement dont elle vient. */
    private fun keep(part: File, name: String?, id: String? = null): Boolean {
        val kept = File(folder, "${UUID.randomUUID()}.$EXTENSION")
        if (read(part) == null) return false
        // Avant le renommage : coupé entre les deux, on saura que c'est fait.
        names.edit(commit = true) {
            putString(kept.name, name)
            if (id != null) putString(DONE + id, kept.name)
        }
        if (!part.renameTo(kept)) return false
        val added = checkNotNull(read(kept))
        // La même région, prise à nouveau, remplace l'ancienne.
        state.value.orEmpty().filter { it.name == added.name }.forEach(::erase)
        state.value = (state.value.orEmpty() + added).sortedBy { it.name }
        return true
    }

    override fun owns(id: String): Boolean = id.startsWith(DetailedMap.PREFIX)

    /** Sans empreinte publiée pour ces fichiers, c'est leur contenu qui est vérifié. */
    override suspend fun install(id: String, file: File): DownloadFailure? = turn.withLock {
        loadNow()
        folder.mkdirs()
        val part = partOf(id)
        // L'app s'est arrêtée juste après l'avoir rangée.
        if (!file.exists() && !part.exists() && names.getString(DONE + id, null)?.let { File(folder, it).exists() } == true) return@withLock null
        Mover.move(file, part, DownloadRules.PIECE)
        val name = app.downloadLists.maps.find { it.id == id }?.name
        if (keep(part, name, id)) null else DownloadFailure.WRONG_FILE.also { part.delete() }
    }

    private fun partOf(id: String) = File(folder, "${RegionRules.fileNameOf(id)}.$MOVING")

    override suspend fun discard(id: String) = turn.withLock {
        partOf(id).delete()
        Unit
    }

    /** S'arrête dès le début si ce n'est pas le bon format, et avant de remplir le téléphone si la taille était inconnue. */
    private suspend fun copyTo(target: File, input: InputStream, size: Long?): RegionFailure? {
        target.outputStream().use { output ->
            val buffer = ByteArray(BUFFER)
            var done = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.readNBytesInto(buffer)
                if (done == 0L && !RegionRules.isSqlite(buffer.copyOf(minOf(read, RegionRules.HEADER_SIZE)))) return RegionFailure.NOT_A_MAP
                if (read == 0) return null
                if (size == null && read > app.photos.room()) return RegionFailure.NO_ROOM
                output.write(buffer, 0, read)
                done += read
                progress.value = Copying(done, size ?: 0)
            }
        }
    }

    /** Remplit [buffer] autant que possible : un flux peut ne donner que quelques octets à la fois. */
    private fun InputStream.readNBytesInto(buffer: ByteArray): Int {
        var filled = 0
        while (filled < buffer.size) {
            val read = read(buffer, filled, buffer.size - filled)
            if (read < 0) break
            filled += read
        }
        return filled
    }

    private fun describe(from: Uri): Pair<String?, Long?> = try {
        app.contentResolver.query(from, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (!it.moveToFirst()) null else it.text(OpenableColumns.DISPLAY_NAME) to it.text(OpenableColumns.SIZE)?.toLongOrNull()?.takeIf { size -> size > 0 }
        }
    } catch (_: SecurityException) {
        null
    } ?: (null to null)

    private fun Cursor.text(column: String): String? = getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getString)

    /** Ce que [file] contient, ou nul si la carte ne pourrait pas s'en servir. */
    private fun read(file: File): Region? = try {
        // Sans le quatrième argument, Android effacerait lui-même un fichier qu'il trouve abîmé.
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS) {}.use { base ->
            val metadata = base.rawQuery("SELECT * FROM metadata", null).use { rows ->
                // Lus ainsi par la carte, qui ne supporte ni un autre ordre ni une valeur absente.
                if (rows.columnNames.toList() != listOf("name", "value")) return null
                buildMap { while (rows.moveToNext()) put(rows.getString(0) ?: return null, rows.getString(1) ?: return null) }
            }
            val bounds = RegionRules.boundsOf(metadata) ?: return null
            val tiles = base.rawQuery("SELECT tile_column, tile_row FROM tiles WHERE zoom_level = ${RegionRules.LAND_ZOOM}", null).use { rows ->
                buildList { while (rows.moveToNext()) add(rows.getInt(0) to rows.getInt(1)) }
            }
            val readable = base.rawQuery("SELECT 1 FROM tiles WHERE tile_data IS NOT NULL LIMIT 1", null).use { it.moveToFirst() }
            if (!readable) return null
            Region(file, names.getString(file.name, null) ?: file.nameWithoutExtension.take(8), file.length(), bounds, RegionRules.landOf(tiles))
        }
    } catch (_: RuntimeException) {
        // Fichier abîmé, ou valeur d'un autre type que prévu : les autres régions et la carte n'en dépendent pas.
        null
    }

    private companion object {
        const val EXTENSION = "mbtiles"
        const val MOVING = "range"
        const val DONE = "fait:"
        const val BUFFER = 1 shl 20
    }
}
