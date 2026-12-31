package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class CategoryReminderRulesTest {
    private val day = LocalDate.of(2026, 9, 16)
    private val nine = LocalTime.of(9, 0)
    private val night = LocalTime.of(0, 30)

    @Test
    fun `le prochain rappel est aujourd'hui avant l'heure, demain apres`() {
        assertEquals(day, CategoryReminderRules.next(day.atTime(8, 59), nine))
        assertEquals(day.plusDays(1), CategoryReminderRules.next(day.atTime(9, 0), nine))
    }

    @Test
    fun `regle apres minuit, il parle de la veille`() {
        assertEquals(day, CategoryReminderRules.next(day.atTime(22, 0), night))
        assertEquals(day.minusDays(1), CategoryReminderRules.next(day.atTime(0, 10), night))
        assertTrue(CategoryReminderRules.shouldNotify(day, night, day.plusDays(1).atTime(0, 31), false, day, null))
    }

    @Test
    fun `un rappel passe mais pas envoye reste du jusqu'au soir`() {
        assertEquals(day, CategoryReminderRules.overdue(day.atTime(14, 0), nine, null))
        assertEquals(day, CategoryReminderRules.overdue(day.atTime(14, 0), nine, day.minusDays(1)))
        assertNull("déjà envoyé", CategoryReminderRules.overdue(day.atTime(14, 0), nine, day))
        assertNull("pas encore l'heure", CategoryReminderRules.overdue(day.atTime(8, 0), nine, null))
    }

    @Test
    fun `rien si la categorie est notee, si le rappel est vieux ou deja parti`() {
        fun notify(
            noted: Boolean = false,
            today: LocalDate = day,
            time: LocalTime = nine,
            first: LocalDate = day,
            sent: LocalDate? = null,
        ) =
            CategoryReminderRules.shouldNotify(day, nine, today.atTime(time), noted, first, sent)
        assertTrue(notify())
        assertFalse(notify(noted = true))
        assertFalse(notify(today = day.plusDays(1)))
        assertFalse("avant l'heure", notify(time = LocalTime.of(8, 59)))
        assertFalse(notify(first = day.plusDays(1)))
        assertFalse(notify(sent = day))
    }
}
