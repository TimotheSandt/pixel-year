package fr.timothesandt.pixelyear.domain

/**
 * Trouve des tags par les mots du texte : ceux du dictionnaire ci-dessous, et le nom des tags de la personne.
 * Ni les accents, ni les majuscules, ni un pluriel simple ne comptent. Dans le doute, rien n'est proposé.
 */
class KeywordTags(private val dictionary: Map<String, List<String>> = WORDS) : TagSource {
    private val phrases: Map<String, List<List<String>>> = dictionary.mapValues { (name, words) -> (words + name).map(::words) }

    override suspend fun suggest(input: TagInput): List<TagSuggestion> {
        val tokens = tokens(input.text)
        if (tokens.isEmpty()) return emptyList()
        // Un tag de la personne garde son écriture, et profite du dictionnaire s'il porte le même nom.
        val known = input.known.associateBy(TagRules::key)
        val own = known.values.associateWith { listOf(words(it)) }
        val fromDictionary = phrases.mapKeys { (name, _) -> known[TagRules.key(name)] ?: name }
        return (own.keys + fromDictionary.keys).mapNotNull { name ->
            val found = (own[name].orEmpty() + fromDictionary[name].orEmpty()).distinct().filter { phrase -> tokens.contain(phrase) }
            if (found.isEmpty()) return@mapNotNull null
            TagSuggestion(name, found.map { it.joinToString(" ") }.toSet(), clear = found.any { it.joinToString(" ") !in AMBIGUOUS && tokens.affirms(it) })
        }
    }

    private fun List<String>.contain(phrase: List<String>): Boolean {
        // Une ou deux lettres se trouveraient partout.
        if (phrase.joinToString("").length < 3) return false
        return placesOf(phrase).any { at -> !isNegated(at, at + phrase.size) }
    }

    private fun List<String>.placesOf(phrase: List<String>) = (0..size - phrase.size).filter { at -> subList(at, at + phrase.size) == phrase }

    /** Une fois au moins, ni niée, ni souhaitée, ni prévue, ni manquée : « j'aimerais être en vacances », « annulé le resto ». */
    private fun List<String>.affirms(phrase: List<String>): Boolean = placesOf(phrase).any { at ->
        val from = (at - 1 downTo 0).takeWhile { !isEndOfClause(it) }.lastOrNull() ?: at
        val to = (at + phrase.size until size).takeWhile { !isEndOfClause(it) }.lastOrNull() ?: (at + phrase.size - 1)
        !isNegated(at, at + phrase.size) && !UNREAL.containsMatchIn(subList(from, to + 1).joinToString(" "))
    }

    /** Ce qui est entre [from] et [to] est-il nié dans sa phrase ? « Pas de sport ni de piscine », « foot annulé ». */
    private fun List<String>.isNegated(from: Int, to: Int): Boolean {
        for (i in from - 1 downTo 0) {
            if (isEndOfClause(i)) break
            if (isNegation(i)) return true
        }
        val after = (to until size).takeWhile { !isEndOfClause(it) }.joinToString(" ") { this[it] }
        return CANCELLED.containsMatchIn(after)
    }

    private fun List<String>.isNegation(i: Int): Boolean {
        val next = getOrNull(i + 1)
        return when (this[i]) {
            // « Pas mal de sport », « pas que du sport », « 10 000 pas ».
            "pas" -> next !in setOf("mal", "que", "qu", "seulement", "uniquement") && getOrNull(i - 1)?.all(Char::isDigit) != true
            "sans" -> next != "doute"
            "plus" -> next in setOf("de", "d", "aucun", "aucune") || (maxOf(0, i - 4) until i).any { this[it] in setOf("n", "ne") }
            "manque" -> next in setOf("de", "d")
            "aucun", "aucune", "ni", "jamais", "zero" -> true
            else -> false
        }
    }

    /** « Et » ou une virgule prolongent une négation seulement dans « pas de sport, de foot et de piscine ». */
    private fun List<String>.isEndOfClause(i: Int): Boolean = when (this[i]) {
        in STOPS -> true
        ",", "et", "ou" -> getOrNull(i + 1) !in setOf("de", "d", "ni")
        else -> false
    }

    internal companion object {
        /** Rien n'y est nié, souhaité ni manqué. L'IA ne voit pas ces mots-là : « pas de dispute » lui fait penser à une dispute. */
        fun isPlain(text: String): Boolean = tokens(text).let { all -> all.none { it in NEGATIONS } && !UNREAL.containsMatchIn(all.joinToString(" ")) }

        private val NEGATIONS = setOf("n", "ne", "pas", "sans", "aucun", "aucune", "ni", "jamais", "plus", "zero", "rien")
        val TOKEN = Regex("[\\p{L}\\p{N}]+|[.,;:!?\\n()]")
        val STOPS = setOf(".", ";", ":", "!", "?", "\n", "(", ")", "mais", "puis", "donc", "alors", "car", "pourtant", "finalement")
        val INVARIABLE = STOPS + setOf("sans", "plus", "jamais")
        val CANCELLED = Regex("\\b(annulee?|reportee?|pas (venue?|la|pu|eu lieu))\\b")

        val UNREAL = Regex("\\b(aimerai|voudrai|voulai|devai|devrai|aurai|faudrai|pourrai|failli|annule|envie|rever?\\b|revai|demain|prochain|bientot|oublie|moins? de)")

        /** Justes le plus souvent, mais pas assez pour se passer de la personne : « couru partout », « dansé dans la cuisine », « ma copine ». */
        val AMBIGUOUS = setOf("couru", "courir", "cuisine", "gateau", "copain", "copine", "ecole", "college", "lycee", "job")

        fun tokens(text: String): List<String> = TOKEN.findAll(fold(text)).map { singular(it.value) }.toList()

        /** Même forme pour les mots cherchés et ceux du texte. Les mots courts restent : « pas », « bus ». */
        fun singular(word: String): String = if (word.length > 3 && (word.endsWith("s") || word.endsWith("x")) && word !in INVARIABLE) word.dropLast(1) else word

        fun words(phrase: String): List<String> = tokens(phrase).filter { it[0].isLetterOrDigit() }

        /**
         * Sans accent, « mère » et « mer » se confondent : les mots à double sens sont cherchés avec leur voisin.
         * L'app n'existe qu'en français, et ces noms deviennent des tags : ils sont donc ici et pas dans les textes.
         */
        val WORDS: Map<String, List<String>> = mapOf(
            "Sport" to listOf(
                "foot", "football", "footing", "jogging", "running", "course à pied", "courir", "couru", "vélo", "VTT", "natation",
                "piscine", "nagé", "nager", "muscu", "musculation", "gym", "fitness", "yoga", "pilates", "escalade", "tennis", "ping-pong",
                "badminton", "rugby", "handball", "volley", "du basket", "au basket", "judo", "karaté", "boxe", "ski", "surf",
                "équitation", "entraînement", "marathon", "sportif", "sportive",
            ),
            "Famille" to listOf(
                "ma mère", "mon père", "maman", "papa", "mes parents", "frère", "sœur", "cousin", "cousine", "tante", "oncle", "tonton",
                "tata", "mamie", "papi", "papy", "grand-mère", "grand-père", "grands-parents", "ma fille", "mon fils", "mes enfants",
                "neveu", "nièce", "familial", "familiale",
            ),
            "Amis" to listOf("ami", "amie", "copain", "copine", "pote"),
            "Travail" to listOf(
                "boulot", "taf", "job", "bureau", "réunion", "collègue", "client", "patron", "télétravail", "travaillé", "travailler",
                "bossé", "bosser",
            ),
            "Études" to listOf(
                "école", "collège", "lycée", "la fac", "université", "mes cours", "les cours", "examen", "mes partiels", "les partiels",
                "réviser", "révisé", "révisions", "mes devoirs", "les devoirs",
            ),
            "Voyage" to listOf("vacances", "avion", "aéroport", "hôtel", "camping", "valise", "road trip", "voyager", "voyagé"),
            "Nature" to listOf(
                "forêt", "montagne", "randonnée", "rando", "plage", "à la mer", "bord de mer", "au lac", "à la campagne", "au parc",
                "jardin", "pique-nique", "balade", "promenade",
            ),
            "Restaurant" to listOf("resto", "brasserie", "pizzeria", "brunch", "fast-food"),
            "Cuisine" to listOf("cuisiner", "cuisiné", "recette", "gâteau", "pâtisserie"),
            "Cinéma" to listOf("ciné", "film"),
            "Musique" to listOf("concert", "guitare", "piano", "festival", "chanter", "chanté", "chorale"),
            "Fête" to listOf("anniversaire", "mariage", "boîte de nuit", "Noël", "réveillon", "apéro", "fêter", "fêté"),
            "Maladie" to listOf(
                "malade", "rhume", "grippe", "fièvre", "médecin", "hôpital", "migraine", "mal de tête", "mal à la tête",
                "mal au ventre", "gastro", "covid", "angine",
            ),
            "Lecture" to listOf("un livre", "mon livre", "des livres", "roman", "bouquin", "bibliothèque"),
            "Jeux" to listOf("jeu vidéo", "jeu de société", "jouer à la console", "PlayStation", "Xbox", "Nintendo", "Minecraft"),
            "Achats" to listOf("shopping", "faire les courses", "fait les courses", "les soldes", "centre commercial"),
            "Animaux" to listOf("animal", "chien", "chienne", "mon chat", "le chat", "chaton", "vétérinaire", "cheval", "chevaux", "zoo"),
            "Ménage" to listOf("rangement", "rangé", "ranger", "lessive", "bricolage", "déménagement"),
            "Repos" to listOf("sieste", "grasse mat", "grasse matinée", "détente", "reposé", "reposée"),
            "Dispute" to listOf("disputés", "disputer", "engueulé", "engueulade", "conflit"),
            "Stress" to listOf("stressé", "stressée", "stressant", "stressante", "angoisse", "angoissé", "anxiété"),
        )
    }
}
