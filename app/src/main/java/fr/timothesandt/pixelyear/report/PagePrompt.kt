package fr.timothesandt.pixelyear.report

/** Ce qui est demandé à l'IA du téléphone, mot pour mot comme pendant la mesure : un changement demande de la refaire. */
object PagePrompt {
    fun rules(facts: PageFacts): String {
        val sentences = if (facts.kind == PageKind.MEMORABLES) "Trois" else "Quatre"
        val examples = EXAMPLES.getValue(facts.kind).joinToString("\n\n") { (given, text) -> "Phrases : $given\nTexte : $text" }
        return """
            Tu écris en français le court texte d'une page d'un récap d'année. On te donne des phrases exactes. Tu les relies en un texte fluide, calme et simple, en tutoyant la personne.
            Règles :
            1. Recopie chaque morceau entre crochets à l'identique, crochets compris, une seule fois.
            2. Hors des crochets : aucun chiffre, aucune date, aucun mois, aucun nom.
            3. Ne dis rien de plus que les phrases données. N'explique rien, ne juge pas, ne conseille pas, ne félicite pas.
            4. Ne recopie pas les phrases mot à mot : change leur tournure et relie-les. $sentences phrases courtes au plus, sans titre ni liste.

            Exemples
        """.trimIndent() + "\n" + examples
    }

    /** [attempt] : chaque essai impose un autre début, écrit par l'app, pour varier sans rien confier à l'IA. */
    fun message(facts: PageFacts, attempt: Int): String {
        val starts = starts(facts.kind, facts.meaning.keys.toList())
        return "Phrases : ${facts.sentences.joinToString(" ")}\nRelie-les avec d'autres tournures. Commence exactement par : ${starts[attempt % starts.size]}\nTexte :"
    }

    private fun starts(kind: PageKind, blocks: List<String>) = when (kind) {
        PageKind.OVERVIEW -> listOf("Cette année, ta moyenne est de [${blocks[1]}],", "Avec [${blocks[0]}] dans ton carnet,", "Ton carnet de l'année compte")
        PageKind.MONTHS -> listOf("C'est [${blocks[0]}] qui", "Ton carnet place [${blocks[0]}]", "En tête de ton année, on trouve")
        PageKind.CATEGORIES -> listOf("D'une moitié de l'année à l'autre,", "Dans ton carnet,", "Parmi tes catégories,")
        PageKind.TAGS -> listOf("Quand [${blocks[0]}] apparaît", "Dans ton carnet, [${blocks[0]}] accompagne", "Les journées où tu as noté [${blocks[0]}]")
        PageKind.MEMORABLES -> listOf("Dans cette année, tu as choisi de garder [${blocks[0]}]", "Voici [${blocks[0]}]", "Ton carnet garde [${blocks[0]}]")
    }

    private val EXAMPLES = mapOf(
        PageKind.OVERVIEW to listOf(
            "Tu as noté [120 journées sur 365]. Ta moyenne est de [6,0 sur 10]. Ta meilleure journée est [le 3 mai (9,1)]. Ta journée la plus dure est [le 8 octobre (2,2)]." to
                "Avec [120 journées sur 365] dans ton carnet, ta moyenne s'établit à [6,0 sur 10]. Ta meilleure journée reste [le 3 mai (9,1)], et la plus dure [le 8 octobre (2,2)].",
            "Tu as noté [301 journées sur 365]. Ta moyenne est de [4,9 sur 10]. La seconde moitié de tes journées est mieux notée que la première [4,4 puis 5,4]. Tes notes ont beaucoup varié." to
                "Ta moyenne est de [4,9 sur 10], pour [301 journées sur 365]. Tes notes ont beaucoup varié, et la seconde moitié est mieux notée que la première : [4,4 puis 5,4].",
        ),
        PageKind.MONTHS to listOf(
            "Le mois le mieux noté est [juin (7,9)]. Le mois le moins bien noté est [février (4,4)]. La plus forte hausse d’un mois à l’autre va [de mars (4,9) à avril (6,8)]." to
                "C'est [juin (7,9)] qui arrive en tête de ton année, tandis que [février (4,4)] est le moins bien noté. La plus forte hausse tient en un mois, [de mars (4,9) à avril (6,8)].",
            "Les mois les mieux notés sont [mars et mai (6,2)]. Le mois le moins bien noté est [août (5,0)]. La plus forte baisse d’un mois à l’autre va [de juillet (5,9) à août (5,0)]." to
                "Ton carnet place [mars et mai (6,2)] en tête. Le mois le moins bien noté est [août (5,0)], et c'est là que se trouve la plus forte baisse, [de juillet (5,9) à août (5,0)].",
        ),
        PageKind.CATEGORIES to listOf(
            "[Sport (4,1 puis 6,0)] est en hausse. [Amis (6,2 puis 6,3)] est stable." to
                "[Sport (4,1 puis 6,0)] monte d'une moitié de tes notes à l'autre, tandis que [Amis (6,2 puis 6,3)] reste stable.",
            "[Maison (7,0 puis 6,1)] est en baisse. [Argent (5,0 puis 4,2)] est en baisse." to
                "La tendance est à la baisse pour [Maison (7,0 puis 6,1)], et aussi pour [Argent (5,0 puis 4,2)].",
        ),
        PageKind.TAGS to listOf(
            "Les journées avec [« cuisine » (7,2 contre 6,1)] sont mieux notées que les autres. Les journées avec [« rhume » (4,0 contre 6,3)] sont moins bien notées que les autres." to
                "Quand [« cuisine » (7,2 contre 6,1)] apparaît dans ton carnet, la journée est en moyenne mieux notée. Avec [« rhume » (4,0 contre 6,3)], les notes sont plus basses.",
            "Les journées avec [« Tom » (6,9 contre 6,0)] sont mieux notées que les autres. Les journées avec [« lac » (6,8 contre 6,1)] sont mieux notées que les autres." to
                "Les journées où tu as noté [« Tom » (6,9 contre 6,0)] sont en moyenne mieux notées que les autres, et celles avec [« lac » (6,8 contre 6,1)] aussi.",
        ),
        PageKind.MEMORABLES to listOf(
            "Tu as gardé [4 moments] de cette année. Ils vont de [février à octobre]. Il y a des journées bien notées et des journées dures." to
                "Tu as gardé [4 moments], de [février à octobre]. Des journées dures y côtoient des journées bien notées. Les voici, avec tes mots.",
            "Tu as gardé [3 moments] de cette année. Ce sont surtout des journées dures. Il y a aussi une période de plusieurs jours." to
                "Cette année, tu as gardé [3 moments]. Ce sont surtout des journées dures, et aussi une période de plusieurs jours. Voici ce que tu en as écrit.",
        ),
    )
}
