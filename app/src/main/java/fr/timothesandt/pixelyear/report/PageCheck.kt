package fr.timothesandt.pixelyear.report

/**
 * Relit ce qu'une petite IA a écrit d'une page, avant que quiconque le voie. Tout ce qui peut être faux est dans un bloc
 * entre crochets écrit par l'app. Hors des blocs, seuls passent les mots des phrases données et ceux d'une liste fermée :
 * un seul mot inconnu fait rejeter la page, et avec lui les causes, les conseils, les prénoms et les nombres en lettres.
 * Mesuré hors du dépôt : changer un mot ici demande de refaire la mesure.
 */
object PageCheck {
    private const val SHORTEST = 8
    private const val LONGEST = 75
    private const val SENTENCES = 5

    private fun words(text: String) = text.trim().split(Regex("\\s+"))

    private val allowed = words(
        """
        a accompagne accompagnent affiche affichent alors an annonce année années apparaissent apparaît arrive arrivent as atteignent
        atteint au au-dessus aussi autre autres aux avec avoir bout c calme cap carnet catégorie catégories ce cela celle celles celui
        cependant ces cette choisi comme compte comptes contre correspond correspondent côtoie côtoient côté côtés d dans de de-là des
        deux-là du elle elles en enfin enregistre es est et ferme figure figurent gardait garde gardent gardé gardés grand grande ici il
        ils inverse inversement journal journée journées l la le les leur leurs ligne lui là mais marche marqué marquée moitié monte
        montre montrent mots moyenne mélange mêle mêlent même n nette nettement niveau niveaux note notes noté notée notées notés observe
        observes obtiennent obtient occupe occupent on ont ou où page par parallèlement parmi passe passent pendant place plus plutôt
        porte portent pour prend pris propre propres présente présentent qu quand quant que qui relevé relevée représente représentent
        ressort ressortent reste restent retrouve retrouves revanche reviennent revient s sa se ses si signe signé situe situent soit
        sommet son sont suit suivent sur t ta tag tags tandis te tendance tes tiennent tient toi ton tourne toutefois trouve trouvent tu
        un une va vers viennent vient voici voilà vont y à écrit également élan établissent établit étaient était été évolue évoluent
        évolution
        """,
    ).toSet()

    /** Ces mots disent quelque chose : chacun doit s'accorder avec le bloc dont il parle. */
    private val meanings: Map<String, Int> = words(
        """
        augmentation augmente augmentent belle belles bien bon bonne bonnes bons hausse haut haute hautes hauts meilleur meilleure
        meilleures meilleurs mieux monte montent progresse progressent progression sommet supérieur supérieure supérieures supérieurs tête
        élevé élevée élevées élevés
        """,
    ).associateWith { 1 } + words(
        """
        baisse baissent bas basse basses difficile difficiles diminue diminuent diminution dur dure dures durs inférieur inférieure
        inférieures inférieurs mal moins recul recule reculent
        """,
    ).associateWith { -1 } + words("stabilité stable stables").associateWith { 0 }

    private val block = Regex("""\[([^\[\]]*)]""")
    private val word = Regex("""\p{L}+(?:-\p{L}+)*""")
    private val sentenceEnd = Regex("""(?<=\.)\s+""")
    private val clause = Regex("""[,;:]|(?<![\p{L}\p{N}_])(?:et|mais|tandis que|tandis qu'|alors que|alors qu'|pendant que|quant)(?![\p{L}\p{N}_])""", RegexOption.IGNORE_CASE)
    private val sign = Regex("""[^\p{L}\p{N}_\s\[\].,;:'’-]""")
    private val innerCapital = Regex("""[^.\]\s] \p{Lu}""")

    fun plain(text: String): String = text.replace('’', '\'').split(Regex("[\\s\u00a0\u202f]+")).filter { it.isNotEmpty() }.joinToString(" ")
    private fun wordsOf(text: String) = word.findAll(plain(text)).map { it.value.lowercase() }.toList()
    private fun String.withoutBlocks() = replace(block, " ")
    private fun blocksOf(text: String) = block.findAll(text).map { it.groupValues[1] }.toList()

    /** Vrai si [text] ne dit que ce que disent les [facts]. */
    fun accepts(text: String, facts: PageFacts): Boolean {
        val page = plain(text)
        val outside = page.withoutBlocks()
        val meaning = facts.meaning.mapKeys { plain(it.key) }
        val blocks = blocksOf(page)
        val known = allowed + meanings.keys + wordsOf(facts.sentences.joinToString(" ").withoutBlocks())
        val sentences = page.split(sentenceEnd).filter { it.isNotEmpty() }
        val length = outside.replace('\'', ' ').split(' ').count { it.isNotEmpty() } + blocks.size
        return outside.none { it in "[]" || it.isDigit() } && sign !in outside &&
            blocks.all { it in meaning } && blocks.distinct().size == blocks.size && blocks.containsAll(facts.required.map(::plain)) &&
            wordsOf(outside).all { it in known } && innerCapital !in page.replace(block, "[]") &&
            sentences.size <= SENTENCES && length in SHORTEST..LONGEST && page.last() in ".]" &&
            sentences.all { agrees(it, meaning, facts.sentences.filter { said -> '[' !in said }.flatMap { said -> meaningsOf(wordsOf(said)) }.toSet()) }
    }

    /** « moins bien » et « moins bonne » ne disent que -1. */
    private fun meaningsOf(words: List<String>): Set<Int> = words.mapIndexedNotNull { i, it ->
        val means = meanings[it] ?: return@mapIndexedNotNull null
        val less = i > 0 && words[i - 1] == "moins"
        if (less && means == 1) null else if (less) -means else means
    }.toSet()

    private class Clause(val link: String, val blocks: List<String>, val said: Set<Int>)

    /** Chaque mot qui dit quelque chose s'accorde avec le bloc le plus proche. [free] : ce que l'app dit sans bloc. */
    private fun agrees(sentence: String, meaning: Map<String, Int>, free: Set<Int>): Boolean {
        // Une virgule dans un bloc ne coupe pas la phrase.
        val hidden = sentence.replace(block) { "[" + "x".repeat(it.value.length - 2) + "]" }
        val clauses = mutableListOf<Clause>()
        var start = 0
        var link = ""
        (clause.findAll(hidden).toList() + null).forEach { cut ->
            val part = sentence.substring(start, cut?.range?.first ?: sentence.length)
            clauses += Clause(link, blocksOf(part), meaningsOf(wordsOf(part.withoutBlocks())))
            if (cut != null) {
                start = cut.range.last + 1
                link = cut.value
            }
        }
        return clauses.withIndex().all { (i, it) ->
            if (it.said.isEmpty()) return@all true
            val about = it.blocks.ifEmpty {
                val before = clauses.take(i).lastOrNull { one -> one.blocks.isNotEmpty() }?.blocks?.takeLast(1)
                val after = clauses.drop(i + 1).firstOrNull { one -> one.blocks.isNotEmpty() }?.blocks?.take(1)
                (if (it.link in listOf(",", ";", ":")) before ?: after else after ?: before) ?: return@all it.said.all { one -> one in free }
            }
            about.all { one -> it.said == setOf(meaning[one]) }
        }
    }
}
