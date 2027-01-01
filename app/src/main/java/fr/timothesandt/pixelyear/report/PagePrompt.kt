package fr.timothesandt.pixelyear.report

/**
 * Ce qui est demandé à l'IA du téléphone, mot pour mot comme pendant la mesure : un changement demande de la refaire. Selon la
 * page, l'app écrit la première phrase et l'IA la suite, ou l'app n'impose que les premiers mots.
 *
 * [start] : ce que l'app a déjà écrit elle-même.
 */
class PagePrompt private constructor(val rules: String, val message: String, private val start: String) {
    /** La page entière. L'IA répète parfois le début mot pour mot : il n'est alors écrit qu'une fois. */
    fun complete(answer: String): String {
        val plain = { text: String -> text.replace('’', '\'').split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ") }
        return if (start.isEmpty() || plain(answer).startsWith(plain(start).dropLast(1))) answer.trim() else start + " " + answer.trim()
    }

    companion object {
        /** Nul si rien n'est à relier : les phrases de l'app suffisent. [attempt] choisit le début, pour varier sans rien confier à l'IA. */
        fun of(facts: PageFacts, attempt: Int): PagePrompt? {
            val starts = starts(facts)
            val start = starts[attempt % starts.size]
            val examples = "\n\nExemples\n" + EXAMPLES.getValue(facts.kind).joinToString("\n\n")
            if (facts.kind == PageKind.CATEGORIES || facts.kind == PageKind.TAGS) {
                if (facts.sentences.size < 2) return null
                val message = "Phrases : ${facts.sentences.joinToString(" ")}\nRelie-les avec d'autres tournures. Commence exactement par : $start\nTexte :"
                return PagePrompt(WHOLE + examples, message, "")
            }
            val rest = facts.sentences.drop(if (facts.kind == PageKind.OVERVIEW) 2 else 1)
            if (rest.isEmpty()) return null
            return PagePrompt(SEQUEL + examples, "Début : $start\nFaits : ${rest.joinToString(" ")}\nSuite :", start)
        }

        private fun starts(facts: PageFacts): List<String> {
            val blocks = facts.meaning.keys.map { "[$it]" }
            val first = blocks.first()
            return when (facts.kind) {
                PageKind.OVERVIEW -> listOf(
                    "Au fil de $first, ton carnet dessine une moyenne de ${blocks[1]}.",
                    "Ta moyenne est de ${blocks[1]}, pour $first dans ton carnet.",
                    "Ton carnet garde $first, avec une moyenne de ${blocks[1]}.",
                )
                PageKind.MONTHS -> listOf("Ton année a son sommet : $first.", "En tête de ton année, il y a $first.", "Ton carnet place $first en tête.")
                PageKind.CATEGORIES -> listOf("D'une moitié de ton carnet à l'autre,", "Dans ton carnet,", "Au fil de l'année,")
                PageKind.TAGS -> listOf(
                    "Certains mots reviennent les jours ${if (checkNotNull(facts.meaning.values.first()) > 0) "mieux" else "moins bien"} notés, comme $first.",
                    "Quand ton carnet parle de $first,",
                    "Les journées avec $first",
                )
                PageKind.MEMORABLES -> listOf("De toute cette année, tu as voulu garder $first.", "Voici $first que tu as choisi de garder.", "Cette année, tu as gardé $first.")
            }
        }
    }
}

private val SEQUEL = """
        Tu continues en français le court texte d'une page d'un récap d'année. Le début est déjà écrit : ne le répète pas. Redis seulement les faits qui restent, tous, en une à trois phrases fluides, calmes et simples, en tutoyant la personne.
        Règles :
        1. Recopie chaque morceau entre crochets à l'identique, avec ses crochets, une seule fois.
        2. Les mois, les dates, les noms et les nombres n'existent qu'entre crochets, jamais ailleurs.
        3. N'ajoute aucun fait, aucune explication, aucun jugement, aucun conseil. Parle de notes et de journées, jamais de performance.
        4. Relie les faits avec des tournures simples, sans titre ni liste. Ne relie jamais par « aussi » deux faits opposés.
""".trimIndent()

private val WHOLE = """
        Tu écris en français le court texte d'une page d'un récap d'année. On te donne des phrases exactes. Tu les relies en un texte fluide, calme et simple, en tutoyant la personne.
        Règles :
        1. Recopie chaque morceau entre crochets à l'identique, crochets compris, une seule fois.
        2. Hors des crochets : aucun chiffre, aucune date, aucun mois, aucun nom.
        3. Ne dis rien de plus que les phrases données. N'explique rien, ne juge pas, ne conseille pas, ne félicite pas.
        4. Ne recopie pas les phrases mot à mot : change leur tournure et relie-les. Quatre phrases courtes au plus, sans titre ni liste.
""".trimIndent()

private val EXAMPLES = mapOf(
    PageKind.OVERVIEW to listOf(
        "Début : Au fil de [120 journées sur 365], ton carnet dessine une moyenne de [6,0 sur 10].\nFaits : Ta meilleure journée est [le 3 mai (9,1)]. Ta journée la plus dure est [le 8 octobre (2,2)].\nSuite : Tout en haut, il y a [le 3 mai (9,1)]. Tout en bas, [le 8 octobre (2,2)].",
        "Début : Ta moyenne est de [4,9 sur 10], pour [301 journées sur 365] dans ton carnet.\nFaits : Ta meilleure journée est [le 9 juin (8,0)]. La seconde moitié de tes journées est mieux notée que la première [4,4 puis 5,4]. Tes notes ont beaucoup varié.\nSuite : Tes notes ont beaucoup varié, et la seconde moitié prend un peu d'élan : [4,4 puis 5,4]. Ta meilleure journée reste [le 9 juin (8,0)].",
    ),
    PageKind.MONTHS to listOf(
        "Début : Ton année a son sommet : [juin (7,9)].\nFaits : Le mois le moins bien noté est [février (4,4)]. C’est [de mars (4,9) à avril (6,8)] que ta moyenne monte le plus.\nSuite : Son creux, c'est [février (4,4)]. Et c'est [de mars (4,9) à avril (6,8)] qu'elle monte le plus.",
        "Début : En tête de ton année, il y a [mars et mai (6,2)].\nFaits : Le mois le moins bien noté est [août (5,0)]. C’est [de mai (6,2) à juin (5,7)] que ta moyenne baisse le plus.\nSuite : Tout en bas, il y a [août (5,0)]. La plus nette baisse va [de mai (6,2) à juin (5,7)].",
    ),
    PageKind.MEMORABLES to listOf(
        "Début : De toute cette année, tu as voulu garder [4 moments].\nFaits : Ils vont de [février à octobre]. Il y a des journées bien notées et des journées dures.\nSuite : Ils vont de [février à octobre], et des journées dures y côtoient des journées bien notées. La suite est écrite avec tes mots.",
        "Début : Voici [3 moments] que tu as choisi de garder.\nFaits : Ce sont surtout des journées dures. Il y a aussi une période de plusieurs jours.\nSuite : Ce sont surtout des journées dures, et aussi une période de plusieurs jours. Tes mots suffisent pour les raconter.",
    ),
    PageKind.CATEGORIES to listOf(
        "Phrases : [Sport (4,1 puis 6,0)] est en hausse. [Amis (6,2 puis 6,3)] est stable.\nTexte : D'une moitié de ton carnet à l'autre, [Sport (4,1 puis 6,0)] prend de l'élan. [Amis (6,2 puis 6,3)] garde le même cap.",
        "Phrases : [Maison (7,0 puis 6,1)] est en baisse. [Argent (5,0 puis 4,2)] est en baisse.\nTexte : Dans ton carnet, la ligne descend pour [Maison (7,0 puis 6,1)] et [Argent (5,0 puis 4,2)].",
    ),
    PageKind.TAGS to listOf(
        "Phrases : Les journées avec [« cuisine » (7,2 contre 6,1)] sont mieux notées que les autres. Les journées avec [« rhume » (4,0 contre 6,3)] sont moins bien notées que les autres.\nTexte : Certains mots reviennent les jours mieux notés, comme [« cuisine » (7,2 contre 6,1)]. D'autres, comme [« rhume » (4,0 contre 6,3)], accompagnent des journées moins bien notées.",
        "Phrases : Les journées avec [« Tom » (6,9 contre 6,0)] sont mieux notées que les autres. Les journées avec [« lac » (6,8 contre 6,1)] sont mieux notées que les autres.\nTexte : Quand ton carnet parle de [« Tom » (6,9 contre 6,0)], la journée est en moyenne mieux notée. C'est aussi le cas avec [« lac » (6,8 contre 6,1)].",
    ),
)
