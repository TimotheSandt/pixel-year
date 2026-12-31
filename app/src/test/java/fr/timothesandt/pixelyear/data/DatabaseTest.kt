package fr.timothesandt.pixelyear.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private lateinit var database: PixelYearDatabase
    private lateinit var journal: JournalDao
    private lateinit var criteria: CriterionDao
    private val today = LocalDate.of(2026, 9, 16)

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelYearDatabase::class.java)
            .addCallback(PixelYearDatabase.defaultCriteria(context))
            .build()
        journal = database.journalDao()
        criteria = database.criterionDao()
    }

    @After
    fun close() = database.close()

    private suspend fun day() = journal.observeDay(today).first()
    private suspend fun ownScores() = journal.observeCriterionScores(today).first()
    private suspend fun firstCriterion() = criteria.observeActive().first().first().id

    @Test
    fun `les criteres de depart sont crees dans l'ordre`() = runTest {
        val names = criteria.observeActive().first().map { it.name }
        assertEquals(listOf("Travail", "Santé", "Relations", "Énergie"), names)
    }

    @Test
    fun `clore puis corriger garde une seule journee et son marquage`() = runTest {
        journal.setManuallyMemorable(today, true)
        assertNull(day()!!.globalScore)
        journal.closeDay(today, 74, "Bon repas")
        journal.closeDay(today, 80, null)
        assertEquals(DayEntity(today, 80, null, manuallyMemorable = true), day())
    }

    @Test
    fun `une note hors limites est refusee sans rien ecrire`() = runTest {
        assertTrue(runCatching { journal.closeDay(today, 101, null) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(
            runCatching { journal.setCriterionScore(today, firstCriterion(), -1) }
                .exceptionOrNull() is IllegalArgumentException,
        )
        assertNull(day())
    }

    @Test
    fun `les journees sont lues par periode, bornes incluses`() = runTest {
        listOf("2025-12-31", "2026-12-31", "2026-01-01", "2027-01-01").forEach {
            journal.closeDay(LocalDate.parse(it), 50, null)
        }
        val days = journal.observeDays(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)).first()
        assertEquals(listOf("2026-01-01", "2026-12-31"), days.map { it.date.toString() })
    }

    @Test
    fun `un critere n'est enregistre que s'il differe de la note globale`() = runTest {
        val id = firstCriterion()
        journal.closeDay(today, 74, null)
        journal.setCriterionScore(today, id, 74)
        assertTrue(ownScores().isEmpty())

        journal.setCriterionScore(today, id, 20)
        journal.setCriterionScore(today, id, 30)
        assertEquals(listOf(CriterionScoreEntity(today, id, 30)), ownScores())

        journal.closeDay(today, 60, null)
        assertEquals("corriger la note globale ne touche pas le critère", 30, ownScores().single().score)

        journal.setCriterionScore(today, id, 60)
        assertTrue(ownScores().isEmpty())
    }

    @Test
    fun `enregistrer une journee ecrit la note et les criteres touches ensemble`() = runTest {
        val (work, health, relations) = criteria.observeActive().first().map { it.id }
        journal.setCriterionScore(today, health, 20)
        journal.setCriterionScore(today, relations, 90)

        journal.saveDay(today, 74, "Présentation", mapOf(work to 88, health to null))
        assertEquals(DayEntity(today, 74, "Présentation"), day())
        assertEquals(mapOf(work to 88, relations to 90), ownScores().associate { it.criterionId to it.score })

        assertTrue(runCatching { journal.saveDay(today, 50, null, mapOf(work to 101)) }.isFailure)
        assertEquals("tout ou rien", 74, day()!!.globalScore)
    }

    @Test
    fun `un moment ne clot jamais la journee`() = runTest {
        val id = firstCriterion()
        journal.addMoment(MomentEntity(date = today, time = LocalTime.of(21, 0), score = 40, criterionId = id))
        journal.addMoment(MomentEntity(date = today, time = LocalTime.of(8, 40), score = 38, reason = "Réveil"))
        val moments = journal.observeMoments(today).first()
        assertEquals(listOf(38, 40), moments.map { it.score })
        assertEquals(listOf(null, id), moments.map { it.criterionId })
        assertNull(day()!!.globalScore)

        journal.updateMoment(moments[0].copy(score = 45))
        journal.deleteMoment(moments[1])
        assertEquals(listOf(moments[0].copy(score = 45)), journal.observeMoments(today).first())
    }

    @Test
    fun `archiver un critere garde ses notes`() = runTest {
        val id = firstCriterion()
        journal.setCriterionScore(today, id, 20)
        criteria.archive(id)
        assertTrue(criteria.observeActive().first().none { it.id == id })
        assertTrue(criteria.observeAll().first().single { it.id == id }.archived)
        assertEquals(20, ownScores().single().score)

        criteria.restore(id)
        assertEquals("restauré à la fin", id, criteria.observeActive().first().last().id)
    }

    @Test
    fun `la base refuse de supprimer un critere deja note`() = runTest {
        val id = firstCriterion()
        journal.setCriterionScore(today, id, 20)
        assertThrows(SQLiteConstraintException::class.java) {
            database.openHelper.writableDatabase.execSQL("DELETE FROM criteria WHERE id = $id")
        }
    }

    @Test
    fun `ajouter, renommer et reordonner les criteres`() = runTest {
        val added = criteria.add("  Sommeil ")
        assertEquals("Sommeil", criteria.observeActive().first().last().name)
        criteria.rename(added, "Nuit")
        criteria.reorder(criteria.observeActive().first().map { it.id }.reversed())
        assertEquals(
            listOf("Nuit", "Énergie", "Relations", "Santé", "Travail"),
            criteria.observeActive().first().map { it.name },
        )
        assertTrue(runCatching { criteria.add(" ") }.exceptionOrNull() is IllegalArgumentException)
    }
}
