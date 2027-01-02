package fr.timothesandt.pixelyear.story

/** Pourquoi une phrase d'une IA n'est pas montrée. [hint] : ce qu'on peut lui en dire pour qu'elle corrige. */
enum class Refusal(val hint: String) {
    UNKNOWN_STORY("identifiant absent de la liste"),
    REPEATED("déjà dit ou déjà montré"),
    NO_SUPPORT("aucun constat existant cité"),
    WRONG_NUMBER("un nombre, un mois ou un jour qui n’est pas dans les constats cités"),
    WRONG_QUOTE("des guillemets autour de mots qui ne sont pas dans les données"),
    UNKNOWN_NAME("un nom propre absent des données"),
    WRONG_RANK("un « meilleur » ou un « plus dur » que les constats cités ne disent pas"),
    WRONG_WAY("le contraire de ce que montrent les chiffres"),
    CAUSE("une cause affirmée, sans mot prudent"),
    ADVICE("un conseil ou un jugement de santé"),
    LENGTH("trop long ou vide"),
}

/**
 * Relit une phrase d'IA avant qu'elle soit vue. Le contrôle ne comprend pas le sens : il refuse ce qui est sûrement faux ou hors
 * de propos (chiffre, date, nom ou citation absents des données, cause affirmée, conseil, santé). Une phrase peut donc passer et
 * se tromper, d'où l'étiquette « IA » et l'avertissement de la fin.
 */
object StoryCheck {
    const val LONGEST_PHRASE = 90
    const val LONGEST_TITLE = 60
    const val LONGEST_TEXT = 320
    const val MOST_SENTENCES = 3
    const val LONGEST_QUESTION = 140

    /** Pour un texte que la personne a corrigé, ou relu autrement. */
    const val LONGEST_TRUSTED = 600

    /** Une courte reprise des mots de la personne. Plus long, c'est une story « citation ». */
    const val LONGEST_QUOTED = 90

    /** Appuis gardés par story : au-delà, le récap entier ne tiendrait plus dans ce que la base accepte. */
    const val MOST_SUPPORT = 24

    /**
     * [way] : 1 si ces jours sont mieux notés que les autres, -1 s'ils le sont moins. Vrai si la phrase ne dit que l'inverse. Une
     * phrase qui dit les deux, ou rien de tel, passe : elle peut comparer. Une phrase sur les jours « sans », ou avec une négation,
     * ne se juge pas.
     */
    fun isReversed(text: String, way: Int): Boolean {
        val lower = plain(text).lowercase()
        if (OTHERWISE.containsMatchIn(lower)) return false
        val (up, down) = UP.containsMatchIn(lower) to DOWN.containsMatchIn(lower)
        return way < 0 && up && !down || way > 0 && down && !up
    }

    /**
     * Les chiffres, les dates et les noms entre guillemets de [text] sont-ils encore ceux de [known] ? Pour une phrase déjà relue,
     * dont les journées ont pu changer depuis.
     */
    fun isCurrent(text: String, known: String): Boolean {
        val (said, given) = plain(text) to plain(known)
        return digitsOf(given).containsAll(digitsOf(said)) && datesOf(given.lowercase()).containsAll(datesOf(said.lowercase())) && quotesOf(given).containsAll(quotesOf(said))
    }

    private fun digitsOf(text: String) = number.findAll(text).map { it.value }.toSet()

    /**
     * [known] : tout ce sur quoi la phrase peut s'appuyer. [quotes] : les textes exacts qu'elle peut citer. [year] : celle dont on
     * parle, qu'elle peut toujours nommer. [words] : ce que la personne a écrit et que la phrase cite. Ses noms, ses dates et ses
     * nombres sont repris librement, mais « mon meilleur repas » ne fait pas une meilleure journée.
     * [names] : d'autres textes, dont seuls les noms sont permis. [cited] : combien de textes la phrase cite ; elle peut dire « deux
     * fois » de deux textes. Nul si rien ne cloche.
     */
    fun refusal(text: String, known: String, quotes: List<String> = emptyList(), year: Int? = null, words: String = "", names: () -> String = { "" }, cited: Int = 0): Refusal? {
        val said = plain(text)
        // Un guillemet seul : ce qui suit passerait pour les mots de l'IA.
        if (said.count { it == '«' } != said.count { it == '»' }) return Refusal.WRONG_QUOTE
        val measured = plain(known).lowercase()
        val given = plain("$known $words")
        // Une année de textes est longue : rien n'y est cherché deux fois, ni sans besoin.
        val givenLower = given.lowercase()
        val givenQuotes by lazy(LazyThreadSafetyMode.NONE) { quotesOf(given) }
        val givenNumbers by lazy(LazyThreadSafetyMode.NONE) { numbersOf(givenLower) }
        val givenDates by lazy(LazyThreadSafetyMode.NONE) { datesOf(givenLower) }
        quotesOf(said).forEach { quoted ->
            if (givenQuotes.none { it.equals(quoted, ignoreCase = true) } && quotes.none { plain(it).contains(quoted, ignoreCase = true) && quoted.length in SHORTEST_QUOTE..LONGEST_QUOTED }) return Refusal.WRONG_QUOTE
        }
        // Ce qui est cité est juste : un tag « Médecin » n'est pas un avis médical.
        // Une citation qui finit sa phrase la finit encore une fois retirée, sinon le mot d'après passerait pour un nom.
        val free = said.replace(quoted) { if (it.groupValues[1].trim().lastOrNull() in ENDINGS) " . " else " " }
        val lower = free.lowercase()
        if (numbersOf(lower.replace(SCALE, "$1").replace(TIMES) { if ((SPELLED[it.groupValues[1]] ?: it.groupValues[1].toIntOrNull() ?: 0) in 1..cited) " " else it.value }).any { it != "$year" && it !in givenNumbers }) return Refusal.WRONG_NUMBER
        if (datesOf(lower).any { it !in givenDates }) return Refusal.WRONG_NUMBER
        if (SHARES.containsMatchIn(lower) && SHARES.findAll(lower).any { it.value !in givenLower }) return Refusal.WRONG_NUMBER
        if (HIGHEST.containsMatchIn(lower) && !BEST.containsMatchIn(measured) || LOWEST.containsMatchIn(lower) && !WORST.containsMatchIn(measured)) return Refusal.WRONG_RANK
        if (ADVICE.containsMatchIn(lower) || HEALTH.findAll(lower).any { it.value !in givenLower }) return Refusal.ADVICE
        if (sentences(free).map { it.lowercase() }.any { CAUSE.containsMatchIn(it) && !CAREFUL.containsMatchIn(it) }) return Refusal.CAUSE
        if (namesOf(free).any { name -> !given.contains(name, ignoreCase = true) && name !in names() }) return Refusal.UNKNOWN_NAME
        return null
    }

    /** Une phrase ne s'arrête pas au milieu d'une citation. */
    fun sentences(text: String): List<String> = text.split(sentenceEnd).fold(mutableListOf<String>()) { all, part ->
        val last = all.lastOrNull()
        if (last != null && last.count { it == '«' } > last.count { it == '»' }) all[all.lastIndex] = "$last $part" else all += part
        all
    }.map { it.trim() }.filter { it.isNotEmpty() }

    /** Sans étoiles, avec une seule sorte d'apostrophe, d'espace et de guillemets. */
    fun plain(text: String): String = text.replace("**", "").replace('’', '\'').replace(Regex("""["“”]([^"“”]*)["“”]"""), "« $1 »").replace(spaces, " ").trim()

    /** Deux phrases qui disent presque la même chose. */
    fun alike(first: String, second: String): Boolean {
        val (a, b) = wordsOf(first) to wordsOf(second)
        return a.isNotEmpty() && b.isNotEmpty() && a.intersect(b).size >= SAME * a.union(b).size
    }

    /** [said] ne fait que redire [given] : presque tous ses mots en viennent. */
    fun repeats(said: String, given: String): Boolean = wordsOf(said).let { words -> words.size >= FEWEST_COPIED && words.count { it in wordsOf(given) } >= COPIED * words.size }

    private fun wordsOf(text: String) = word.findAll(plain(text).lowercase()).map { it.value }.filter { it.length > 3 }.toSet()
    private fun quotesOf(text: String) = quoted.findAll(text).map { it.groupValues[1].trim().trimEnd('.', '…', ',', '!', '?', ' ') }.toList()

    /** En chiffres ou en lettres. « 7,0 » et « 7 » sont le même. */
    private fun numbersOf(text: String): Set<String> {
        val digits = number.findAll(text).map { it.value.replace('.', ',').removeSuffix(",0").trimStart('0').ifEmpty { "0" } }
        val letters = word.findAll(text.replace(bothOf, " ")).mapNotNull { SPELLED[it.value]?.toString() }
        return (digits + letters).toSet()
    }

    private fun datesOf(text: String): Set<String> = word.findAll(text).mapNotNull { DATES[it.value] }.toSet()

    /** Une majuscule ailleurs qu'en début de phrase. */
    private fun namesOf(text: String): List<String> = sentences(text).flatMap { sentence ->
        word.findAll(sentence).drop(1).map { it.value }.filter { it.first().isUpperCase() && it != "IA" }.toList()
    }

    private const val SHORTEST_QUOTE = 4
    private val ENDINGS = setOf('.', '!', '?', '…')
    private const val SAME = 0.7
    private const val COPIED = 0.75
    private const val FEWEST_COPIED = 4

    /** `\b` et `\w` ne comptent pas les accents pareil partout : les bords sont écrits en toutes lettres. */
    private const val START = """(?<![\p{L}\p{N}_])"""
    private const val END = """(?![\p{L}\p{N}_])"""
    private val spaces = Regex("""[\s\u00a0\u202f]+""")
    private val quoted = Regex("""«\s*([^«»]*?)\s*»""")
    private val word = Regex("""\p{L}+""")
    private val number = Regex("""\d+(?:[,.]\d+)?""")
    private val sentenceEnd = Regex("""(?<=[.!?…]|[.!?…]\s?»)\s+(?=[\p{Lu}«\d])""")

    /** « Les deux semblent aller ensemble », « une année à deux visages » : rien n'y est compté. */
    private val bothOf = Regex("""${START}(?:(?:les|ces|tous|toutes|des|entre)[ -]deux|deux (?:endroits|lieux|mondes|pôles|choses|visages|faces|côtés|temps|rythmes|vitesses|parties))$END""")
    private val TIMES = Regex("""$START(\p{L}+|\d+) fois$END(?! (?:plus|moins|mieux|sur))""")
    private val SPELLED = "deux trois quatre cinq six sept huit neuf dix onze douze treize quatorze quinze seize".split(' ').withIndex().associate { (i, it) -> it to i + 2 } +
        mapOf("vingt" to 20, "trente" to 30, "quarante" to 40, "cinquante" to 50, "soixante" to 60, "cent" to 100, "dizaine" to 10, "quinzaine" to 15, "vingtaine" to 20, "trentaine" to 30, "centaine" to 100)
    private val DATES = ("janvier février mars avril mai juin juillet août septembre octobre novembre décembre " +
        "lundi mardi mercredi jeudi vendredi samedi dimanche hiver printemps automne").split(' ')
        // « été » est aussi un verbe. « lundis » se ramène à « lundi » ; « mais » n'est pas le mois de mai.
        .flatMap { listOf(it to it) + if (it.endsWith("di") || it == "dimanche") listOf(it + "s" to it) else emptyList() }.toMap()
    /** « 6,1 sur 10 » : le barème n'est pas un chiffre de plus. « 6 jours sur 10 » en est un. */
    private val SCALE = Regex("""(\d+(?:[,.]\d+)?) sur (?:10|dix)$END(?! (?:jour|journée|fois|semaine|mois|nuit|note))""")
    private val OTHERWISE = Regex("""$START(?:sans|hors|sauf|moins d|absence|manque|ne |n'|pas$END|jamais|aucun|ni$END)""")
    private val SHARES = Regex("""%|$START(?:moitié|tiers|quart|double|triple|pourcent|deux fois plus|deux fois moins)$END""")
    /** Un seul : « tes journées les plus basses » parle d'un groupe, et ne classe rien. */
    private val HIGHEST = Regex("""$START(?:le|la|ton|ta) (?:plus (?:haute?|beau|belle|heureu(?:x|se)|douce?|lég(?:er|ère))|meilleure?)$END""")
    private val LOWEST = Regex("""$START(?:le|la|ton|ta) (?:plus (?:basse?|dure?|difficile|sombre|noire?|lourde?)|pire)$END""")
    private val BEST = Regex("""meilleur|plus (?:haut|beau|belle)|sommet|nettement mieux|au-dessus du reste""")
    private val WORST = Regex("""plus (?:bas|dur)|nettement moins bien|en dessous du reste""")
    private val UP = Regex("""$START(?:mieux$END|meilleure?s?$END|bonne humeur|bienveill|joie|joyeu|sérénité|douceur|plus (?:lég(?:er|ère)s?|doux|douces?|heureu|lumineu|haut|agréable|positi|faciles?)|te port|fai(?:t|re) du bien)""")
    private val DOWN = Regex("""$START(?:moins (?:bien|bonn?e?s?|lég(?:er|ère)s?|doux|heureu|agréable|facile|haut)|plus (?:dur|difficile|bas|lourd|sombre|pénible)|pire|pès|peser|plombe|te coût)""")
    private val CAUSE = Regex(
        START + """(?:parce qu|à cause d|grâce (?:à|au)|car |puisqu|donc$END|c'est pour(?:quoi| ça)|en raison d|provoqu|entraîn|caus(?:e|ent|é|ée)$END|expliqu|responsable|""" +
            """rend(?:ent|u)? (?:tes?|ta|ton|les?|la|ces|tout|plus|moins|heureu|triste) ?|fait que|font que|prouv|preuve|dû à|due à|effet de|influenc|améliore|aggrav|t'aide|te (?:font|fait) (?:du bien|du mal)|te coût|te port)""",
    )
    private val CAREFUL = Regex("""$START(?:peut-être|sans doute|sembl|probablement|on dirait|pourrai|peut-on|paraî|possible|à première vue|difficile à dire|rien ne dit|pas une preuve|pas (?:forcément )?(?:la|une) cause)|\?""")
    private val ADVICE = Regex(
        START + """(?:tu (?:devrais|dois|ferais (?:bien|mieux)|as intérêt)|il (?:faudrait|faut|vaudrait|vaut mieux)|je te conseill|n'oublie|pense à |pense bien|essaie |essaye |évite |prends soin|continue (?:comme|à|de|ainsi)|bravo|félicitation)""",
    )
    private val HEALTH = Regex(
        START + """(?:dépress|dépriv|burn|anxi|angoiss|bipol|diagnost|symptôm|thérap|psych|psy$END|médecin|médical|médicament|traitement|patholog|trouble|tdah|insomni|addict|suicid|santé mentale|maladie)""",
    )
}
