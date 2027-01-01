package fr.timothesandt.pixelyear.ai

import android.graphics.Bitmap
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.TagRanking
import fr.timothesandt.pixelyear.domain.TagRules
import fr.timothesandt.pixelyear.domain.TagVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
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
    private val folder = File(app.filesDir, "ai")
    val model = ModelFile(app, folder, MODEL)
    private val vectors = File(folder, "photos")
    private val tagVectors = File(folder, "tags")

    /** Remplacés dans les tests. */
    var isSupported: Boolean = LiteRtEmbedder.isSupported()
        internal set
    internal var open: (File) -> Embedder = { LiteRtEmbedder(app, it) }

    /** Efface le modèle et tout ce qu'il a calculé. Les tags déjà mis restent. */
    fun delete(): Job = model.delete(LiteRtEmbedder.folder(app))

    private val ranking by lazy { app.assets.open("tag_vectors.bin").use(TagRanking::read) }

    /**
     * Les tags les plus probables pour [text] et les copies [photos], d'abord d'après le texte, puis mieux à chaque photo
     * lue. [known] : ceux de la personne, qui gardent leur nom. Vide sans modèle. Arrêter l'écoute libère la mémoire.
     */
    fun rank(text: String, photos: List<String>, known: List<String>): Flow<List<String>> = flow {
        if (model.state.value !is ModelFile.State.Ready) return@flow
        model.turn.withLock {
            if (!model.file.isFile) return@withLock
            vectors.mkdirs()
            tagVectors.mkdirs()
            open(model.file).use { embedder ->
                val base = ranking.names.map(TagRules::key).toSet()
                val own = known.filter { TagRules.key(it) !in base }.take(MOST_OWN)
                    .map { TagVector(it, savedText(ABOUT + it, embedder), savedText(SHOWN_IN + it, embedder)) }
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

    /** Un tag de la personne ne dépend que de son nom et de la phrase autour : calculé une fois, lui aussi. */
    private suspend fun savedText(phrase: String, embedder: Embedder): FloatArray {
        currentCoroutineContext().ensureActive()
        val saved = File(tagVectors, "${UUID.nameUUIDFromBytes(phrase.toByteArray())}.vec")
        return if (saved.isFile) saved.readVector() else embedder.text(phrase).also(saved::writeVector)
    }

    /** Oublie les photos que l'app n'a plus. */
    fun forgetAllBut(files: Set<String>) {
        vectors.listFiles().orEmpty().filter { it.name.removeSuffix(".vec") !in files }.forEach { it.delete() }
    }

    companion object {
        private const val FILE = "embeddinggemma-2-text-vision-440m.litertlm"
        private const val PAGE = "https://huggingface.co/litert-community/embeddinggemma-2-text-vision-440m-litert-lm"

        /** EmbeddingGemma 2, textes et images (Apache 2.0). Révision fixée : une autre demanderait de refaire `tag_vectors.bin`. */
        val MODEL = KnownModel(
            FILE, PAGE, "$PAGE/resolve/538e6574db281b4fe17993a3212f10c73bd678c6/$FILE?download=true",
            bytes = 387_710_976, sha256 = "92dcbea108899e5d6e30d919b0744f90d9967e80c67a4ab5503ac16d54f62eb0", working = 400_000_000,
        )

        // Ce que le modèle attend devant chaque texte : les mêmes mots que pendant les mesures.
        private const val ABOUT = "title: none | text: "
        private const val SHOWN_IN = "task: search result | query: une photo de "
        private const val MOST_TEXT = 2_000
        private const val MOST_PHOTOS = 6
        private const val MOST_OWN = 60
        private const val PHOTO_SIDE = 768
    }
}
