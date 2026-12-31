package fr.timothesandt.pixelyear.domain

import fr.timothesandt.pixelyear.domain.ReminderKind.EVENING
import fr.timothesandt.pixelyear.domain.ReminderKind.MORNING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ReminderRulesTest {
    private val day = LocalDate.of(2026, 9, 16)
    private val default = ReminderSettings()

    private fun next(now: LocalDateTime, settings: ReminderSettings = default) = ReminderRules.next(now, settings)

    @Test
    fun `le prochain rappel alterne matin et soir`() {
        assertEquals(Reminder(MORNING, day.minusDays(1)), next(day.atTime(8, 59)))
        assertEquals(Reminder(EVENING, day), next(day.atTime(9, 0)))
        assertEquals(Reminder(EVENING, day), next(day.atTime(21, 29)))
        assertEquals(Reminder(MORNING, day), next(day.atTime(21, 30)))
        assertEquals(day.plusDays(1).atTime(9, 0), default.timeOf(MORNING, day))
    }

    @Test
    fun `l'heure et la relance sont reglables`() {
        val early = ReminderSettings(LocalTime.of(20, 0), followUp = false)
        assertEquals(Reminder(EVENING, day), next(day.atTime(8, 0), early))
        assertEquals(Reminder(EVENING, day.plusDays(1)), next(day.atTime(20, 0), early))
        assertFalse(
            ReminderRules.shouldNotify(Reminder(MORNING, day), early, day.plusDays(1).atTime(9, 0), null, day, null),
        )
    }

    @Test
    fun `regle apres minuit, le rappel parle de la journee qui vient de finir`() {
        val late = ReminderSettings(LocalTime.of(0, 30))
        assertEquals(Reminder(EVENING, day), next(day.atTime(22, 0), late))
        assertEquals(day.plusDays(1).atTime(0, 30), late.timeOf(EVENING, day))
        assertTrue(ReminderRules.shouldNotify(Reminder(EVENING, day), late, day.plusDays(1).atTime(0, 30), null, day, null))
        assertEquals(Reminder(MORNING, day), next(day.plusDays(1).atTime(0, 30), late))
    }

    @Test
    fun `un rappel passe mais pas encore envoye reste du`() {
        assertEquals(Reminder(EVENING, day), ReminderRules.overdue(day.atTime(21, 32), default) { null })
        assertEquals(Reminder(MORNING, day.minusDays(1)), ReminderRules.overdue(day.atTime(9, 5), default) { day.minusDays(2) })
        assertNull(ReminderRules.overdue(day.atTime(8, 0), default) { null })
        assertNull(
            "le rappel du soir envoyé, la relance du matin ne revient pas",
            ReminderRules.overdue(day.atTime(21, 32), default) { if (it == EVENING) day else null },
        )
    }

    private fun shouldNotify(
        kind: ReminderKind,
        today: LocalDate,
        score: Int? = null,
        firstDay: LocalDate = LocalDate.of(2026, 1, 1),
        sent: LocalDate? = null,
    ) = ReminderRules.shouldNotify(Reminder(kind, day), default, today.atTime(22, 0), score, firstDay, sent)

    @Test
    fun `jamais avant l'heure, meme si un saut d'horloge livre l'alarme trop tot`() {
        fun at(hour: Int, minute: Int) =
            ReminderRules.shouldNotify(Reminder(EVENING, day), default, day.atTime(hour, minute), null, day, null)
        assertFalse(at(21, 29))
        assertTrue(at(21, 30))
    }

    @Test
    fun `rien si la journee est close`() {
        assertTrue(shouldNotify(EVENING, day))
        assertFalse(shouldNotify(EVENING, day, score = 0))
        assertFalse(shouldNotify(MORNING, day.plusDays(1), score = 74))
    }

    @Test
    fun `une seule relance, le lendemain`() {
        assertTrue(shouldNotify(MORNING, day.plusDays(1), sent = day.minusDays(1)))
        assertFalse("déjà envoyée", shouldNotify(MORNING, day.plusDays(1), sent = day))
        assertFalse("alarme arrivée un jour trop tard", shouldNotify(MORNING, day.plusDays(2)))
        assertFalse("rappel du soir arrivé après minuit", shouldNotify(EVENING, day.plusDays(1)))
    }

    @Test
    fun `rien pour une journee d'avant l'installation`() {
        assertFalse(shouldNotify(MORNING, day.plusDays(1), firstDay = day.plusDays(1)))
        assertTrue(shouldNotify(MORNING, day.plusDays(1), firstDay = day))
    }
}
