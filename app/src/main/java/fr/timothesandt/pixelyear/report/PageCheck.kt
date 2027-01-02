package fr.timothesandt.pixelyear.report

import kotlin.math.sign

/**
 * Relit ce qu'une petite IA a écrit d'une page, avant que quiconque le voie. Tout ce qui peut être faux est dans un bloc
 * entre crochets écrit par l'app. Hors des blocs, seuls passent les mots des phrases données et ceux d'une liste fermée :
 * un seul mot inconnu fait rejeter la page, et avec lui les causes, les conseils, les prénoms et les nombres en lettres.
 * Les mots qui disent « haut » ou « en hausse » doivent en plus s'accorder avec le bloc dont ils parlent.
 *
 * Porté de la mesure faite hors du dépôt, avec deux tournures refusées en plus, trouvées en la relisant : changer un mot ou
 * une règle demande de la refaire.
 */
object PageCheck {
    private const val SHORTEST = 4
    private const val LONGEST = 75
    private const val SENTENCES = 5

    /** Le bord d'un mot, accents compris : sur Android et sur un PC, `\b` ne les compte pas pareil. */
    private const val EDGE = """(?:(?<=[\p{L}\p{N}_])(?![\p{L}\p{N}_])|(?<![\p{L}\p{N}_])(?=[\p{L}\p{N}_]))"""

    private fun words(text: String) = text.trim().split(Regex("\\s+"))

    private val allowed = words(
        """
        a accompagne accompagnent affiche affichent ailleurs allant alors an annonce année années apparaissent apparaît arrive arrivent as
        atteignent atteint au aussi autre autres aux avec c calme carnet cas ce cela celle celles celui cependant certaines certains ces
        cette choisi comme compte connaît connu constate contre correspond correspondent couvre couvrent côtoie côtoient côté côtés d dans
        de des dessine deux-là distingue distinguent du démarque démarquent déroulent elle elles en enfin enregistre entre est et eu eux
        ferme figure figurent fil garde gardent garder gardé gardés grand grande ici il ils inverse inversement jour journal journée
        journées jours l la le les leur leurs ligne lui là mais marche marqué marquée moitié moment moments montre montrent mots moyenne
        mélange mêle mêlent même nette nettement niveau niveaux note notes noté notée notées notés observe observer observes observée obtiennent
        obtient occupe occupent on opposé ou où page par parallèle parallèlement parle parmi passant passe passent pendant peu peux place
        plus plutôt point porte portent pour prend produit produite propres présente présentent période qu quand quant que qui raconte
        raconter remarque remarquer représente représentent ressort ressortent reste restent retrouve retrouves revanche reviennent
        revient s sa se ses si signe situe situent son sont suffisent suit suite suivent sur t ta tag tags tandis te tendance tes tiennent
        tient toi ton tout toute toutefois trouve trouvent tu un une va vers viennent vient voici voilà voir vont voulu vécu y à écrit
        écrite également établissent établit étalent étendent été évolue évoluent évolution
        """,
    ).toSet()

    /** Ce que dit un mot : 1 haut, -1 bas, 2 en hausse, -2 en baisse, 0 stable. */
    private val meanings: Map<String, Int> = words(
        """
        au-dessus bien bon bonne bonnes bons dessus haut haute hautes hauts meilleur meilleure meilleures meilleurs mieux sommet supérieur
        supérieure supérieures supérieurs tête élevé élevée élevées élevés
        """,
    ).associateWith { 1 } + words(
        """
        au-dessous bas basse basses creux dessous difficile difficiles dur dure dures durs inférieur inférieure inférieures inférieurs mal
        """,
    ).associateWith { -1 } + words(
        """
        augmentation augmente augmentent hausse hausses monte montent progresse progressent progression élan
        """,
    ).associateWith { 2 } + words(
        """
        baisse baissent baisses descend descendent diminue diminuent diminution recul recule reculent
        """,
    ).associateWith { -2 } + words(
        """
        cap inchangé inchangée maintiennent maintient stabilité stable stables
        """,
    ).associateWith { 0 }

    /** Vrais seulement en comparaison (« plus haut », « moins bien »), sauf si l'app les a elle-même écrits. */
    private val absolute = words(
        """
        bas basse basses bien bon bonne bonnes bons difficile difficiles dur dure dures durs haut haute hautes hauts mal élevé élevée
        élevées élevés
        """,
    ).toSet()
    private val comparing = setOf("plus", "moins", "en", "le")

    private val superlative = Regex("""${EDGE}(?:le|la|les|ton|ta|tes) (?:mieux|meilleure?s?|(?:plus|moins) (?!que${EDGE})\p{L}+)|${EDGE}(?:notée?s|journées?|notes?) les (?:plus|moins|mieux)${EDGE}""")
    private val forbidden = Regex("""${EDGE}tu (?:as noté|notes|observes|remarques|peux (?:voir|remarquer|observer)) qu|${EDGE}de ton côté${EDGE}|${EDGE}une plus (?:forte|grande|nette)${EDGE}|${EDGE}une? \p{L}+ (?:la|le) (?:plus|moins|mieux)${EDGE}|${EDGE}si${EDGE}|(?:,|^|\.) ?aussi,? (?:les|une?|il)${EDGE}|${EDGE}tout (?!comme${EDGE}|en (?:haut|bas)${EDGE})|${EDGE}contre (?!,)(?<!par contre )""")

    /** « de [de mars… », « que [Énergie… ». */
    private val doubled = Regex("""${EDGE}(?:de|entre) \[(?:de |d')|${EDGE}que \[[aeiouyéèêh]""")

    /** En tête de phrase : le bloc doit aller dans le même sens que le précédent, ou dans l'autre. */
    private val alike = Regex("""^(?:de même|également|aussi)${EDGE}""")
    private val likewise = Regex("""${EDGE}(?:aussi|également|même|cas|pareil)${EDGE}""")
    private val opposed = Regex("""^(?:en revanche|par contre|à l'inverse|à l'opposé|inversement|cependant|toutefois|mais)${EDGE}""")
    private val clause = Regex("""[,;:]|${EDGE}(?:et|mais|tandis que?|alors que?|pendant que?|quant)${EDGE}""")
    private val word = Regex("""\p{L}+(?:-\p{L}+)*""")
    private val block = Regex("""\[([^\[\]]*)]""")
    private val sentenceEnd = Regex("""(?<=\.)\s+""")
    private val odd = Regex("""[^\p{L}\p{N}_\s.,;:'\[\]-]""")
    private val dash = Regex("""(?m)^\s*-""")
    private val capital = Regex("""[^.\s] \p{Lu}""")
    private val counted = Regex("""\[]|\p{L}+""")

    private fun plain(text: String) = text.replace('’', '\'').split(Regex("[\\s\u00a0\u202f]+")).filter { it.isNotEmpty() }.joinToString(" ")
    private fun wordsOf(text: String) = word.findAll(plain(text).replace(block, " ")).map { it.value.lowercase() }.toList()
    private fun blocksOf(text: String) = block.findAll(text).map { it.groupValues[1] }.toList()

    /** Vrai si [text] ne dit que ce que disent les [facts]. */
    fun accepts(text: String, facts: PageFacts): Boolean {
        val page = plain(text)
        val given = plain(facts.sentences.joinToString(" "))
        val known = wordsOf(given).toSet()
        val meaning = facts.meaning.mapKeys { plain(it.key) }
        val blocks = blocksOf(page)
        val outside = page.replace(block, " ")
        val bare = page.replace(block, "[]")
        val said = wordsOf(page)
        val sentences = page.split(sentenceEnd).filter { it.isNotEmpty() }
        return blocks.all { it in meaning } && blocks.distinct().size == blocks.size && blocks.containsAll(facts.required.map(::plain)) &&
            outside.none { it in "[]" || it.isDigit() } && odd !in outside && dash !in text &&
            said.all { it in allowed || it in meanings || it in known } &&
            said.withIndex().none { (i, it) -> it in absolute && it !in known && said.getOrNull(i - 1) !in comparing } &&
            capital !in bare &&
            (superlative !in bare.lowercase() || superlative in given.replace(block, "[]").lowercase()) &&
            forbidden !in bare.lowercase() && doubled !in page.lowercase() &&
            sentences.size <= SENTENCES && counted.findAll(bare).count() in SHORTEST..LONGEST && page.endsWith('.') &&
            agrees(sentences, meaning, facts.sentences.filter { '[' !in it }.flatMap { meaningsOf(wordsOf(it)) }.toSet())
    }

    /** « moins bien » compte -1, « moins dur » compte 1, « moins » seul ne dit rien. */
    private fun meaningsOf(words: List<String>): Set<Int> =
        words.mapIndexedNotNull { i, it -> meanings[it]?.let { means -> if (words.getOrNull(i - 1) == "moins") -means else means } }.toSet()

    /** [free] : ce que l'app dit elle-même sans bloc. */
    private fun agrees(sentences: List<String>, meaning: Map<String, Int?>, free: Set<Int>): Boolean {
        var last: Int? = null
        sentences.forEach { sentence ->
            if (!agrees(sentence, meaning, free)) return false
            val here = blocksOf(sentence).map { meaning[it]?.sign }
            val lower = sentence.lowercase()
            if (here.isNotEmpty()) {
                if (last != null) {
                    if (alike in lower && here.first() != last || opposed in lower && here.first() == last) return false
                    if (likewise in lower && meaningsOf(wordsOf(sentence)).isEmpty() && here.any { it != last }) return false
                }
                last = here.last()
            }
        }
        return true
    }

    private class Clause(val link: String, val blocks: List<String>, val said: Set<Int>)

    /** Coupe la phrase en propositions : chaque mot qui dit quelque chose doit convenir au bloc de la sienne, sinon au voisin. */
    private fun agrees(sentence: String, meaning: Map<String, Int?>, free: Set<Int>): Boolean {
        // Rien ne coupe dans un bloc.
        val hidden = sentence.replace(block) { "[" + "x".repeat(it.value.length - 2) + "]" }.lowercase()
        val clauses = mutableListOf<Clause>()
        var start = 0
        var link = ""
        (clause.findAll(hidden).toList() + null).forEach { cut ->
            val part = sentence.substring(start, cut?.range?.first ?: sentence.length)
            clauses += Clause(link, blocksOf(part), meaningsOf(wordsOf(part)))
            if (cut != null) {
                start = cut.range.last + 1
                link = cut.value
            }
        }
        fun fits(block: String, said: Set<Int>): Boolean = when (val means = meaning[block]) {
            null -> said.all { it in free }
            3 -> said.all { it == 1 || it == 2 }
            -3 -> said.all { it == -1 || it == -2 }
            else -> said.all { it == means }
        }
        return clauses.withIndex().all { (i, it) ->
            val next = clauses.getOrNull(i + 1)
            if (it.said.isNotEmpty()) {
                val about = it.blocks.ifEmpty {
                    // Tous les blocs qui précèdent et dont rien n'a encore été dit.
                    val waiting = clauses.take(i).takeLastWhile { one -> one.said.isEmpty() }.flatMap { one -> one.blocks }
                    val before = waiting.ifEmpty { clauses.take(i).lastOrNull { one -> one.blocks.isNotEmpty() }?.blocks.orEmpty().takeLast(1) }
                    val after = clauses.drop(i + 1).firstOrNull { one -> one.blocks.isNotEmpty() }?.blocks.orEmpty().take(1)
                    // Une virgule précise ce qui précède, « et » annonce la suite.
                    (if (it.link == ",") before.ifEmpty { after } else after.ifEmpty { before }).ifEmpty { return@all it.said.all { one -> one in free } }
                }
                about.all { one -> fits(one, it.said) }
            } else if (it.blocks.isNotEmpty() && !(next != null && next.link == "," && next.blocks.isEmpty() && next.said.isNotEmpty())) {
                // Pas de mot à lui : il hérite de ce que la phrase vient de dire.
                val said = clauses.take(i).lastOrNull { one -> one.said.isNotEmpty() }?.said.orEmpty()
                it.blocks.filter { one -> meaning[one] != null }.all { one -> fits(one, said) }
            } else {
                true
            }
        }
    }
}
