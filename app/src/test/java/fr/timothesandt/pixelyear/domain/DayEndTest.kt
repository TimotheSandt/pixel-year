package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class DayEndTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2026, 9, 16)
    private val four = DayEnd(4)
    private val reminders = ReminderSettings()

    @Test
    fun `avant la fin on est encore la veille, a partir d'elle le nouveau jour`() {
        assertEquals(day.minusDays(1), four.dayOf(day.atTime(0, 0)))
        assertEquals(day.minusDays(1), four.dayOf(day.atTime(3, 59)))
        assertEquals(day, four.dayOf(day.atTime(4, 0)))
        assertEquals(day, four.dayOf(day.atTime(23, 59)))
        assertEquals("le 1er janvier à 1 h", LocalDate.of(2026, 12, 31), four.dayOf(LocalDate.of(2027, 1, 1).atTime(1, 0)))
        assertEquals("année bissextile", LocalDate.of(2028, 2, 29), four.dayOf(LocalDate.of(2028, 3, 1).atTime(3, 59)))
    }

    @Test
    fun `minuit ne change rien a la date du calendrier`() {
        for (hour in 0..23) assertEquals(day, DayEnd().dayOf(day.atTime(hour, 30)))
        assertEquals(day.atStartOfDay(paris), DayEnd().startOf(day, paris))
        assertFalse(DayEnd().isAfterMidnight(LocalTime.MIDNIGHT))
    }

    @Test
    fun `aux changements d'heure, le jour n'avance qu'une fois et ne revient jamais`() {
        // L'été commence le 29 mars 2026 à 2 h, l'hiver le 25 octobre à 3 h.
        for (change in listOf(LocalDate.of(2026, 3, 29), LocalDate.of(2026, 10, 25))) {
            for (hour in 0..DayEnd.LATEST) {
                val end = DayEnd(hour)
                val start = change.minusDays(1).atTime(12, 0).atZone(paris).toInstant()
                val days = (0L until 24 * 60).map { end.dayOf(LocalDateTime.ofInstant(start.plusSeconds(it * 60), paris)) }
                assertEquals("$change, $hour h", days.sorted(), days)
                // L'alarme des widgets sonne à la minute où le jour change.
                val changed = start.plusSeconds(days.indexOfFirst { it == change } * 60L)
                assertEquals("$change, $hour h", changed, end.startOf(change, paris).toInstant())
            }
        }
    }

    @Test
    fun `seulement des heures entieres, jusqu'a 6 h`() {
        assertThrows(IllegalArgumentException::class.java) { DayEnd(7) }
        assertThrows(IllegalArgumentException::class.java) { DayEnd(-1) }
    }

    @Test
    fun `un moment de la nuit le reste quand on corrige son heure, meme si le reglage a change`() {
        fun time(hour: Int) = LocalTime.of(hour, 0)
        assertTrue(four.isAfterMidnight(time(1)))
        assertFalse(four.isAfterMidnight(time(4)))
        assertTrue("réglé à minuit depuis", DayEnd().isAfterMidnight(time(2), before = time(1) to true))
        assertFalse("un vrai matin de bonne heure", four.isAfterMidnight(time(2), before = time(3) to false))
        assertFalse("remis le soir", four.isAfterMidnight(time(23), before = time(1) to true))
        assertTrue("du soir à la nuit", four.isAfterMidnight(time(1), before = time(23) to false))
    }

    @Test
    fun `rappel du soir - il parle de la journee qui se termine`() {
        val late = ReminderSettings(evening = LocalTime.of(5, 30))
        assertEquals(day.atTime(5, 30), late.timeOf(ReminderKind.EVENING, day))
        assertEquals(day.plusDays(1).atTime(5, 30), late.timeOf(ReminderKind.EVENING, day, DayEnd(6)))
        val night = ReminderSettings(evening = LocalTime.of(1, 0))
        for (end in listOf(DayEnd(), four)) assertEquals(day.plusDays(1).atTime(1, 0), night.timeOf(ReminderKind.EVENING, day, end))
    }

    @Test
    fun `un rappel livre en retard vaut jusqu'a la fin de la journee`() {
        val evening = Reminder(ReminderKind.EVENING, day)
        fun notify(now: LocalDateTime, end: DayEnd) = ReminderRules.shouldNotify(evening, reminders, now, null, day, null, end)
        assertFalse("comme avant", notify(day.plusDays(1).atTime(0, 20), DayEnd()))
        assertTrue(notify(day.plusDays(1).atTime(0, 20), four))
        assertFalse(notify(day.plusDays(1).atTime(4, 0), four))
        assertEquals(evening, ReminderRules.overdue(day.plusDays(1).atTime(3, 59), reminders, four) { null })
        assertNull(ReminderRules.overdue(day.plusDays(1).atTime(4, 0), reminders, four) { null })
        // La relance du matin ne sonne pas en pleine nuit suivante.
        val morning = Reminder(ReminderKind.MORNING, day.minusDays(1))
        assertFalse(ReminderRules.shouldNotify(morning, reminders, day.plusDays(1).atTime(0, 20), null, day.minusDays(1), null, four))
        assertEquals("la relance suit la journée finie", Reminder(ReminderKind.MORNING, day), ReminderRules.next(day.plusDays(1).atTime(4, 0), reminders, four))
    }

    @Test
    fun `rappel d'une categorie - la nuit reste a sa journee`() {
        val time = LocalTime.of(23, 30)
        assertEquals(day, CategoryReminderRules.overdue(day.plusDays(1).atTime(1, 0), time, null, four))
        assertNull(CategoryReminderRules.overdue(day.plusDays(1).atTime(1, 0), time, null))
        assertNull(CategoryReminderRules.overdue(day.plusDays(1).atTime(4, 0), time, null, four))
    }
}
