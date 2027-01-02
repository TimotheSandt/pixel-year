package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.DayRules
import java.time.LocalDate

/** Les jours derrière une story, du plus récent au plus ancien. */
data class StoryDetail(
    val dates: List<LocalDate>,
    /** De janvier à décembre. Vide si ces jours sont sur plusieurs années : « mars » y mêlerait tous les mois de mars. */
    val months: List<Month>,
    val tags: List<TagThere>,
    /** Chaque année, de la première à la dernière, même sans aucun de ces jours. Vide s'ils sont tous de la même. */
    val years: Map<Int, Month> = emptyMap(),
) {
    /** [average] nulle si aucun de ces jours n'est noté. */
    data class Month(val days: Int, val average: Int?)

    /** Un tag présent ces jours-là, et leur moyenne quand il y est. */
    data class TagThere(val tag: TagEntity, val average: Int?, val days: Int)
}

fun YearRecap.detailOf(story: YearStory): StoryDetail {
    val dates = when (story) {
        is YearStory.Classic -> story.topic.dates
        is YearStory.Written -> story.dates
        is YearStory.Closing -> emptyList()
    }
    val inside = dates.toSet()
    fun average(on: Collection<LocalDate>) = DayRules.mean(on.mapNotNull { days[it]?.score })
    fun part(on: List<LocalDate>) = StoryDetail.Month(on.size, average(on))
    val byYear = dates.groupBy { it.year }
    val years = byYear.keys
    return StoryDetail(
        dates.sortedDescending(),
        if (years.size > 1) emptyList() else (1..12).map { month -> part(dates.filter { it.monthValue == month }) },
        // Un tag que tous ces jours portent, c'est celui dont on parle : il n'apprend rien.
        pageOf<RecapPage.TagPortraits>()?.portraits.orEmpty().map { it.tag to it.dates.filter(inside::contains) }
            .filter { (_, on) -> on.size in FEWEST_DAYS until dates.size.coerceAtLeast(FEWEST_DAYS) }.sortedByDescending { it.second.size }.take(MOST_TAGS)
            .map { (tag, on) -> StoryDetail.TagThere(tag, average(on), on.size) },
        if (years.size > 1) (years.min()..years.max()).associateWith { part(byYear[it].orEmpty()) } else emptyMap(),
    )
}

private const val FEWEST_DAYS = 3
private const val MOST_TAGS = 4
