package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.ScoredDay
import fr.timothesandt.pixelyear.domain.Streak
import fr.timothesandt.pixelyear.domain.YearStats
import fr.timothesandt.pixelyear.domain.spread
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Un seul mois de ce récap : ses journées, ses textes et ses photos, et rien des autres. Une période qui le touche y est, avec tout
 * son texte. Les pages que trente jours ne permettent pas (mois, semaine type, évolutions) n'y sont pas.
 */
fun YearRecap.during(month: YearMonth): YearRecap {
    val (first, end) = month.atDay(1) to month.atEndOfMonth()
    fun inside(date: LocalDate) = date in first..end
    val kept = days.filterKeys(::inside)
    val items = pageOf<RecapPage.Memorables>()?.items.orEmpty().filter { (memorable) ->
        if (memorable is MemorablePeriod) memorable.record.period.let { it.start <= end && it.end >= first } else inside(memorable.date)
    }
    val inMonth = material.narrowed(::inside)
    return YearRecap(
        year, minOf(lastDay, end), ongoing && lastDay <= end, scopedPages(first, minOf(lastDay, end), kept, inMonth, items), kept,
        data?.copy(days = data.days.filterKeys(::inside), periodStars = data.periodStars.filter(::inside).toSet()),
        photos.filterKeys(::inside), writings.filter { it.from <= end && it.to >= first }, inMonth, partial,
    )
}

/**
 * Toutes ces années en un seul récap, qui porte le nom de la dernière. Une période à cheval sur deux années n'y est qu'une fois.
 * Nul s'il n'y en a aucune.
 */
fun List<YearRecap>.together(): YearRecap? {
    val years = sortedBy { it.year }
    val last = years.lastOrNull() ?: return null
    val days = years.flatMap { it.days.entries }.associate { it.key to it.value }
    val items = years.flatMap { it.pageOf<RecapPage.Memorables>()?.items.orEmpty() }.distinctBy { (it.memorable as? MemorablePeriod)?.record?.period?.id ?: it }
    val all = RecapMaterial(
        years.map { it.material.tagged }.merged({ it.id }) { a, b -> a + b },
        years.map { it.material.cities }.merged({ it }) { a, b -> a + b },
        years.map { it.material.categories }.merged({ it.id }) { a, b -> a + b },
        years.flatMap { it.material.photos }.distinctBy { it.photo.file },
    )
    val first = LocalDate.of(years.first().year, 1, 1)
    return YearRecap(
        last.year, last.lastDay, last.ongoing, scopedPages(first, last.lastDay, days, all, items), days, null,
        years.flatMap { it.photos.entries }.associate { it.key to it.value }, years.flatMap { it.writings }.distinctBy { it.id }.sortedBy { it.from }, all, years.any { it.partial },
    )
}

private fun RecapMaterial.narrowed(inside: (LocalDate) -> Boolean) = RecapMaterial(
    tagged.mapValues { (_, dates) -> dates.filter(inside).toSet() }.filterValues { it.isNotEmpty() },
    cities.mapValues { (_, dates) -> dates.filter(inside).toSet() }.filterValues { it.isNotEmpty() },
    categories.mapValues { (_, days) -> days.filter { inside(it.date) } }.filterValues { it.isNotEmpty() },
    photos.filter { inside(it.date) },
)

/** Une même clé peut avoir changé d'une année à l'autre (un tag relu de la base) : [id] la reconnaît, la plus récente la nomme. */
private fun <K, V> List<Map<K, V>>.merged(id: (K) -> Any?, join: (V, V) -> V): Map<K, V> {
    val all = LinkedHashMap<Any?, Pair<K, V>>()
    forEach { map -> map.forEach { (key, value) -> all[id(key)] = key to (all[id(key)]?.let { join(it.second, value) } ?: value) } }
    return all.values.toMap()
}

/** Les pages dont les stories et leur détail ont besoin, avec les seuils du récap d'année. */
private fun scopedPages(first: LocalDate, last: LocalDate, days: Map<LocalDate, DaySummary>, material: RecapMaterial, items: List<MemorableItem>): List<RecapPage> {
    val scored: List<ScoredDay> = days.values.toList().scored().sortedBy { it.date }
    val portraits = material.tagged.filterValues { it.size >= RecapRules.TAG_USE_DAYS }.map { (tag, dates) ->
        TagPortrait(tag, dates.sorted(), (1..12).map { month -> dates.count { it.monthValue == month } })
    }.sortedByDescending { it.days }
    return listOfNotNull(
        YearStats.of(scored)?.let { RecapPage.Overview(it, scored.size, ChronoUnit.DAYS.between(first, last).toInt() + 1, scored.map { day -> day.score }, Streak.longest(scored)) },
        if (portraits.isEmpty()) null else RecapPage.TagPortraits(portraits),
        YearRecap.places(scored, material.cities),
        if (items.isEmpty()) null else RecapPage.Memorables(items),
        if (material.photos.size < YearRecap.FEWEST_PHOTOS) null else RecapPage.Photos(material.photos.spread(YearRecap.PHOTOS), material.photos.size),
    )
}
