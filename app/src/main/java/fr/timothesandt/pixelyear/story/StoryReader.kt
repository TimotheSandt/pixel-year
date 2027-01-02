package fr.timothesandt.pixelyear.story

/** Un morceau de réponse, tel qu'une IA l'a écrit, avant tout contrôle. */
sealed interface Piece {
    /** Une story de l'app choisie par son identifiant. */
    data class Classic(val id: String, val phrase: String?) : Piece

    /** [support] : les constats cités, par numéro ou par clé ; nul si la réponse n'a aucune mise en forme. */
    data class Written(val title: String?, val text: String, val support: List<String>?, val figure: String?) : Piece
}

/** [formatted] : faux pour un texte tout simple, sans titre ni repère. */
data class Reading(val pieces: List<Piece>, val question: String?, val formatted: Boolean)

/**
 * Lit la réponse d'une IA sans jamais échouer : en JSON, entier, entouré de texte ou coupé, ou en lignes à repères. Ce qui n'est
 * pas reconnu est ignoré, et ne se retrouve jamais tel quel à l'écran.
 */
object StoryReader {
    /** Au-delà, ce n'est plus un récap. */
    private const val LONGEST = 60_000

    fun read(answer: String): Reading {
        val text = answer.take(LONGEST)
        return json(text) ?: lines(text)
    }

    private fun json(text: String): Reading? {
        // Un objet seulement s'il contient des stories : une accolade dans une phrase n'est pas du JSON.
        val start = text.indexOf('{').takeIf { it >= 0 && Regex("\"stories\"\\s*:").containsMatchIn(text) } ?: return null
        val root = LooseJson(text, start).read() as? Map<*, *> ?: return null
        val stories = root["stories"] as? List<*> ?: return null
        val pieces = stories.mapNotNull { story ->
            val fields = story as? Map<*, *> ?: return@mapNotNull null
            val id = fields.text("id")
            val support = (fields["constats"] as? List<*>).orEmpty().mapNotNull { it?.let(::reference) }
            when {
                // Le type peut manquer ou se tromper : ce que la story contient compte plus.
                id != null && fields.text("texte") == null -> Piece.Classic(id, fields.text("phrase"))
                fields.text("texte") != null -> Piece.Written(fields.text("titre"), fields.text("texte").orEmpty(), support, fields["chiffre"]?.let(::reference))
                else -> null
            }
        }
        return Reading(pieces, root.text("question"), formatted = true)
    }

    private fun Map<*, *>.text(key: String): String? = (this[key] as? String)?.let(::clean)?.takeIf { it.isNotEmpty() }

    private fun reference(value: Any): String? = value.toString().trim().removeSuffix(".0").takeIf { it.isNotEmpty() }

    private val title = Regex("""^#{1,6}\s*(.+)$""")
    private val marker = Regex("""\[([^\[\]]{1,120})]""")
    private val cut = Regex("""\[[^\[\]]*$""")
    private val link = Regex("""\[([^\[\]]*)]\([^)]*\)""")
    private val tag = Regex("""</?[a-zA-Z][^<>]{0,200}>""")
    private val address = Regex("""(?:https?://|www\.)\S+""")
    private val spaces = Regex("""[\s\u00a0\u202f]+""")
    private val supports = setOf("jours", "constats", "constat", "appuis")

    private fun lines(text: String): Reading {
        val pieces = mutableListOf<Piece>()
        var formatted = false
        var question: String? = null
        var asking = false
        // Le morceau en cours : une story de l'app ([id]), ou des lignes rédigées.
        var id: String? = null
        var heading: String? = null
        var support: MutableList<String>? = null
        var figure: String? = null
        val written = StringBuilder()
        fun flush() {
            val said = written.toString().trim().takeIf { it.isNotEmpty() }
            when {
                asking -> question = question ?: said
                id != null -> pieces += Piece.Classic(checkNotNull(id), said)
                said != null -> pieces += Piece.Written(heading, said, support, figure)
            }
            id = null
            heading = null
            support = null
            figure = null
            asking = false
            written.clear()
        }
        text.lineSequence().forEach { raw ->
            val line = raw.replace(link, "$1").replace(tag, " ").replace(address, " ").trim()
            if (line.isEmpty()) {
                // Une phrase d'accompagnement tient en un paragraphe ; sans titre, un paragraphe est une story.
                if (written.isNotEmpty() && (id != null || asking || heading == null && support == null)) flush()
                return@forEach
            }
            if (line.startsWith("```") || line.all { it in "-*_= " }) return@forEach
            title.find(line)?.let {
                flush()
                formatted = true
                val said = clean(it.groupValues[1].replace(marker, " ").replace(cut, " ")).trimEnd(':').trim()
                if (said.equals("question", ignoreCase = true)) asking = true else heading = said.takeIf { title -> title.isNotEmpty() }
                // Un repère sur la ligne du titre compte quand même.
                if (marker !in line) return@forEach
            }
            marker.findAll(line).map { it.groupValues[1].trim() }.forEach { inside ->
                val name = inside.substringBefore(':').trim().lowercase()
                val value = inside.substringAfter(':', "").trim()
                val number = value.takeIf { name == "chiffre" && it.isNotEmpty() }
                when {
                    name in supports -> {
                        formatted = true
                        support = (support ?: mutableListOf()).apply { addAll(value.split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }) }
                    }
                    number != null -> {
                        formatted = true
                        figure = number
                    }
                    name == "question" -> {
                        flush()
                        formatted = true
                        asking = true
                    }
                    name in KINDS -> {
                        // Le titre d'une story de l'app est celui de l'app.
                        flush()
                        formatted = true
                        id = inside.replace(Regex("\\s*:\\s*"), ":")
                    }
                    // Tout autre repère est ignoré.
                }
            }
            if (title.containsMatchIn(line)) return@forEach
            val said = clean(line.replace(marker, " ").replace(cut, " ").removePrefix("- ").removePrefix("* ").removePrefix("> "))
            if (said.isNotEmpty()) written.append(said).append(' ')
        }
        flush()
        // Une story rédigée sans appui, dans une réponse mise en forme, n'en a pas : on ne lui en cherche pas.
        return Reading(if (formatted) pieces.map { if (it is Piece.Written && it.support == null) it.copy(support = emptyList()) else it } else pieces, question, formatted)
    }

    /** Ce qui commence le nom d'une story de l'app. */
    private val KINDS = setOf("graphique", "photos", "citation")

    /** Ni balise, ni lien, ni repère perdu. Les mots entre ** gardent leurs étoiles si elles vont par deux. */
    private fun clean(text: String): String {
        val plain = text.replace(link, "$1").replace(tag, " ").replace(address, " ").replace(marker, " ").replace(cut, " ").replace("__", "**").replace(spaces, " ").trim()
        return if (plain.split("**").size % 2 == 1) plain else plain.replace("**", "")
    }
}

/** Un lecteur de JSON qui pardonne : virgule en trop, fin coupée, texte après. Assez pour ce qu'on demande, rien de plus. */
private class LooseJson(private val text: String, private var at: Int) {
    private var depth = 0

    /** Une valeur, ou nul. Un objet coupé garde ce qui a été lu. */
    fun read(): Any? {
        skip()
        return when (val c = text.getOrNull(at)) {
            '{' -> nested { members() }
            '[' -> nested { elements() }
            '"' -> string()
            null -> null
            else -> word(c)
        }
    }

    private fun nested(read: () -> Any): Any? {
        if (depth >= DEEPEST) {
            at = text.length
            return null
        }
        depth++
        at++
        return read().also { depth-- }
    }

    private fun members(): Map<String, Any?> = buildMap {
        while (true) {
            skip()
            if (text.getOrNull(at) != '"') break
            val key = string()
            skip()
            if (text.getOrNull(at) != ':') break
            at++
            put(key, read())
        }
        close('}')
    }

    private fun elements(): List<Any?> = buildList {
        while (true) {
            skip()
            if (at >= text.length || text[at] == ']' || text[at] == '}') break
            val before = at
            add(read())
            if (at == before) break
        }
        close(']')
    }

    private fun close(mark: Char) {
        skip()
        if (text.getOrNull(at) == mark) at++
    }

    private fun skip() {
        while (at < text.length && (text[at].isWhitespace() || text[at] == ',')) at++
    }

    private fun string(): String = buildString {
        at++
        while (at < text.length && text[at] != '"') {
            val c = text[at++]
            if (c != '\\') {
                append(c)
                continue
            }
            when (val escaped = text.getOrNull(at++)) {
                null -> Unit
                'n', 'r', 't' -> append(' ')
                'u' -> {
                    text.substring(at, minOf(at + 4, text.length)).toIntOrNull(16)?.let { append(it.toChar()) }
                    at += 4
                }
                else -> append(escaped)
            }
        }
        at++
    }

    private fun word(first: Char): Any? {
        val start = at
        while (at < text.length && (text[at].isLetterOrDigit() || text[at] in "+-.")) at++
        if (at == start) at++
        val said = text.substring(start, at.coerceAtMost(text.length))
        return if (first == '-' || first.isDigit()) said else null
    }

    private companion object {
        const val DEEPEST = 12
    }
}
