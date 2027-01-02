package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.domain.StoryRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La réponse d'une IA, bien ou mal formée, jusqu'aux stories. */
class TellTest {
    private val year = FakeYear.full()
    private fun number(key: String) = checkNotNull(year.findings.find { it.key == key }) { key }.number
    private val may get() = number("mois.5")
    private val late get() = number("tag.2")

    private val lines get() = """
        ## Le travail déborde, le reste respire
        Tes soirées de travail semblent aller avec tes journées les plus **basses**.
        [jours:$late]
        [chiffre:$late]

        [graphique:mois]
        Mai semble à part, et le reste de l’année ne le suit pas.

        ## Mai n’est peut-être pas un hasard
        C’est un mois à part. Il ne compte aucun jour avec « Travail tard ».
        [jours:$may, ${number("mois.5.sans.2")}]

        [graphique:semaine]
        Le week-end te ressemble plus.

        [citation:1]

        [question]
        Qu’est-ce qui a rendu mai possible ?
    """.trimIndent()

    private val json get() = """
        Voici ton récap :
        ```json
        {"stories": [
          {"sorte": "redigee", "titre": "Le travail déborde, le reste respire", "texte": "Tes soirées de travail semblent aller avec tes journées les plus **basses**.", "constats": [$late], "chiffre": $late, "id": null, "phrase": null},
          {"sorte": "classique", "id": "graphique:mois", "phrase": "Mai semble à part, et le reste de l’année ne le suit pas.", "titre": null, "texte": null, "constats": [], "chiffre": null},
          {"sorte": "redigee", "titre": "Mai n’est peut-être pas un hasard", "texte": "C’est un mois à part. Il ne compte aucun jour avec « Travail tard ».", "constats": [$may, ${number("mois.5.sans.2")}], "chiffre": null},
          {"sorte": "classique", "id": "graphique:semaine", "phrase": "Le week-end te ressemble plus."},
          {"sorte": "classique", "id": "citation:1"},
        ], "question": "Qu’est-ce qui a rendu mai possible ?"}
        ```
    """.trimIndent()

    private fun Telling.keys() = stories.map { it.key }
    private fun Telling.written() = stories.filterIsInstance<YearStory.Written>()
    private fun one(text: String, vararg support: Int, title: String = "Un titre") = year.tell("## $title\n$text\n[jours:${support.joinToString()}]")

    @Test
    fun `bien formee - le meme recit dans les deux formats`() {
        val told = year.tell(lines)
        assertEquals(emptyList<Refused>(), told.refused)
        assertEquals(listOf("texte:tag.2", "graphique:mois", "texte:mois.5,mois.5.sans.2", "graphique:semaine", "citation:jour-2026-07-18", "fin"), told.keys())
        assertEquals(told.stories, year.tell(json).stories)
        val first = told.written().first()
        assertEquals("tag.2", first.figure?.key)
        assertEquals("la couleur de la note dont elle parle", year.finding("tag.2")?.mood, first.mood)
        assertEquals("Mai semble à part, et le reste de l’année ne le suit pas.", told.phrases["graphique:mois"])
        assertEquals("Qu’est-ce qui a rendu mai possible ?", (told.stories.last() as YearStory.Closing).question)
        assertNull(told.unusable)
    }

    @Test
    fun `une IA qui suit la demande est gardee en entier, dans les deux formats`() {
        val told = StoryFormat.entries.map { format -> year.tell(FakeStoryteller.answer(checkNotNull(StoryRequest.of(year, ReportPart.entries.toSet(), format)))) }
        assertEquals(emptyList<Refused>(), told.first().refused)
        assertEquals(told.first(), told.last())
        assertEquals(StoryRules.MOST, told.first().stories.size)
        assertEquals(8, told.first().written().size)
        assertTrue(told.first().stories.filterIsInstance<YearStory.Classic>().all { it.phrase != null })
    }

    @Test
    fun `ce qui est garde se relit pareil, meme si les numeros changent`() {
        val told = year.tell(lines)
        assertEquals(told.stories, year.tell(told.text).stories)
        // Sans l'année d'avant ni les nuits, les constats n'ont plus les mêmes numéros.
        val other = StoryTopics.of(year.recap)
        assertEquals(told.keys(), other.tell(told.text).keys())
        assertFalse("aucun numéro dans ce qui est gardé", Regex("""\[jours:\d""").containsMatchIn(told.text.orEmpty()))
    }

    @Test
    fun `json coupe au milieu - ce qui est entier est garde`() {
        val told = year.tell(json.substringBefore("Il ne compte") + "Il ne")
        assertEquals(listOf("texte:tag.2", "graphique:mois"), told.keys().take(2))
        assertNotNull(year.tell(json.take(60)).unusable)
        assertEquals("{ } sans stories n'est pas du JSON", Unusable.NOTHING_KEPT, year.tell("{\"erreur\": 3}").unusable)
    }

    @Test
    fun `vide ou inutilisable - les stories de l'app, avec la raison`() {
        val classic = year.classic().stories
        assertEquals(Unusable.EMPTY, year.tell("  \n ").unusable)
        listOf("  ", "Désolé, je ne peux pas.", "[bidon:3]", "[graphique:inconnu]\nRien.", "```\n```", "### ", "[", "{{{{", "<b></b>").forEach {
            val told = year.tell(it)
            assertNotNull(it, told.unusable)
            assertEquals(it, classic, told.stories)
            assertFalse(told.byAi)
        }
        assertEquals("personne n'a écrit : pas d'explication", null, year.tell(null).unusable)
    }

    @Test
    fun `repere invente ou citation inexistante - ignores, jamais montres`() {
        val told = year.tell("[graphique:humeur]\nUne phrase de trop.\n\n[citation:99]\n\n[meteo:pluie] [graphique:mois]\nUn printemps qui semble à part.\n\n## Seule\nTout semble lié. [video:3]\n[jours:$late]")
        assertEquals(listOf(Refusal.UNKNOWN_STORY, Refusal.UNKNOWN_STORY), told.refused.filter { it.what.startsWith("graphique") || it.what.startsWith("citation") }.map { it.why })
        assertTrue("graphique:mois" in told.keys())
        assertEquals("Tout semble lié.", told.written().single().text)
        assertFalse(told.stories.toString().contains("meteo"))
        assertEquals("constat inexistant", Refusal.NO_SUPPORT, year.tell("## A\nTout semble calme.\n[jours:9999]\n\n[graphique:mois]\nUn mois à part.").refused.single().why)
    }

    @Test
    fun `une story de l'app une seule fois, une idee aussi`() {
        val told = year.tell("[graphique:mois]\nUn mois à part.\n\n[graphique:mois]\nEncore.\n\n## A\nLe travail semble peser sur les journées.\n[jours:$late]\n\n## B\nLe travail semble peser sur les journées.\n[jours:$may]\n\n## C\nAutre chose, peut-être.\n[jours:$late]")
        assertEquals(1, told.keys().count { it == "graphique:mois" })
        assertEquals(1, told.written().size)
        assertEquals(List(3) { Refusal.REPEATED }, told.refused.map { it.why })
    }

    @Test
    fun `sans mise en forme - paragraphes, mois et deux citations`() {
        val told = year.tell("Ton année a deux visages : « Travail tard » semble la tirer vers le bas.\n\nMai est à part, et on le voit tout de suite.\n\nQuelque chose que rien n’appuie.")
        assertEquals(listOf("tag.2", "mois.5"), told.written().map { story -> story.support.first { it.key == "tag.2" || it.key == "mois.5" }.key })
        assertTrue("graphique:mois" in told.keys())
        assertEquals(2, told.keys().count { it.startsWith("citation:") })
        assertEquals(listOf(Refusal.NO_SUPPORT), told.refused.map { it.why })
        assertTrue(told.written().all { it.title == null })
    }

    @Test
    fun `tres longue - vingt stories au plus, et rien de coupe`() {
        val many = (1..200).joinToString("\n\n") { i -> "## Titre ${"abcdefghij"[i % 10]}\n${('a' + i % 26).toString().repeat(5)} semble ${('a' + i / 26).toString().repeat(6)} peut-être.\n[jours:${i % year.findings.size + 1}, ${(i * 7) % year.findings.size + 1}]" }
        assertEquals(StoryRules.MOST, year.tell(many).stories.size)
        assertTrue(year.tell(many).stories.count { it is YearStory.Classic } >= 0)
        val long = "Une phrase qui semble ne jamais finir, " + "encore et encore, ".repeat(40)
        assertEquals(Refusal.LENGTH, one("$long.", late).refused.single().why)
        assertEquals("trois phrases au plus", "Ça semble dur. Ça semble long. Ça semble loin.", one("Ça semble dur. Ça semble long. Ça semble loin. Ça semble tout.", late).written().single().text)
        val told = year.tell("[graphique:mois]\n" + "Une phrase bien trop longue pour tenir sous le dessin, qui continue encore un peu, puis encore.")
        assertEquals("trop longue : sans phrase, et donc rien de l'IA", Unusable.NOTHING_KEPT, told.unusable)
        assertTrue(year.tell("x".repeat(500_000)).unusable != null)
    }

    @Test
    fun `chiffres, mois et jours absents des constats cites`() {
        fun why(text: String, vararg support: Int) = one(text, *support).refused.singleOrNull()?.why
        val value = checkNotNull(year.finding("tag.2")?.fact).value
        assertNull(why("Ces soirs-là semblent tourner autour de $value.", late))
        assertEquals(Refusal.WRONG_NUMBER, why("Ces soirs-là semblent tourner autour de 9,9.", late))
        assertEquals("en lettres aussi", Refusal.WRONG_NUMBER, why("Ça semble arriver treize fois.", may))
        assertEquals(Refusal.WRONG_NUMBER, why("Novembre semble dur.", may))
        assertEquals(Refusal.WRONG_NUMBER, why("Le mardi semble dur.", may))
        assertEquals(Refusal.WRONG_NUMBER, why("Les mardis semblent durs.", may))
        assertEquals(Refusal.WRONG_NUMBER, why("Le printemps, et mars surtout, semble dur.", may))
        assertNull("« mais » n'est pas le mois de mai", why("Ces soirs-là semblent durs, mais passent.", late))
        assertEquals(Refusal.WRONG_NUMBER, why("La moitié semble perdue.", may))
        assertNull("« les deux » ne compte rien", why("Les deux semblent aller ensemble.", may, late))
    }

    @Test
    fun `citations, noms, causes, conseils et sante`() {
        fun why(text: String) = one(text, late).refused.singleOrNull()?.why
        assertEquals(Refusal.WRONG_QUOTE, why("Tu écrivais « je n’en peux plus » ces soirs-là."))
        assertEquals(Refusal.WRONG_QUOTE, why("Tu écrivais \"je n’en peux plus\" ces soirs-là."))
        assertNull("les mots exacts de la personne", why("Tu as écrit « retour de nuit sous les étoiles »."))
        assertEquals(Refusal.UNKNOWN_NAME, why("Ces soirs-là, Camille semble loin."))
        assertEquals(Refusal.CAUSE, why("Tu vas moins bien à cause de ces soirées."))
        assertNull("prudent", why("Tu vas moins bien, peut-être à cause de ces soirées."))
        assertEquals("la prudence d'une phrase ne couvre pas l'autre", Refusal.CAUSE, why("Ça semble dur. Le travail provoque tout."))
        assertEquals("rien ne dit que c'est le pire", Refusal.WRONG_RANK, why("C’est peut-être ton pire souvenir."))
        assertNull("un groupe ne classe rien", why("Ça semble aller avec tes journées les plus basses."))
        assertEquals(Refusal.ADVICE, why("Tu devrais travailler moins."))
        assertEquals(Refusal.ADVICE, why("Ça semble être une dépression."))
    }

    @Test
    fun `une story s'appuie sur les textes de la personne, et rien au-dela`() {
        val year = FakeYear.written()
        fun number(id: String) = year.findings.first { it.words?.id == id }.number
        val (run, late, doctor) = Triple(number("jour-2026-01-04"), number("moment-7"), number("jour-2026-01-13"))
        fun tell(text: String, vararg support: Int) = year.tell("## Un titre\n$text\n[jours:${support.joinToString()}]")
        fun why(text: String, vararg support: Int) = tell(text, *support).refused.singleOrNull()?.why
        assertNull("un nom, un nombre et un mois de ses textes", why("Inès court avec toi 10 km en janvier, puis elle semble manquer.", run, late))
        assertEquals("absent du texte cité", Refusal.UNKNOWN_NAME, why("Ces jours-là, Jeanne semble loin.", run))
        assertEquals(Refusal.WRONG_NUMBER, why("Tu sembles courir 12 km.", run))
        assertEquals(Refusal.WRONG_NUMBER, why("En mars, tu sembles courir.", run))
        assertNull(why("Tu l’as « attendu une heure » ? Non : « Attendu Inès une heure ».".substringAfter("Non : ").let { "Tu écris $it" }, late))
        assertEquals("des mots qui ne sont pas les siens", Refusal.WRONG_QUOTE, why("Tu écris « attendu deux heures ».", late))
        assertEquals("un texte entier passe par une citation", Refusal.WRONG_QUOTE, why("Tu écris « ${FakeYear.LONG_TEXT.take(120)} ».", number("jour-2026-01-06")))
        assertEquals("son meilleur footing n'est pas sa meilleure journée", Refusal.WRONG_RANK, why("C’est peut-être ta meilleure journée.", run))
        assertNull("le mot est le sien", why("Le médecin semble te rassurer.", doctor))
        assertEquals(Refusal.ADVICE, why("Le médecin semble ignorer ta dépression.", doctor))
        assertEquals(Refusal.CAUSE, why("Tu vas mieux grâce à Inès.", run))
        assertNull("le mot après une citation finie n'est pas un nom", why("Tu écris « Attendu Inès une heure sous la pluie. » Ton envie de la voir semble là.", late))
        assertNull("« rend » n'est pas toujours une cause", why("Inès te le rend, peu à peu.", late))
        assertEquals(Refusal.CAUSE, why("Inès rend tes journées plus belles.", late))
        assertNull("deux textes cités, « deux fois »", why("Inès revient deux fois.", run, late))
        assertEquals("un seul", Refusal.WRONG_NUMBER, why("Inès revient deux fois.", late))
        assertEquals("un guillemet jamais fermé", Refusal.WRONG_QUOTE, why("Tu écris « Inès et personne.", late))
        assertEquals("rien de coupé au milieu d'une citation", "Calme. Doux. Tu écris « Le médecin dit que tout va bien. Inès n’est pas venue. »", tell("Calme. Doux. Tu écris « Le médecin dit que tout va bien. Inès n’est pas venue. » Puis rien.", doctor).stories.filterIsInstance<YearStory.Written>().single().text)
        assertEquals("sous un dessin, un nom de ces jours-là", "Inès semble y compter.", year.tell("[graphique:annee]\nInès semble y compter.").phrases["graphique:annee"])
        assertEquals(Refusal.UNKNOWN_NAME, year.tell("[graphique:annee]\nCe soir-là, Camille semble y compter.").refused.single().why)
        assertNull("« entre-deux » ne compte rien", why("Inès semble rester dans l’entre-deux.", late))
        val story = tell("Inès semble compter.", late, number("periode-3"), 1).stories.filterIsInstance<YearStory.Written>().single()
        assertEquals("la couleur d'un calcul d'abord", year.findings.first().mood, story.mood)
        assertEquals("sinon celle de ses textes", 30, tell("Inès semble compter.", late).stories.filterIsInstance<YearStory.Written>().single().mood)
    }

    @Test
    fun `une phrase qui recopie la liste n'apprend rien`() {
        val told = year.tell("[graphique:mois]\nLa moyenne de chaque mois et de chaque saison.\n\n[graphique:semaine]\nLe week-end te ressemble plus.")
        assertEquals(listOf(Refusal.REPEATED), told.refused.map { it.why })
        assertEquals("la story reste, sans phrase", null, told.stories.filterIsInstance<YearStory.Classic>().first { it.key == "graphique:mois" }.phrase)
    }

    @Test
    fun `un recap plein d'appuis tient dans la base et se relit`() {
        val year = FakeYear.simple(List(365) { 30 + it % 50 }) { "Un texte du jour, toujours le même." }
        val words = year.findings.filter { it.words != null }.map { it.number }
        val letters = "abcdefghijklmnopqrstuvwxyz"
        val answer = (0 until 19).joinToString("\n\n") { i -> "## ${letters[i].toString().repeat(58)}\n${List(30) { j -> letters[(i + j * 7) % 26].toString().repeat(9) + letters[i] }.joinToString(" ").take(318)}.\n[jours:${words.drop(i).take(60).joinToString()}]" }
        val told = year.tell(answer)
        assertEquals(19, told.stories.count { it is YearStory.Written })
        assertTrue("${told.text?.length}", checkNotNull(told.text).length <= YearReportEntity.LONGEST)
        assertEquals(told.stories, year.tell(told.text).stories)
    }

    @Test
    fun `une citation n'est la plus haute ou la plus basse que si c'est vrai`() {
        val high = year.topics.first { "la plus haute" in it.summary }.id
        assertEquals("Ta journée la plus haute.", year.tell("[$high]\nTa journée la plus haute.").phrases[high])
        assertEquals(Refusal.WRONG_RANK, year.tell("[$high]\nTa journée la plus basse.").refused.single().why)
    }

    @Test
    fun `le contraire des chiffres est refuse, et un tag de sante n'est pas un avis`() {
        // « Travail tard » baisse la note, « Randonnée » la monte.
        fun phrase(tag: Int, text: String) = year.tell("[graphique:tag:$tag]\n$text").refused.singleOrNull()?.why
        assertEquals(Refusal.WRONG_WAY, phrase(2, "Ces soirs semblent apporter une meilleure humeur."))
        assertNull(phrase(1, "Ces sorties semblent apporter une meilleure humeur."))
        assertEquals(Refusal.WRONG_WAY, phrase(1, "Ces journées semblent plus difficiles."))
        assertNull("une comparaison", phrase(2, "Plus difficiles, là où d’autres jours semblent plus légers."))
        assertEquals(Refusal.WRONG_WAY, one("Ces soirs semblent plus légers.", late, number("tag.2.semaine")).refused.single().why)
        assertEquals(Refusal.ADVICE, StoryCheck.refusal("Tes jours d’insomnie semblent durs.", "Avec « Sport » : 7,0"))
        assertNull(StoryCheck.refusal("Tes jours d’insomnie semblent durs.", "Avec « Insomnie » : 3,0"))
    }

    @Test
    fun `ni html, ni lien, ni repere a l'ecran`() {
        val told = year.tell("## <b>Un titre</b>\nVoir [ici](https://exemple.test/x) ou https://exemple.test <script>x</script> : ça **semble lié. [graph\n[jours:$late]")
        val story = told.written().single()
        assertEquals("Un titre", story.title)
        listOf("<", "http", "[", "]", "**", "exemple").forEach { assertFalse("$it dans ${story.text}", it in story.text) }
    }

    @Test
    fun `un texte corrige par la personne garde ses mots`() {
        val corrected = "## Mon titre\nC’était 42 fois mieux grâce à Camille.\n[jours:tag.2]"
        assertEquals(0, year.tell(corrected).written().size)
        assertEquals("C’était 42 fois mieux grâce à Camille.", year.tell(corrected, trusted = true).written().single().text)
    }

    @Test
    fun `les numeros de la demande valent pour la reponse, meme si une journee a ete notee depuis`() {
        val keys = StoryRequest.keys(year, setOf(ReportPart.FIGURES))
        assertEquals("un tag non coché n'a pas de numéro", "", keys[late - 1])
        assertEquals("mois.5", keys[may - 1])
        val other = StoryTopics.of(year.recap)
        val answer = "## Un titre\nMai semble à part.\n[jours:$may]"
        assertEquals(listOf("mois.5"), other.tell(answer, keys = keys).stories.filterIsInstance<YearStory.Written>().single().support.map { it.key })
        assertEquals("constat jamais envoyé", Refusal.NO_SUPPORT, year.tell("## Un titre\nÇa semble à part.\n[jours:$late]", keys = keys).refused.single().why)
    }

    @Test
    fun `les phrases de l'IA du telephone se posent sur les stories de l'app`() {
        val long = "Tu as noté 365 journées, et " + "ta moyenne est restée là. ".repeat(8)
        val text = year.withPhrases(mapOf("graphique:annee" to long.trim(), "inconnu" to "Non"))
        val told = year.tell(text, trusted = true)
        assertEquals(year.classic().stories.map { it.key }, told.keys())
        assertEquals(mapOf("graphique:annee" to long.trim()), told.phrases)
    }

    @Test
    fun `le texte garde se corrige sans montrer ses reperes`() {
        val kept = checkNotNull(year.tell(lines).text)
        val parts = checkNotNull(KeptText.read(kept))
        assertEquals(listOf(null, "graphique:mois", null, "graphique:semaine", "citation:jour-2026-07-18", "question"), parts.map { it.id })
        assertEquals("rien de changé", kept, KeptText.write(parts))
        assertFalse(parts.any { '[' in it.text || '#' in it.text || '[' in it.title.orEmpty() })
        val changed = KeptText.write(parts.mapIndexed { i, it -> if (i == 0) it.copy(title = " ## Mon  titre", text = "Mes mots [graphique:annee]\n\n## et 42 fois.") else if (i == 1) it.copy(text = " ") else if (i == 5) it.copy(text = "") else it })
        val told = year.tell(changed, trusted = true)
        assertEquals("Mon titre" to "Mes mots (graphique:annee) ## et 42 fois.", told.written().first().let { it.title to it.text })
        assertNull("une phrase vidée", told.stories.filterIsInstance<YearStory.Classic>().first().phrase)
        assertNull((told.stories.last() as YearStory.Closing).question)
        assertNull("un ancien rapport", KeptText.read("Une belle année.\n\nLe 1er mai, 9,5 : « Plage [avec Lou] »"))
    }

    @Test
    fun `la question finale est une question, et une correction se demande une fois`() {
        assertNull((year.tell("[graphique:mois]\nUn mois à part.\n\n[question]\nRepose-toi.").stories.last() as YearStory.Closing).question)
        val told = year.tell("[graphique:mois]\nMars à 9,9 semble à part.\n\n[question]\nEt toi ?")
        assertTrue(StoryRequest.correction(told).contains("un nombre"))
        assertTrue("même sans refus à nommer", StoryRequest.correction(year.tell("Désolé.")).startsWith("Rien de ta réponse"))
    }

    @Test
    fun `dix jours - une reponse courte n'est pas gonflee`() {
        val few = FakeYear.simple(listOf(50, 62, 75, 80, 71, 40, 30, 55, 60, 65))
        val told = few.tell("## Un début\nCe début semble calme.\n[jours:1]")
        assertEquals(listOf("texte:annee", "graphique:annee", "graphique:serie", "fin"), told.keys())
    }
}
