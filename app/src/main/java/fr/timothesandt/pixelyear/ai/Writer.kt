package fr.timothesandt.pixelyear.ai

import android.content.Context
import android.os.Build
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File

/** Le modèle qui écrit, chargé en mémoire : environ 2 Go. À fermer dès qu'il ne sert plus. Remplacé dans les tests. */
interface Writer : AutoCloseable {
    /** Une réponse à [message], sans mémoire de la précédente. [seed] : une autre donne un autre texte. */
    fun write(rules: String, message: String, seed: Int): String
}

class LiteRtWriter(context: Context, model: File) : Writer {
    private val engine = Engine(
        EngineConfig(modelPath = model.path, backend = Backend.CPU(), maxNumTokens = 2048, cacheDir = folder(context).apply { mkdirs() }.path),
    )

    init {
        try {
            engine.initialize()
        } catch (e: Exception) {
            engine.close()
            throw e
        }
    }

    override fun write(rules: String, message: String, seed: Int): String = engine.createConversation(
        ConversationConfig(
            systemInstruction = Contents.of(rules),
            samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = TEMPERATURE, seed = seed),
            maxOutputToken = LONGEST,
            thinkingConfig = ThinkingConfig(enableThinking = false),
        ),
    ).use { conversation ->
        conversation.sendMessage(message).contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }.trim()
    }

    override fun close() = engine.close()

    companion object {
        private const val TEMPERATURE = 0.7
        private const val LONGEST = 200

        /** Fichiers de travail du moteur, près de 1 Go : Android peut les effacer, il les refait. */
        fun folder(context: Context) = File(context.cacheDir, "writer")

        /** Le modèle ne tient pas dans un processus 32 bits. */
        fun isSupported(): Boolean = Build.SUPPORTED_64_BIT_ABIS.any { it == "arm64-v8a" || it == "x86_64" }
    }
}
