package fr.timothesandt.pixelyear.ai

import android.graphics.Bitmap
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.TagRanking
import fr.timothesandt.pixelyear.domain.TagRules
import fr.timothesandt.pixelyear.domain.TagVector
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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

private fun File.readVector(): FloatArray {
    val floats = ByteBuffer.wrap(readBytes()).asFloatBuffer()
    return FloatArray(floats.remaining()).also(floats::get)
}

/** À part puis renommé : coupé au milieu, il ne resterait pas un vecteur faux. */
private fun File.writeVector(vector: FloatArray) {
    val staged = File(path + ".part")
    staged.writeBytes(ByteBuffer.allocate(vector.size * Float.SIZE_BYTES).apply { asFloatBuffer().put(vector) }.array())
    staged.renameTo(this)
}

/**
 * L'IA facultative qui classe les tags. Elle tourne sur le téléphone, avec un fichier que la personne télécharge
 * elle-même et donne à l'app. Elle ne fait que proposer un ordre quand on choisit un tag : rien ne s'ajoute sans elle.
 */
class LocalAi(private val app: PixelYearApplication) {
    sealed interface State {
        /** [failure] : pourquoi le dernier fichier n'a pas été pris. */
        data class Absent(val failure: Failure? = null) : State
        data class Importing(val percent: Int) : State
        data class Ready(val bytes: Long) : State
    }

    enum class Failure { NOT_THIS_FILE, NO_ROOM, UNREADABLE }

    private val folder = File(app.filesDir, "ai")
    private val model = File(folder, "model.litertlm")
    private val vectors = File(folder, "photos")
    private val tagVectors = File(folder, "tags")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turn = Mutex()
    private var work: Job? = null
    private val current = MutableStateFlow(if (model.isFile) State.Ready(model.length()) else State.Absent())
    val state: StateFlow<State> = current.asStateFlow()

    /** Remplacés dans les tests. */
    var isSupported: Boolean = LiteRtEmbedder.isSupported()
        internal set
    internal var open: (File) -> Embedder = { LiteRtEmbedder(app, it) }
    internal var expected = Expected(BYTES, SHA_256)

    internal data class Expected(val bytes: Long, val sha256: String)

    /** Copie le fichier à [address], s'il est exactement celui que l'app connaît : ses vecteurs ne valent que pour lui. */
    fun import(address: Uri): Job {
        work?.takeIf { it.isActive }?.let { return it }
        current.value = State.Importing(0)
        return scope.launch {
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
        }.also { work = it }
    }

    fun cancelImport() {
        work?.cancel()
    }

    private suspend fun copy(address: Uri, staged: File): State {
        folder.mkdirs()
        // Le fournisseur ne dit pas toujours la taille : alors la copie le dira.
        sizeOf(address)?.let { if (it != expected.bytes) return State.Absent(Failure.NOT_THIS_FILE) }
        if (StatFs(app.filesDir.path).availableBytes < expected.bytes * 2) return State.Absent(Failure.NO_ROOM)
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
        if (!staged.renameTo(model)) throw IOException("Déplacement refusé")
        return State.Ready(model.length())
    }

    private fun sizeOf(address: Uri): Long? = app.contentResolver.query(address, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
    }

    /** Efface le modèle et tout ce qu'il a calculé. Les tags déjà mis restent. */
    fun delete(): Job = scope.launch {
        turn.withLock {
            folder.deleteRecursively()
            LiteRtEmbedder.folder(app).deleteRecursively()
            current.value = State.Absent()
        }
    }

    private val ranking by lazy { app.assets.open("tag_vectors.bin").use(TagRanking::read) }

    /**
     * Les tags les plus probables pour [text] et les copies [photos], d'abord d'après le texte, puis mieux à chaque photo
     * lue. [known] : ceux de la personne, qui gardent leur nom. Vide sans modèle. Arrêter l'écoute libère la mémoire.
     */
    fun rank(text: String, photos: List<String>, known: List<String>): Flow<List<String>> = flow {
        if (state.value !is State.Ready) return@flow
        turn.withLock {
            if (!model.isFile) return@withLock
            vectors.mkdirs()
            tagVectors.mkdirs()
            open(model).use { embedder ->
                val base = ranking.names.map(TagRules::key).toSet()
                val own = known.filter { TagRules.key(it) !in base }.take(MOST_OWN)
                    .map { TagVector(it, savedTag(it, "texte") { embedder.text(ABOUT + it) }, savedTag(it, "photo") { embedder.text(SHOWN_IN + it) }) }
                val names = known.associateBy(TagRules::key)
                val rankings = mutableListOf<List<String>>()
                suspend fun show() = emit(TagRanking.merge(rankings).map { names[TagRules.key(it)] ?: it.replaceFirstChar(Char::uppercase) })
                if (text.isNotBlank()) {
                    rankings += ranking.forText(embedder.text(ABOUT + text.take(MOST_TEXT)), own)
                    show()
                }
                for (name in photos.take(MOST_PHOTOS)) {
                    currentCoroutineContext().ensureActive()
                    rankings += ranking.forPhoto(vectorOf(name, embedder) ?: continue, own)
                    show()
                }
            }
        }
    }.flowOn(Dispatchers.Default.limitedParallelism(1))

    /** Calculé une fois par photo, puis relu : c'est le plus long. */
    private suspend fun vectorOf(name: String, embedder: Embedder): FloatArray? {
        val saved = File(vectors, "$name.vec")
        if (saved.isFile) return saved.readVector()
        val image = app.photos.load(name, PHOTO_SIDE) ?: return null
        val jpeg = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        return embedder.photo(jpeg).also(saved::writeVector)
    }

    /** Un tag de la personne ne dépend que de son nom : calculé une fois, lui aussi. Le nom devient celui d'un fichier. */
    private suspend fun savedTag(name: String, kind: String, compute: () -> FloatArray): FloatArray {
        currentCoroutineContext().ensureActive()
        val saved = File(tagVectors, "${UUID.nameUUIDFromBytes(name.toByteArray())}-$kind.vec")
        return if (saved.isFile) saved.readVector() else compute().also(saved::writeVector)
    }

    /** Oublie les photos que l'app n'a plus. */
    fun forgetAllBut(files: Set<String>) {
        vectors.listFiles().orEmpty().filter { it.name.removeSuffix(".vec") !in files }.forEach { it.delete() }
    }

    companion object {
        /** EmbeddingGemma 2, textes et images (Apache 2.0). Révision fixée : une autre demanderait de refaire `tag_vectors.bin`. */
        const val FILE = "embeddinggemma-2-text-vision-440m.litertlm"
        const val PAGE = "https://huggingface.co/litert-community/embeddinggemma-2-text-vision-440m-litert-lm"
        const val DOWNLOAD = "$PAGE/resolve/538e6574db281b4fe17993a3212f10c73bd678c6/$FILE?download=true"
        const val BYTES = 387_710_976L
        private const val SHA_256 = "92dcbea108899e5d6e30d919b0744f90d9967e80c67a4ab5503ac16d54f62eb0"

        // Ce que le modèle attend devant chaque texte : les mêmes mots que pendant les mesures.
        private const val ABOUT = "title: none | text: "
        private const val SHOWN_IN = "task: search result | query: une photo de "
        private const val MOST_TEXT = 2_000
        private const val MOST_PHOTOS = 6
        private const val MOST_OWN = 60
        private const val PHOTO_SIDE = 768
        private const val BUFFER = 256 * 1024
    }
}
