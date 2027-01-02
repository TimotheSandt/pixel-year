package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.domain.DayRules
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.StoryRules
import fr.timothesandt.pixelyear.domain.fewest
import fr.timothesandt.pixelyear.domain.most
import fr.timothesandt.pixelyear.domain.shownQuotes
import java.time.LocalDate
import kotlin.math.sign

/** Une story d'un récap, prête à jouer. [key] : la même d'un calcul à l'autre, pour la retrouver au retour. */
sealed interface YearStory {
    val key: String

    /** Ce que l'app dessine. [phrase] : celle de l'IA, en bas, ou nulle. */
    data class Classic(val topic: Topic, val phrase: String? = null) : YearStory {
        override val key get() = topic.id
    }

    /** Ce que l'IA a écrit. Tous les chiffres à côté viennent des constats [support], jamais de son texte. */
    data class Written(val title: String?, val text: String, val support: List<Finding>, val figure: Finding?, val facts: List<Fact>, val mood: Int) : YearStory {
        override val key get() = "texte:" + support.joinToString(",") { it.key }
        /** Les jours des calculs et ceux des textes. */
        val dates: List<LocalDate> get() = support.flatMap { it.dates }.distinct().sorted()
    }

    /** La dernière, qui ne se ferme pas seule. [byAi] : des phrases d'une IA sont passées avant. */
    data class Closing(val question: String?, val byAi: Boolean) : YearStory {
        override val key get() = "fin"
    }
}

/** Pourquoi les stories sont celles de l'app alors qu'une IA a répondu. */
enum class Unusable { EMPTY, NOTHING_KEPT }

data class Refused(val what: String, val why: Refusal)

/**
 * Un récap raconté. [phrases] : les petites phrases de l'IA par story classique, pour la page du récap.
 * [text] : la réponse après contrôle, en lignes à repères lisibles et corrigeables : c'est elle qu'on garde.
 */
data class Telling(val stories: List<YearStory>, val unusable: Unusable? = null, val refused: List<Refused> = emptyList(), val phrases: Map<String, String> = emptyMap(), val text: String? = null) {
    val byAi: Boolean get() = text != null
}

/** Sans IA : tout ce que l'app sait montrer, sans deux stories qui se répètent. Vide s'il n'a pas assez de jours. */
fun StoryTopics.classic(unusable: Unusable? = null, refused: List<Refused> = emptyList()): Telling {
    if (!isEnough) return Telling(emptyList(), unusable, refused)
    var quotes = 0
    var albums = 0
    val shown = topics.filter { topic ->
        when {
            topic.quote != null -> quotes++ < scope.shownQuotes
            topic.id.startsWith("photos:tag:") -> albums++ < 1
            else -> true
        }
    }
    val kept = shown - spare(shown).take((shown.size - (scope.most - 1)).coerceAtLeast(0)).toSet()
    return Telling(kept.take(scope.most - 1).map { YearStory.Classic(it) } + YearStory.Closing(null, byAi = false), unusable, refused)
}

/**
 * LE point de branchement de la réponse d'une IA : quelle que soit l'IA et le format, sa réponse n'entre dans les stories et dans
 * la page du récap que par ici. [answer] nulle : personne n'a écrit. [trusted] : la personne a corrigé ce texte elle-même, ses
 * mots ne sont plus à contrôler ; ou une autre relecture s'en est chargée (`PageCheck`). [keys] : ce que désignaient les numéros
 * de la demande ([StoryRequest.keys]) ; une journée notée depuis les a peut-être décalés. Une réponse inutilisable donne les
 * stories de l'app, avec la raison.
 */
fun StoryTopics.tell(answer: String?, trusted: Boolean = false, keys: List<String>? = null): Telling {
    // Un numéro que la demande n'avait pas ne désigne rien, même s'il existe ici.
    fun finding(reference: String): Finding? {
        val number = reference.toIntOrNull()
        return this.finding(if (number == null || keys == null) reference else keys.getOrNull(number - 1).orEmpty())
    }

    // Une citation se demande par son rang, et se garde par sa journée, son moment ou sa période.
    fun topic(id: String): Topic? = if (keys == null) this.topic(id) else if (StoryRequest.isRank(id)) keys.firstNotNullOfOrNull { it.substringAfter("$id=", "").takeIf { key -> key.isNotEmpty() } }?.let { this.topic(it) } else this.topic(id)
    if (answer == null || !isEnough) return classic()
    if (answer.isBlank()) return classic(Unusable.EMPTY)
    val reading = StoryReader.read(answer)
    val refused = mutableListOf<Refused>()
    val stories = mutableListOf<YearStory>()
    val said = mutableListOf<String>()

    fun refusalOf(text: String, known: String, longest: Int, way: Int = 0, words: List<Words> = emptyList(), names: () -> List<Words> = { emptyList() }): Refusal? = when {
        text.isBlank() || StoryCheck.plain(text).length > (if (trusted) StoryCheck.LONGEST_TRUSTED else longest) -> Refusal.LENGTH
        said.any { StoryCheck.alike(it, text) } -> Refusal.REPEATED
        trusted -> null
        StoryCheck.isReversed(text, way) -> Refusal.WRONG_WAY
        else -> StoryCheck.refusal(text, "$known $named", quotes.map { it.quote.text } + words.map { it.text }, namedYear, words.joinToString(" ") { "${it.head} ${it.tags.joinToString(" ") { tag -> "« $tag »" }} ${it.text}" }, { names().joinToString(" ") { "${it.head} ${it.text}" } }, words.size)
    }

    reading.pieces.forEach { piece ->
        when (piece) {
            is Piece.Classic -> {
                val topic = topic(piece.id)
                val why = if (topic == null) Refusal.UNKNOWN_STORY else Refusal.REPEATED.takeIf { stories.any { it.key == topic.id } }
                if (topic == null || why != null) {
                    refused += Refused(piece.id, checkNotNull(why))
                    return@forEach
                }
                // « La moyenne de chaque mois » sous le dessin des mois : la liste de la demande, recopiée.
                val no = piece.phrase?.let { said -> Refusal.REPEATED.takeIf { !trusted && StoryCheck.repeats(said, topic.summary) } ?: refusalOf(said, knownOf(topic), StoryCheck.LONGEST_PHRASE, wayOf(topic), names = { wordsOn(topic.dates) }) }
                if (no != null) refused += Refused(piece.phrase, no)
                val phrase = piece.phrase?.takeIf { no == null }?.also { said += it }
                stories += YearStory.Classic(topic, phrase)
            }
            is Piece.Written -> {
                // Trop de phrases : les premières suffisent. Une phrase coupée au milieu, non.
                val text = if (trusted) piece.text else StoryCheck.sentences(piece.text).take(StoryCheck.MOST_SENTENCES).joinToString(" ")
                // Un texte tout simple ne cite rien : on lui cherche les constats dont il reprend les nombres et les noms.
                val support = piece.support?.mapNotNull(::finding)?.distinct()?.take(StoryCheck.MOST_SUPPORT) ?: supportOf(text)
                val title = piece.title?.takeIf { it.length <= StoryCheck.LONGEST_TITLE }
                val why = when {
                    support.isEmpty() -> Refusal.NO_SUPPORT
                    stories.any { it is YearStory.Written && it.support.toSet() == support.toSet() } -> Refusal.REPEATED
                    else -> refusalOf(listOfNotNull(title?.trimEnd('.')?.plus("."), text).joinToString(" "), knownOf(support), StoryCheck.LONGEST_TEXT + StoryCheck.LONGEST_TITLE, wayOf(support), support.mapNotNull { it.words })
                }
                if (why != null) {
                    refused += Refused(title ?: text.take(60), why)
                    return@forEach
                }
                said += text
                val figure = piece.figure?.let(::finding)?.takeIf { it.fact != null }
                val facts = support.mapNotNull { it.fact }.filter { it != figure?.fact }.distinct().take(MOST_FACTS)
                stories += YearStory.Written(title, text, support, figure, facts, moodOf(support) ?: average)
            }
        }
    }
    val question = reading.question?.takeIf { asked ->
        val why = refusalOf(asked, findings.filter { it.words == null }.joinToString(" ") { it.text }, StoryCheck.LONGEST_QUESTION, words = findings.mapNotNull { it.words }) ?: Refusal.LENGTH.takeIf { !asked.trim().endsWith('?') }
        if (why != null) refused += Refused(asked, why)
        why == null
    }
    val byAi = stories.any { it is YearStory.Written || it is YearStory.Classic && it.phrase != null }
    if (!byAi && question == null) return classic(Unusable.NOTHING_KEPT, refused)
    val complete = completed(stories.take(scope.most - 1), reading.formatted)
    val phrases = complete.filterIsInstance<YearStory.Classic>().mapNotNull { story -> story.phrase?.let { story.topic.id to it } }.toMap()
    return Telling(complete + YearStory.Closing(question, byAi = true), null, refused, phrases, written(complete, question))
}

/** Ce que la personne a écrit ces jours-là : une phrase sous un dessin peut nommer qui y était. */
private fun StoryTopics.wordsOn(dates: List<LocalDate>): List<Words> = dates.toSet().let { days -> findings.filter { finding -> finding.words != null && finding.dates.any { it in days } }.mapNotNull { it.words } }

/** La note du premier calcul cité ; sinon la moyenne de celles des textes. */
private fun moodOf(support: List<Finding>): Int? = support.firstNotNullOfOrNull { finding -> finding.mood.takeIf { finding.words == null } } ?: DayRules.mean(support.mapNotNull { it.mood })

/** Une phrase peut toujours nommer l'année dont on parle, ou son mois. « Depuis le début » n'en a pas : seuls les appuis en donnent. */
private val StoryTopics.namedYear: Int? get() = recap.year.takeIf { scope != RecapScope.All }
private val StoryTopics.named: String get() = if (scope is RecapScope.Month) scope.title.lowercase() else ""

/** 1 ou -1 quand une story ne compare qu'un groupe de jours aux autres, 0 sinon. */
private fun wayOf(topic: Topic): Int = (topic.scene as? Scene.Versus)?.takeIf { topic.isOfTag || topic.id == "graphique:nuits" }?.let { (it.first.score - it.second.score).sign } ?: 0

/** De même pour une story rédigée, si elle ne s'appuie que sur ce groupe-là. */
private fun StoryTopics.wayOf(support: List<Finding>): Int = support.filter { it.words == null }.map { "graphique:" + it.key.replace('.', ':').removeSuffix(":semaine") }.distinct().singleOrNull()?.let(::topic)?.let { wayOf(it) } ?: 0

private fun knownOf(topic: Topic) = listOf(topic.title, topic.summary, topic.note.orEmpty()).plus(topic.facts.flatMap { listOf(it.value, it.label) }).joinToString(" ") + " " + when (val scene = topic.scene) {
    is Scene.Bars -> scene.rows.joinToString(" ") { "${it.name} ${it.value}" }
    is Scene.Tiles -> scene.rows.joinToString(" ") { "${it.score?.let(Score::format).orEmpty()} ${it.title} ${it.detail}" }
    is Scene.Months -> scene.months.joinToString(" ") { "${French.month(it.month)} ${Score.format(it.average)}" } + " " + scene.seasons.joinToString(" ") { label(it.key) }
    is Scene.Versus -> "${scene.first.label} ${scene.second.label}"
    is Scene.Run -> scene.days.joinToString(" ") { French.day(it.date) }
    is Scene.Big -> "${scene.value} ${scene.label}"
    // Ce que la personne a écrit est sous les yeux : on peut en parler.
    is Scene.Words -> "${scene.text} ${scene.from}"
    is Scene.Years -> "${Score.format(scene.average)} ${scene.rows.joinToString(" ") { "${it.year}" }}"
    is Scene.Pixels, is Scene.Photos -> ""
}

private fun knownOf(support: List<Finding>) = support.filter { it.words == null }.joinToString(" ") { "${it.text} ${it.fact?.let { fact -> "${fact.value} ${fact.label}" }.orEmpty()}" }

/** Les constats qui suffisent à justifier un texte sans appui écrit : ceux dont il reprend un nom ou un chiffre. */
private fun StoryTopics.supportOf(text: String): List<Finding> {
    val plain = StoryCheck.plain(text).lowercase()
    val decimals = Regex("""\d+,\d""").findAll(plain).map { it.value }.toSet()
    return findings.filter { it.words == null }.filter { finding ->
        val known = StoryCheck.plain(finding.text).lowercase()
        val names = Regex("""« ([^»]*) »""").findAll(known).map { it.groupValues[1] }.toList()
        val month = finding.key.removePrefix("mois.").toIntOrNull()?.takeIf { finding.key.startsWith("mois.") }?.let { French.month(it) }
        names.isNotEmpty() && names.all { it in plain } || month != null && Regex("""(?<!\p{L})$month(?!\p{L})""") in plain || decimals.any { it in known }
    }.take(MOST_SUPPORT)
}

/** Au moins deux stories de l'app, et le minimum de la portée si elle a de quoi. Un texte sans mise en forme reçoit les mois et deux citations. */
private fun StoryTopics.completed(stories: List<YearStory>, formatted: Boolean): List<YearStory> {
    val result = stories.toMutableList()
    fun missing() = topics.filter { topic -> result.none { it.key == topic.id } }
    if (!formatted) {
        val wanted = missing().let { all -> all.filter { it.id == "graphique:mois" } + all.filter { it.quote != null }.take(scope.shownQuotes) }
        // Réparties entre les paragraphes, et non toutes à la fin.
        wanted.forEachIndexed { i, topic -> if (result.size < scope.most - 1) result.add((1 + 2 * i).coerceAtMost(result.size), YearStory.Classic(topic)) }
    }
    while (result.size < scope.most - 1 && (result.count { it is YearStory.Classic } < StoryRules.FEWEST_CLASSIC || result.size < scope.fewest - 1)) {
        result += YearStory.Classic(missing().firstOrNull() ?: break)
    }
    return result
}

/** Les stories de l'app, avec quelques phrases déjà relues, par identifiant : ce que l'IA du téléphone sait faire. */
fun StoryTopics.withPhrases(phrases: Map<String, String>): String =
    written(classic().stories.filterIsInstance<YearStory.Classic>().map { it.copy(phrase = phrases[it.topic.id]) }, null)

/** La réponse contrôlée, en lignes à repères. Les constats y sont par leur clé : leur numéro change quand une journée change. */
private fun written(stories: List<YearStory>, question: String?): String = (
    stories.map { story ->
        when (story) {
            is YearStory.Classic -> listOfNotNull("[${story.topic.id}]", story.phrase)
            is YearStory.Written -> listOfNotNull("[${StoryReader.START}]", story.title?.let { "## $it" }, story.text, "[jours:${story.support.joinToString(", ") { it.key }}]", story.figure?.let { "[chiffre:${it.key}]" })
            is YearStory.Closing -> emptyList()
        }.joinToString("\n")
    } + listOfNotNull(question?.let { "[question]\n$it" })
    ).joinToString("\n\n")

private const val MOST_FACTS = 3
private const val MOST_SUPPORT = 4
