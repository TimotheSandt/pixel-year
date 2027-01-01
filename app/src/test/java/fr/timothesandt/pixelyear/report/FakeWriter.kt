package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.ai.Writer

/** Répond ce qu'on lui dit, et retient ce qui lui est demandé. */
class FakeWriter(private val answer: (given: String) -> String) : Writer {
    val asked = mutableListOf<String>()
    var closed = 0
    override fun write(rules: String, message: String, seed: Int): String {
        asked += message
        return answer(message.lineSequence().first { it.startsWith("Phrases : ") || it.startsWith("Faits : ") }.substringAfter(" : "))
    }
    override fun close() {
        closed++
    }

    companion object {
        /** Recopie les phrases de l'app : toujours juste. */
        val COPY: (String) -> String = { it }
    }
}
