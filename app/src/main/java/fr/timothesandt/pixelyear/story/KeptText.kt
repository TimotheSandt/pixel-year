package fr.timothesandt.pixelyear.story

/**
 * Un morceau du récap gardé, tel qu'on peut le corriger. [id] : la story de l'app que [text] accompagne, [QUESTION] pour celle de
 * la fin, ou nul si l'IA l'a rédigé en entier. [marks] : ses repères, que la personne ne voit jamais.
 */
data class KeptPart(val id: String?, val title: String?, val text: String, val marks: List<String>) {
    companion object {
        const val QUESTION = "question"
    }
}

/** Le texte écrit par [tell] : une story par paragraphe, avec ses repères. Un ancien rapport n'en a aucun. */
object KeptText {
    private val mark = Regex("""^\[[^\[\]]+]$""")
    private val blank = Regex("""\n\s*\n""")
    private const val TITLE = "## "
    private const val BEGIN = "[${StoryReader.START}]"

    /** Nul pour un texte tout simple : il se montre et se corrige tel quel. */
    fun read(text: String): List<KeptPart>? {
        val parts = text.split(blank).map { block ->
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val marks = lines.filter { mark.matches(it) }
            val first = marks.firstOrNull()?.takeIf { it == lines.first() }?.removeSurrounding("[", "]")?.takeIf { it != StoryReader.START }
            KeptPart(first, lines.find { it.startsWith(TITLE) }?.removePrefix(TITLE), lines.filterNot { it.startsWith(TITLE) || mark.matches(it) }.joinToString(" "), marks)
        }
        return parts.takeIf { all -> all.any { it.marks.isNotEmpty() } }
    }

    /** Un texte vidé disparaît : une story de l'app reste alors sans phrase, une story rédigée s'en va. */
    fun write(parts: List<KeptPart>): String = parts.mapNotNull { part ->
        val (title, text) = part.title?.let(::tidy)?.takeIf { it.isNotEmpty() } to tidy(part.text)
        when {
            part.id == null && text.isEmpty() || part.id == KeptPart.QUESTION && text.isEmpty() -> null
            part.id != null -> (part.marks + text).filter { it.isNotEmpty() }.joinToString("\n")
            else -> (listOfNotNull(BEGIN, title?.let { TITLE + it }, text) + (part.marks - BEGIN)).joinToString("\n")
        }
    }.joinToString("\n\n")

    /** Rien de tapé ne peut passer pour un repère. */
    private fun tidy(typed: String) = StoryReader.clean(typed.replace('[', '(').replace(']', ')'))
}
