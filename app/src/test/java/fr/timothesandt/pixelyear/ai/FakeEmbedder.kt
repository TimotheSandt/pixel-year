package fr.timothesandt.pixelyear.ai

import java.io.File
import java.security.MessageDigest

/** Répond ce qu'on lui dit, et compte ce qui lui est demandé. */
class FakeEmbedder(private val answer: (String) -> FloatArray, private val photo: () -> FloatArray = { FloatArray(768) { 0f } }) : Embedder {
    val texts = mutableListOf<String>()
    var photos = 0
    var closed = 0
    override fun text(text: String): FloatArray = answer(text).also { texts += text }
    override fun photo(jpeg: ByteArray): FloatArray = photo().also { photos++ }
    override fun close() {
        closed++
    }
}

/** L'app attend [content] à la place du vrai modèle. */
internal fun ModelFile.expect(content: File) {
    val bytes = content.readBytes()
    expected = expected.copy(working = 0, bytes = bytes.size.toLong(), sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
}
