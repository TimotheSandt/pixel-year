package fr.timothesandt.pixelyear.ai

import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import fr.timothesandt.pixelyear.PixelYearApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Un modèle précis, à cette révision précise. L'app ne télécharge rien : elle donne [download] au navigateur.
 * [working] : ce que le moteur écrit à côté quand il s'en sert.
 */
data class KnownModel(val file: String, val page: String, val download: String, val bytes: Long, val sha256: String, val working: Long) {
    /** Place libre qu'il faut pour le prendre, sans compter le fichier téléchargé. */
    val room: Long get() = bytes + working
}

/**
 * La copie que l'app garde d'un modèle téléchargé par la personne, dans [folder]. Seul le fichier attendu est accepté,
 * vérifié jusqu'au dernier octet. Jamais dans l'export.
 */
class ModelFile(private val app: PixelYearApplication, private val folder: File, known: KnownModel) {
    sealed interface State {
        /** [failure] : pourquoi le dernier fichier n'a pas été pris. */
        data class Absent(val failure: Failure? = null) : State
        data class Importing(val percent: Int) : State
        data class Ready(val bytes: Long) : State
    }

    enum class Failure { NOT_THIS_FILE, NO_ROOM, UNREADABLE }

    val file = File(folder, "model.litertlm")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null
    private val current = MutableStateFlow(if (file.isFile) State.Ready(file.length()) else State.Absent())
    val state: StateFlow<State> = current.asStateFlow()

    /** À prendre pour se servir du modèle : il ne peut alors ni changer, ni disparaître, ni être ouvert deux fois. */
    val turn = Mutex()

    /** Remplacé dans les tests. */
    internal var expected = known

    fun import(address: Uri): Job {
        work?.takeIf { it.isActive }?.let { return it }
        current.value = State.Importing(0)
        // Retenu avant de commencer : annuler tout de suite marche aussi.
        return scope.launch(start = CoroutineStart.LAZY) {
            val staged = File(folder, "arrivant")
            try {
                current.value = turn.withLock { copy(address, staged) }
            } catch (e: CancellationException) {
                current.value = State.Absent()
                throw e
            } catch (_: Exception) {
                current.value = State.Absent(Failure.UNREADABLE)
            } finally {
                staged.delete()
            }
        }.also {
            work = it
            it.start()
        }
    }

    fun cancelImport() {
        work?.cancel()
    }

    private suspend fun copy(address: Uri, staged: File): State {
        folder.mkdirs()
        // Le fournisseur ne dit pas toujours la taille : alors la copie le dira.
        sizeOf(address)?.let { if (it != expected.bytes) return State.Absent(Failure.NOT_THIS_FILE) }
        if (StatFs(app.filesDir.path).availableBytes < expected.room) return State.Absent(Failure.NO_ROOM)
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        (app.contentResolver.openInputStream(address) ?: throw IOException("Pas de flux")).use { input ->
            staged.outputStream().use { output ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > expected.bytes) return State.Absent(Failure.NOT_THIS_FILE)
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                    current.value = State.Importing((total * 100 / expected.bytes).toInt())
                }
            }
        }
        val sum = digest.digest().joinToString("") { "%02x".format(it) }
        if (total != expected.bytes || sum != expected.sha256) return State.Absent(Failure.NOT_THIS_FILE)
        if (!staged.renameTo(file)) throw IOException("Déplacement refusé")
        return State.Ready(file.length())
    }

    private fun sizeOf(address: Uri): Long? = app.contentResolver.query(address, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
    }

    /** L'efface, avec tout ce que son dossier et [others] contiennent. */
    fun delete(vararg others: File): Job = scope.launch {
        turn.withLock {
            folder.deleteRecursively()
            others.forEach { it.deleteRecursively() }
            current.value = State.Absent()
        }
    }

    private companion object {
        const val BUFFER = 256 * 1024
    }
}
