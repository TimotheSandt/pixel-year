package fr.timothesandt.pixelyear.ui.recap

import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.TagPortrait
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.DayPart
import fr.timothesandt.pixelyear.domain.DayRules
import fr.timothesandt.pixelyear.domain.MoodLevel
import fr.timothesandt.pixelyear.domain.Streak
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Les journées derrière un chiffre du récap. Écrit en texte ([key]) pour survivre à une journée ouverte puis corrigée :
 * au retour, ses jours se cherchent à nouveau dans le récap à jour.
 */
sealed interface DayGroup {
    data class InMonth(val month: Int) : DayGroup
    data class OnWeekday(val day: DayOfWeek) : DayGroup
    data class InPart(val part: DayPart) : DayGroup
    data class AtLevel(val level: MoodLevel) : DayGroup
    data class WithTag(val id: Long) : DayGroup
    data class WithPair(val first: Long, val second: Long) : DayGroup
    data class InCategory(val id: Long) : DayGroup
    data class NearCity(val city: String) : DayGroup
    data object Best : DayGroup
    data object Worst : DayGroup
    data object GoodStreak : DayGroup
    data object RatedStreak : DayGroup

    val key: String get() = when (this) {
        is InMonth -> "month/$month"
        is OnWeekday -> "weekday/$day"
        is InPart -> "part/$part"
        is AtLevel -> "level/$level"
        is WithTag -> "tag/$id"
        is WithPair -> "pair/$first/$second"
        is InCategory -> "category/$id"
        is NearCity -> "city/$city"
        Best -> "best"
        Worst -> "worst"
        GoodStreak -> "good"
        RatedStreak -> "rated"
    }

    companion object {
        fun of(key: String): DayGroup {
            val value = key.substringAfter('/', "")
            return when (key.substringBefore('/')) {
                "month" -> InMonth(value.toInt())
                "weekday" -> OnWeekday(DayOfWeek.valueOf(value))
                "part" -> InPart(DayPart.valueOf(value))
                "level" -> AtLevel(MoodLevel.valueOf(value))
                "tag" -> WithTag(value.toLong())
                "pair" -> WithPair(value.substringBefore('/').toLong(), value.substringAfter('/').toLong())
                "category" -> InCategory(value.toLong())
                "city" -> NearCity(value)
                "best" -> Best
                "worst" -> Worst
                "good" -> GoodStreak
                else -> RatedStreak
            }
        }
    }
}

/** [scores] : la valeur de chaque jour pour ce groupe, celle d'une catégorie ou la note globale. [average] : celle que le récap a montrée. */
data class GroupDays(val dates: List<LocalDate>, val scores: Map<LocalDate, Int>, val average: Int?, val portrait: TagPortrait? = null)

/** Nul si le récap n'a plus ce groupe. */
fun YearRecap.daysOf(group: DayGroup): GroupDays? {
    val global = days.mapNotNull { (date, day) -> day.score?.let { date to it } }.toMap()
    val rhythm = pageOf<RecapPage.Rhythm>()
    val portraits = pageOf<RecapPage.TagPortraits>()
    fun of(dates: Collection<LocalDate>?, scores: Map<LocalDate, Int> = global, portrait: TagPortrait? = null): GroupDays? {
        if (dates.isNullOrEmpty()) return null
        return GroupDays(dates.sorted(), scores, DayRules.mean(dates.mapNotNull(scores::get)), portrait)
    }
    fun Streak.dates() = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()
    return when (group) {
        is DayGroup.InMonth -> of(global.keys.filter { it.monthValue == group.month })
        is DayGroup.OnWeekday -> of(rhythm?.weekdays?.slices?.find { it.key == group.day }?.dates)
        is DayGroup.InPart -> rhythm?.parts?.slices?.find { it.key == group.part }?.let { slice -> of(slice.dates)?.copy(average = slice.average) }
        is DayGroup.AtLevel -> of(global.filterValues { MoodLevel.of(it) == group.level }.keys)
        is DayGroup.WithTag -> portraits?.of(group.id)?.let { of(it.dates, portrait = it) }
        is DayGroup.WithPair -> of(portraits?.pairs?.find { it.first.id == group.first && it.second.id == group.second }?.dates)
        is DayGroup.InCategory -> pageOf<RecapPage.Categories>()?.days?.get(group.id)?.associate { it.date to it.score }?.let { of(it.keys, it) }
        is DayGroup.NearCity -> of(pageOf<RecapPage.Places>()?.cities?.find { it.key == group.city }?.dates)
        DayGroup.Best -> of(portraits?.best?.dates)
        DayGroup.Worst -> of(portraits?.worst?.dates)
        DayGroup.GoodStreak -> of(rhythm?.good?.dates())
        DayGroup.RatedStreak -> of(rhythm?.rated?.dates())
    }
}
