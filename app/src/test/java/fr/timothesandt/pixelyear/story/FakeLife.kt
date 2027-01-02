package fr.timothesandt.pixelyear.story

import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.CriterionScoreEntity
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.PeriodRecord
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.TagEntity
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.YearSource
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import java.time.LocalDate
import kotlin.random.Random

/** Plusieurs années inventées, lues comme l'app les lit : une `YearSource` par année, toutes les périodes dans chacune. */
object FakeLife {
    val piano = TagEntity(1, "Piano")
    val garden = TagEntity(2, "Jardin")
    private val categories = listOf(CriterionEntity(1, "Sommeil", 0), CriterionEntity(2, "Énergie", 1))

    fun day(date: LocalDate, score: Int?, text: String? = null, vararg tags: TagEntity, starred: Boolean = false) =
        DayRecord(DayEntity(date, score, text, starred), emptyList(), tags = tags.toList())

    fun recaps(
        records: List<DayRecord>, today: LocalDate, periods: List<PeriodRecord> = emptyList(), photos: List<PhotoEntity> = emptyList(), cities: Map<String, Set<LocalDate>> = emptyMap(),
    ): List<YearRecap> = (records.minOf { it.day.date.year }..today.year).map { year ->
        YearRecap.of(
            YearSource(year, records.filter { it.day.date.year == year }, MemorableThresholds(), null, categories, periods, today), photos.filter { it.date.year == year },
            cities.mapValues { (_, dates) -> dates.filter { it.year == year }.toSet() }.filterValues { it.isNotEmpty() },
        )
    }

    /**
     * [years] années depuis 2023, finies le 31 décembre de la dernière. « Piano » disparaît après la première, « Jardin » arrive avec
     * la dernière et va avec de bonnes journées. [texts] par année, [tags] en tout.
     */
    fun of(years: Int, texts: Int = 40, tags: Int = 6): List<YearRecap> {
        val random = Random(years)
        val first = LocalDate.of(2023, 1, 1)
        val end = LocalDate.of(2023 + years, 1, 1)
        val others = (3..tags).map { TagEntity(it.toLong(), "Loisir ${"abcdefghijklmnopqrstuvwxyzàâéèêîôû"[it]}") }
        val records = generateSequence(first) { it.plusDays(1) }.takeWhile { it < end }.map { date ->
            val worn = buildList {
                if (date.year == 2023 && random.nextInt(4) == 0) add(piano)
                if (date.year == end.year - 1 && random.nextInt(3) == 0) add(garden)
                others.forEach { if (random.nextInt(12) == 0) add(it) }
            }
            val score = (50 + random.nextInt(-20, 21) + (if (garden in worn) 20 else 0) + (date.year - 2023) * 2).coerceIn(5, 99)
            val text = if (date.dayOfYear * texts / 365 != (date.dayOfYear - 1) * texts / 365) "Un jour de ${date.year} avec Camille, et le numéro ${date.dayOfYear} du carnet." else null
            DayRecord(
                DayEntity(date, score, text, manuallyMemorable = date.dayOfYear == 200), listOf(CriterionScoreEntity(date, 1, 30 + random.nextInt(50)), CriterionScoreEntity(date, 2, 30 + random.nextInt(50))), tags = worn,
            )
        }.toList()
        val photos = List(20) { PhotoEntity(it + 1L, first.plusDays(it * 17L), "00000000-0000-0000-0000-%012d.jpg".format(it + 1)) }
        val cities = mapOf("Lyon" to records.map { it.day.date }.filter { it.monthValue != 8 }.toSet(), "Annecy" to records.map { it.day.date }.filter { it.monthValue == 8 }.toSet())
        return recaps(records, end, photos = photos, cities = cities)
    }
}
