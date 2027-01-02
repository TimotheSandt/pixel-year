package fr.timothesandt.pixelyear.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.domain.TagRefusal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class TagDataTest {
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), PixelYearDatabase::class.java).build()
    private val tags = database.tagDao()
    private val periods = database.periodDao()
    private val journal = database.journalDao()
    private val day = LocalDate.of(2026, 9, 16)

    @After
    fun close() = database.close()

    private suspend fun id(name: String) = tags.observeAll().first().first { it.name == name }.id
    private suspend fun ofDay(date: LocalDate) = tags.observeDay(date).first().names()
    private suspend fun days() = journal.observeAllRecords().first()

    @Test
    fun `un tag se retrouve sans tenir compte des accents ni des majuscules`() = runTest {
        tags.addToDay(day, " Été ")
        tags.addToDay(day, "ETE")
        tags.addToDay(day.plusDays(1), "ete")
        assertEquals(listOf("Été"), tags.observeAll().first().names())
        assertEquals(listOf("Été"), ofDay(day.plusDays(1)))
        assertEquals(listOf("Été"), days().first().tags.names())
    }

    @Test
    fun `renommer garde les journees, et refuse un nom deja pris`() = runTest {
        tags.addToDay(day, "sport")
        tags.create("Amis")
        assertFalse(tags.rename(id("sport"), "AMIS"))
        assertEquals(listOf("sport"), ofDay(day))
        assertTrue("seule la casse change", tags.rename(id("sport"), "Sport"))
        assertTrue(tags.rename(id("Sport"), "Course"))
        assertEquals(listOf("Course"), ofDay(day))
    }

    @Test
    fun `une journee qui n'avait que son tag disparait avec lui, une autre reste`() = runTest {
        tags.addToDay(day, "Sport")
        tags.removeFromDay(day, id("Sport"))
        assertNull(journal.findDay(day))
        journal.saveDay(day, 70, "Foot")
        tags.addToDay(day, "Sport")
        tags.removeFromDay(day, id("Sport"), setOf(TagRefusal("sport", "foot")))
        assertEquals(70, journal.findDay(day)?.globalScore)
        assertEquals(listOf(removalOf("sport"), TagRefusal("sport", "foot")), tags.observeDayRefusals(day).first())
    }

    @Test
    fun `une periode garde ses tags quand on ne les donne pas`() = runTest {
        val id = periods.save(PeriodEntity(start = day, end = day.plusDays(2)), tags = PeriodTags(listOf("Voyage", "voyage", "Amis"), setOf(TagRefusal("sport", "ski"))))
        periods.save(PeriodEntity(id, day, day.plusDays(3)))
        assertEquals(listOf("Amis", "Voyage"), periods.all().single().tags.names())
        assertEquals(listOf(TagRefusal("sport", "ski")), tags.periodRefusals(id))
        assertTrue("plus rien du tout", runCatching { periods.save(PeriodEntity(id, day, day.plusDays(3)), tags = PeriodTags()) }.isFailure)
        assertEquals("rien n'a changé", 2, periods.all().single().tags.size)
    }

    @Test
    fun `supprimer un tag n'efface que lui, et ce qui n'avait que lui`() = runTest {
        journal.saveDay(day, 70, "Foot")
        tags.addToDay(day, "Sport")
        tags.addToDay(day.minusDays(1), "Sport")
        tags.addToDay(day.minusDays(2), "Sport")
        tags.addToDay(day.minusDays(2), "Amis")
        val alone = periods.save(PeriodEntity(start = day, end = day.plusDays(2)), tags = PeriodTags(listOf("Sport")))
        val noted = periods.save(PeriodEntity(start = day, end = day.plusDays(2), text = "Ski"), tags = PeriodTags(listOf("Sport")))
        val sport = id("Sport")
        assertEquals(TagImpact(days = 3, periods = 2, emptiedPeriods = 1), TagImpact.of(days(), periods.all(), sport))

        tags.deleteForever(sport)
        assertEquals("Foot", journal.findDay(day)?.reason)
        assertNull("n'avait que ce tag", journal.findDay(day.minusDays(1)))
        assertEquals(listOf("Amis"), ofDay(day.minusDays(2)))
        assertNull(periods.find(alone))
        assertNotNull(periods.find(noted))
        assertEquals(listOf("Amis"), tags.observeAll().first().names())
    }

    @Test
    fun `un refus ne cree ni ne garde une journee vide, et part avec le tag supprime`() = runTest {
        val refusal = setOf(TagRefusal("sport", "foot"))
        tags.refuseForDay(day, refusal + TagRefusal("amis", "ami"))
        assertNull(journal.findDay(day))
        tags.addToDay(day, "Sport")
        tags.removeFromDay(day, id("Sport"), refusal)
        assertNull("rien ne reste ce jour-là", journal.findDay(day))
        assertEquals("mais les refus sont retenus, et le retrait aussi", 3, tags.observeDayRefusals(day).first().size)
        val period = periods.save(PeriodEntity(start = day, end = day.plusDays(2), text = "Ski"), tags = PeriodTags(refusals = refusal))

        tags.deleteForever(id("Sport"))
        assertEquals(listOf(TagRefusal("amis", "ami")), tags.observeDayRefusals(day).first())
        assertEquals(emptyList<TagRefusal>(), tags.periodRefusals(period))
    }

    @Test
    fun `retrouver un tag, journees et periodes, du plus recent au plus ancien`() = runTest {
        journal.saveDay(day, 70, "Foot")
        tags.addToDay(day, "Sport")
        tags.addToDay(day.minusYears(1), "Sport")
        journal.saveDay(day.minusDays(1), 20, "Rien")
        val id = periods.save(PeriodEntity(start = day.minusDays(30), end = day.minusDays(20), score = 90), tags = PeriodTags(listOf("Sport")))
        val found = tagged(days(), periods.all(), id("Sport"))
        assertEquals(listOf(day, day.minusDays(20), day.minusYears(1)), found.map { it.date })
        assertEquals(70, (found[0] as TaggedDay).day.score)
        assertEquals(id, (found[1] as TaggedPeriod).record.period.id)
    }
}
