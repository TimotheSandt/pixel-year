package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DayRulesTest {
    @Test
    fun `une journee n'est close qu'avec une note globale, meme nulle`() {
        assertFalse(DayRules.isClosed(null))
        assertTrue(DayRules.isClosed(0))
    }

    @Test
    fun `un critere suit la note globale sauf s'il a sa propre note`() {
        assertEquals(74, DayRules.effectiveCriterionScore(globalScore = 74, ownScore = null))
        assertEquals(20, DayRules.effectiveCriterionScore(globalScore = 74, ownScore = 20))
        assertEquals(20, DayRules.effectiveCriterionScore(globalScore = null, ownScore = 20))
        assertNull(DayRules.effectiveCriterionScore(globalScore = null, ownScore = null))
    }

    @Test
    fun `la note propre n'est gardee que si elle differe`() {
        assertNull(DayRules.ownCriterionScore(globalScore = 74, chosen = 74))
        assertEquals(75, DayRules.ownCriterionScore(globalScore = 74, chosen = 75))
        assertEquals(75, DayRules.ownCriterionScore(globalScore = null, chosen = 75))
        assertThrows(IllegalArgumentException::class.java) { DayRules.ownCriterionScore(50, 101) }
    }

    @Test
    fun `la proposition est la moyenne arrondie des moments`() {
        assertNull(DayRules.proposeGlobalScore(emptyList()))
        assertEquals(55, DayRules.proposeGlobalScore(listOf(38, 60, 82, 40)))
        assertEquals(51, DayRules.proposeGlobalScore(listOf(50, 51)))
    }
}
