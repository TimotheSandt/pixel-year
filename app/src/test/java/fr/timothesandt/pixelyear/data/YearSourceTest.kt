package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.MemorableThresholds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class YearSourceTest {
    private val first = LocalDate.of(2026, 3, 1)
    private val second = LocalDate.of(2026, 3, 2)
    private val third = LocalDate.of(2026, 3, 3)

    private fun moment(id: Long, date: LocalDate, vararg scores: Pair<Long, Int>) = MomentRecord(
        MomentEntity(id, date, LocalTime.NOON),
        scores.map { (category, score) -> MomentScoreEntity(id, category, score) },
    )

    private val source = YearSource(
        year = 2026,
        records = listOf(
            DayRecord(
                DayEntity(first, 95),
                listOf(CriterionScoreEntity(first, 1, 20)),
                listOf(moment(1, first, 1L to 100)),
            ),
            DayRecord(DayEntity(second), moments = listOf(moment(2, second, 1L to 40), moment(3, second, 1L to 61, 3L to 0))),
            DayRecord(DayEntity(third, 50)),
        ),
        thresholds = MemorableThresholds(),
        firstYear = 2026,
        allCategories = listOf(
            CriterionEntity(1, "Travail", 0),
            CriterionEntity(2, "Santé", 1),
            CriterionEntity(3, "Notée puis archivée", 2, archived = true),
            CriterionEntity(4, "Archivée", 3, archived = true),
        ),
    )

    @Test
    fun `la note globale par defaut, estimee quand elle manque`() {
        val data = source.data(null)
        assertEquals(listOf(95, 34, 50), listOf(first, second, third).map(data::scoreOf))
        assertTrue(data.isEstimated(second))
        assertFalse(data.isEstimated(first))
        assertEquals(3, data.ratedCount)
    }

    @Test
    fun `une categorie a ses propres valeurs et statistiques`() {
        val data = source.data(1)
        assertEquals(20, data.scoreOf(first))
        assertEquals("moyenne des moments, arrondie", 51, data.scoreOf(second))
        assertTrue(data.isEstimated(second))
        assertNull("pas notée : pixel vide", data.scoreOf(third))
        assertEquals(2, data.ratedCount)
        assertEquals(35.5, data.stats!!.average, 0.001)
        assertEquals(51, data.stats.highest.score)
        assertNull(source.data(2).stats)
    }

    @Test
    fun `memorable et relecture ne dependent pas de la categorie montree`() {
        val data = source.data(2)
        assertTrue(data.memorable(first).isNotEmpty())
        assertTrue(data.hasNotes(third))
    }

    @Test
    fun `une categorie archivee reste proposee si elle a ete notee dans l'annee`() {
        assertEquals(listOf(1L, 2L, 3L), source.categories.map { it.id })
    }
}
