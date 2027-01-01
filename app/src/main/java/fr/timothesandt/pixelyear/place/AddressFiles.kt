package fr.timothesandt.pixelyear.place

import android.content.Context
import android.net.Uri
import android.os.StatFs
import fr.timothesandt.pixelyear.domain.AddressIndex
import fr.timothesandt.pixelyear.domain.Place
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.util.zip.GZIPInputStream

/** Les adresses gardées sur le téléphone, un fichier par département, donnés par la personne. Rien ne sort jamais. */
class AddressFiles(private val context: Context) {
    data class Department(val code: String, val count: Int, val bytes: Long)
    enum class Failure { NOT_ADDRESSES, TOO_MANY, NO_ROOM, UNREADABLE }

    /** [busy] : un fichier arrive. [failure] : pourquoi le dernier n'a pas été pris. */
    data class State(val departments: List<Department> = emptyList(), val busy: Boolean = false, val failure: Failure? = null)

    private val folder = File(context.filesDir, "addresses")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    /** Ouverts une fois : Android n'en lit que les pages utiles. */
    @Volatile
    private var open: Map<String, AddressIndex> = read()
    private val current = MutableStateFlow(State(departments()))
    val state: StateFlow<State> = current.asStateFlow()

    private fun read(): Map<String, AddressIndex> = folder.listFiles().orEmpty().filter { it.extension == EXTENSION }.sortedBy { it.name }.mapNotNull { file ->
        try {
            file.nameWithoutExtension to RandomAccessFile(file, "r").use { AddressIndex(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())) }
        } catch (_: IOException) {
            null
        }
    }.toMap()

    private fun departments() = open.map { (code, index) -> Department(code, index.size, file(code).length()) }
    private fun file(code: String) = File(folder, "$code.$EXTENSION")

    suspend fun find(place: Place): String? = withContext(Dispatchers.IO) { open.values.mapNotNull { it.nearest(place) }.minByOrNull { it.distance }?.text }

    /** Lit le fichier à [address], compressé ou non. Un département déjà là est remplacé. */
    fun import(address: Uri): Job {
        work?.takeIf { it.isActive }?.let { return it }
        current.value = State(departments(), busy = true)
        return scope.launch {
            var failure: Failure? = null
            val staged = File(folder, "arrivant")
            try {
                folder.mkdirs()
                val input = context.contentResolver.openInputStream(address) ?: throw IOException("Pas de flux")
                val (built, write) = input.use { stream -> AddressIndex.build(plain(stream).bufferedReader()) { ensureActive() } }
                if (StatFs(context.filesDir.path).availableBytes < ROOM) {
                    failure = Failure.NO_ROOM
                } else {
                    DataOutputStream(staged.outputStream().buffered(BUFFER)).use(write)
                    if (!staged.renameTo(file(built.department))) throw IOException("Déplacement refusé")
                    open = read()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: AddressIndex.NotAddresses) {
                failure = Failure.NOT_ADDRESSES
            } catch (_: AddressIndex.TooMany) {
                failure = Failure.TOO_MANY
            } catch (_: Exception) {
                failure = Failure.UNREADABLE
            } catch (_: OutOfMemoryError) {
                failure = Failure.TOO_MANY
            } finally {
                staged.delete()
                current.value = State(departments(), failure = failure)
            }
        }.also { work = it }
    }

    /** Certains navigateurs décompressent le fichier en le téléchargeant, sans changer son nom. */
    private fun plain(input: InputStream): InputStream {
        val buffered = BufferedInputStream(input, BUFFER)
        buffered.mark(2)
        val isZipped = buffered.read() == 0x1F && buffered.read() == 0x8B
        buffered.reset()
        return if (isZipped) GZIPInputStream(buffered, BUFFER) else buffered
    }

    fun cancelImport() {
        work?.cancel()
    }

    /** Les adresses déjà trouvées restent. */
    fun delete(code: String): Job = scope.launch {
        file(code).delete()
        open = read()
        current.value = State(departments())
    }

    companion object {
        /** Base Adresse Nationale, Licence Ouverte 2.0. */
        const val PAGE = "https://adresse.data.gouv.fr/data/ban/adresses/latest/csv/"
        private const val EXTENSION = "adr"
        private const val ROOM = 200_000_000L
        private const val BUFFER = 64 * 1024
    }
}
