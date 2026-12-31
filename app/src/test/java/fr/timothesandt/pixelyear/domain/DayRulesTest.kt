package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayRulesTest {
    @Test
    fun `une journee n'est close qu'avec une note globale, meme nulle`() {
        assertFalse(DayRules.isClosed(null))
        assertTrue(DayRules.isClosed(0))
    }

    @Test
    fun `sans aucune note, pas d'estimation`() {
        assertNull(DayRules.estimate(emptyList()))
    }

    @Test
    fun `une categorie de la journee pese deux fois celle d'un moment`() {
        assertEquals(70, DayRules.estimate(dayCategories = listOf(60, 80)))
        // (2 × 80 + 1 × 20) / 3
        assertEquals(60, DayRules.estimate(dayCategories = listOf(80), momentCategories = listOf(20)))
        // (2 × 80 + 20 + 30) / 4 = 52,5
        assertEquals(53, DayRules.estimate(dayCategories = listOf(80), momentCategories = listOf(20, 30)))
        assertEquals(25, DayRules.estimate(emptyList(), momentCategories = listOf(20, 30)))
    }

    @Test
    fun `une categorie vaut sa note de la journee, sinon la moyenne de ses moments`() {
        assertEquals(80, DayRules.categoryScore(80, listOf(10, 20)))
        assertEquals(15, DayRules.categoryScore(null, listOf(10, 20)))
        assertEquals(0, DayRules.categoryScore(0, listOf(100)))
        assertNull(DayRules.categoryScore(null, emptyList()))
    }

    @Test
    fun `les notes globales des moments ne servent que sans categorie`() {
        assertEquals(55, DayRules.estimate(emptyList(), emptyList(), momentGlobals = listOf(40, 70)))
        assertEquals(20, DayRules.estimate(emptyList(), listOf(20), momentGlobals = listOf(100)))
        assertEquals(0, DayRules.estimate(listOf(0), emptyList(), momentGlobals = listOf(100)))
    }
}
