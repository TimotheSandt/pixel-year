package fr.timothesandt.pixelyear.story

/** Une IA qui n'a que la demande sous les yeux, et répond comme elle le dit. */
object FakeStoryteller {
    fun answer(request: String): String {
        val stories = Regex("""(?m)^- ([a-zé]+:[^ ]+) : """).findAll(request).map { it.groupValues[1] }.toList()
        val findings = Regex("""(?m)^(\d+) : (.+)$""").findAll(request).map { it.groupValues[1].toInt() to it.groupValues[2] }.toList()
        val words = listOf("Calme", "Lumière", "Élan", "Détour", "Silence", "Retour", "Souffle", "Éclaircie")
        val written = findings.take(words.size).mapIndexed { i, (number, _) -> words[i] to number }
        return if ("objet JSON" in request) {
            val parts = written.map { (word, number) -> """{"sorte":"redigee","titre":"$word","texte":"$word semble être le mot ici.","constats":[$number],"chiffre":$number,"id":null,"phrase":null}""" } +
                stories.map { """{"sorte":"classique","id":"$it","phrase":"${phrase(it)}","titre":null,"texte":null,"constats":[],"chiffre":null}""" }
            """{"stories":[${parts.joinToString(",")}],"question":"Et maintenant ?"}"""
        } else {
            (written.map { (word, number) -> "## $word\n$word semble être le mot ici.\n[jours:$number]\n[chiffre:$number]" } + stories.map { "[$it]\n${phrase(it)}" } + "[question]\nEt maintenant ?").joinToString("\n\n")
        }
    }

    /** Une phrase par story, toutes différentes. */
    private fun phrase(id: String) = "On y voit peut-être " + id.map { if (it.isDigit()) "zéro un deu troi quatr cin si set hui neu".split(' ')[it - '0'] else if (it.isLetter()) it else "" }.joinToString("") + "."
}
