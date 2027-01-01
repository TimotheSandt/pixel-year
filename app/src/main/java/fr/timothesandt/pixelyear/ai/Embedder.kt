package fr.timothesandt.pixelyear.ai

import android.content.Context
import android.os.Build
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.InputData
import fr.timothesandt.pixelyear.domain.TagRanking
import java.io.File

/** Le modèle, chargé en mémoire : environ 1 Go. À fermer dès qu'il ne sert plus. Remplacé dans les tests. */
interface Embedder : AutoCloseable {
    fun text(text: String): FloatArray

    /** [jpeg] : une image réduite. */
    fun photo(jpeg: ByteArray): FloatArray
}

class LiteRtEmbedder(context: Context, model: File) : Embedder {
    private val engine = EmbeddingEngine(
        EmbeddingEngineConfig(
            modelPath = model.path,
            backend = Backend.CPU(),
            visionBackend = Backend.CPU(),
            cacheDir = folder(context).apply { mkdirs() }.path,
        ),
    )

    init {
        try {
            engine.initialize()
        } catch (e: Exception) {
            engine.close()
            throw e
        }
    }

    override fun text(text: String): FloatArray = compute(InputData.Text(text))
    override fun photo(jpeg: ByteArray): FloatArray = compute(InputData.Image(jpeg))

    private fun compute(input: InputData): FloatArray = TagRanking.normalize(engine.computeEmbedding(listOf(input)).embedding)

    override fun close() = engine.close()

    companion object {
        /** Fichiers de travail du moteur, aussi gros que le modèle : Android peut les effacer, il les refait. */
        fun folder(context: Context) = File(context.cacheDir, "ai")

        fun isSupported(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
    }
}
