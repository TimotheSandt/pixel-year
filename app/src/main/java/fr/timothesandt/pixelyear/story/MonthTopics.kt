package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.Chance
import fr.timothesandt.pixelyear.domain.Contrast
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.StoryRules
import fr.timothesandt.pixelyear.domain.longestStreaks
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Les sujets d'un mois. Trente jours ne disent rien d'une saison, d'une semaine type ni d'une évolution : rien ici n'en parle.
 * [recap] : ce mois seulement (`YearRecap.during`). [before] : les journées notées du mois d'avant.
 */
internal class MonthTopics(private val month: YearMonth, recap: YearRecap, private val before: List<ScoredDay>) : TopicBuilder(RecapScope.Month(month), recap) {
    override val mark = "mensuel"
    override val within = "dans le mois"
    override val ofWhole = "du mois"
    override val first: LocalDate = month.atDay(1)
    private val name = French.monthOf(month)

    override fun subjects() {
        pixels()
        extremes(recap.pageOf<RecapPage.Overview>() ?: return)
        gaps()
        places(ranked = false)
        images("photos:mensuel")
        // Ses deux extrêmes ont déjà leur story : ici, seulement ce que la personne a marqué.
        memorables(fewest = 1, chosen = true)
        topics += quotes.map(::words)
        if (topics.size < StoryRules.MONTH_FEWEST - 1) noted()
    }

    /** Une seule story de tag, et ce que les autres disent déjà. Jamais les pixels, les extrêmes ni la citation. */
    override fun spare(shown: List<Topic>): List<Topic> {
        fun named(vararg ids: String) = ids.mapNotNull { id -> shown.find { it.id == id } }
        // Une comparaison qui ne conclut rien part bien avant une comparaison nette.
        val unsure = shown.filter { it.id == id("moyenne") && it.note != null }
        return (shown.filter { it.isOfTag }.drop(1) + named(id("endroits")) + unsure + named(id("memorables"), "photos:mensuel", id("moyenne"), id("tags"))).distinct()
    }

    private fun pixels() {
        val elapsed = ChronoUnit.DAYS.between(first, last).toInt() + 1
        topics += Topic(
            id("pixels"), "${scored.size} jours, un par un", Scene.Pixels(average, month), levels(elapsed), scored.map { it.date },
            "Peu de jours notés : ces chiffres ne disent pas tout du mois.".takeIf { scored.size < FEW_DAYS },
            summary = "le mois en pixels, sa moyenne (${Score.format(average)}) et la répartition des notes",
        )
        find(key("moyenne"), "Moyenne ${French.of(name)} : ${Score.format(average)}, sur ${days(scored.size)} notés.", scored.map { it.date }, "notés", average, Fact(Score.format(average), "de moyenne sur le mois"))
        findLevels(key("bons"), key("durs"))
    }

    /** L'écart avec le mois d'avant et ceux des tags : jugés ensemble, pour ne pas multiplier les occasions de se tromper. */
    private fun gaps() {
        val past = Contrast.between(before, scored)
        val tags = portraits.mapNotNull { portrait -> Contrast.of(scored, portrait.dates.toSet())?.let { portrait.tag to it } }
        val kept = Chance.kept(listOfNotNull(past?.chance) + tags.map { it.second.chance })
        if (past != null) monthBefore(past, isSolid = kept.first() && past.isWide)
        val solid = tags.filterIndexed { i, (_, it) -> kept[i + kept.size - tags.size] && it.isWide }.sortedByDescending { (_, it) -> abs(it.gap) }
        solid.forEachIndexed { rank, (tag, it) -> versus(tag, it.with.map { day -> day.date }, it.withAverage, it.withoutAverage, it.without.size, asTopic = rank < MOST_TAGS) }
        if (solid.isEmpty()) mostTags()
        portraits.take(5).forEach { find(key("presence.${it.tag.id}"), "${it.tag.quoted} : ${days(it.days)} dans le mois.", it.dates, "avec ${it.tag.quoted}", averageOf(it.dates).takeIf { _ -> it.days >= StoryRules.AVERAGE_DAYS }, Fact("${it.days}", "jours avec ${it.tag.quoted}", ReportPart.TAGS), ReportPart.TAGS) }
    }

    private fun monthBefore(both: Contrast, isSolid: Boolean) {
        val past = French.monthOf(month.minusMonths(1))
        val (now, then) = both.withAverage to both.withoutAverage
        topics += Topic(
            id("moyenne"), "${French.sentence(French.month(month.minusMonths(1).monthValue))}, puis ${French.month(month.monthValue)}",
            Scene.Versus(Scene.Side(then, past), Scene.Side(now, name)),
            listOfNotNull(
                Fact(signed(both.gap), "d’un mois à l’autre").takeIf { isSolid },
                Fact("${both.without.size} → ${both.with.size}", "jours notés"),
            ),
            scored.map { it.date }, UNSURE.takeIf { !isSolid },
            summary = "la moyenne ${French.of(past)} (${Score.format(then)}) et celle ${French.of(name)} (${Score.format(now)})" + if (isSolid) "" else ", sans écart net",
        )
        find(
            key("avant"), "${French.sentence(past)} : ${Score.format(then)} de moyenne sur ${days(both.without.size)} ; $name : ${Score.format(now)} sur ${days(both.with.size)}. " + if (isSolid) "L’écart est net." else UNSURE,
            scored.map { it.date }, "notés", now, if (isSolid) Fact(signed(both.gap), "par rapport à ${French.month(month.minusMonths(1).monthValue)}") else null,
        )
    }

    /** Les égalités sont toutes nommées ; si toutes les notes sont égales, aucune journée ne sort du lot. */
    private fun extremes(page: RecapPage.Overview) {
        val (high, low) = page.stats.highest to page.stats.lowest
        if (high.score == low.score) return
        fun named(dates: List<LocalDate>) = dates.singleOrNull()?.let(::full) ?: "Les ${French.list(dates.map { if (it.dayOfMonth == 1) "1er" else "${it.dayOfMonth}" })} ${French.month(month.monthValue)}"
        // « Note maximale » : à égalité, aucune journée n'est la meilleure, et `StoryCheck` refuse alors qu'on le dise.
        val one = high.dates.size == 1 && low.dates.size == 1
        topics += Topic(
            id("extremes"), if (one) "La plus haute, la plus basse" else "Tes notes extrêmes",
            Scene.Tiles(
                listOf(
                    Scene.Tile(high.score, named(high.dates), if (high.dates.size == 1) "Ta meilleure journée" else "Note maximale, à égalité"),
                    Scene.Tile(low.score, named(low.dates), if (low.dates.size == 1) "Ta journée la plus dure" else "Note minimale, à égalité"),
                ),
            ),
            dates = (high.dates + low.dates).sorted(),
            summary = "la note maximale (${Score.format(high.score)}, ${named(high.dates).lowercase()}) et la minimale (${Score.format(low.score)}, ${named(low.dates).lowercase()})",
        )
        find(key("haut"), if (high.dates.size == 1) "La journée la plus haute : ${full(high.dates.single()).lowercase()}, ${Score.format(high.score)}." else "Note maximale, ${Score.format(high.score)}, à égalité : ${named(high.dates).lowercase()}.", high.dates, mood = high.score, fact = Fact(Score.format(high.score), "de note maximale"))
        find(key("bas"), if (low.dates.size == 1) "La journée la plus basse : ${full(low.dates.single()).lowercase()}, ${Score.format(low.score)}." else "Note minimale, ${Score.format(low.score)}, à égalité : ${named(low.dates).lowercase()}.", low.dates, mood = low.score, fact = Fact(Score.format(low.score), "de note minimale"))
    }

    /** Un mois sans rien d'autre que des notes toutes pareilles : combien de jours ont été notés, et la plus longue suite. */
    private fun noted() {
        val run = longestStreaks(scored.map { it.date }).firstOrNull()
        topics += Topic(
            id("suivi"), "Un mois noté", Scene.Big("${scored.size}", "jours notés\nsur ${month.lengthOfMonth()}"),
            listOfNotNull(run?.let { Fact("${it.days}", "jours notés de suite, du ${day(it.first)} au ${day(it.last)}") }),
            scored.map { it.date }, summary = "combien de jours du mois sont notés (${scored.size} sur ${month.lengthOfMonth()})",
        )
    }

    private companion object {
        const val FEW_DAYS = 10
        const val MOST_TAGS = 2
        const val UNSURE = "L’écart est trop petit ou trop incertain pour en conclure quelque chose."
    }
}
