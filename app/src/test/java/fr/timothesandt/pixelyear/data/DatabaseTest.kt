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
import org.junit.Assert.assertFalse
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
    private suspend fun record() = journal.observeRecord(today).first()
    private suspend fun ownScores() = record()?.scores.orEmpty()
    private suspend fun moments() = record()?.moments.orEmpty().sortedBy { it.moment.time }
    private suspend fun firstCriterion() = criteria.observeActive().first().first().id

    @Test
    fun `les criteres de depart sont crees dans l'ordre`() = runTest {
        val names = criteria.observeActive().first().map { it.name }
        assertEquals(listOf("Travail", "Santé", "Relations", "Énergie", "Sommeil"), names)
    }

    @Test
    fun `clore puis corriger garde une seule journee et son marquage`() = runTest {
        journal.setManuallyMemorable(today, true)
        assertNull(day()!!.globalScore)
        journal.saveDay(today, 74, "Bon repas")
        journal.saveDay(today, 80, null)
        assertEquals(DayEntity(today, 80, null, manuallyMemorable = true), day())
    }

    @Test
    fun `une photo se range dans un moment de sa journee, jamais d'une autre, et survit a ce moment`() = runTest {
        val photos = database.photoDao()
        val noon = journal.saveMoment(MomentEntity(date = today, time = LocalTime.NOON, globalScore = 60))
        val evening = journal.saveMoment(MomentEntity(date = today, time = LocalTime.of(20, 0), globalScore = 70))
        val other = journal.saveMoment(MomentEntity(date = today.plusDays(1), time = LocalTime.NOON, globalScore = 50))
        photos.add((1..3).map { PhotoEntity(date = today, file = "00000000-0000-0000-0000-00000000000$it.jpg") })
        val ids = photos.all().map { it.id }
        suspend fun places() = photos.all().map { it.momentId }

        photos.putIn(ids.take(2), noon)
        assertEquals(listOf(noon, noon, null), places())
        photos.putIn(ids, other)
        photos.putIn(ids, 999)
        assertEquals("rien n'a bougé", listOf(noon, noon, null), places())
        photos.putIn(ids.drop(1), evening)
        photos.putIn(ids.take(1), null)
        assertEquals(listOf(null, evening, evening), places())

        // Remplacer la copie par celle de l'original retrouvé garde sa place.
        database.mediaSearchDao().renameDay(photos.all()[1].file, "00000000-0000-0000-0000-000000000009.jpg")
        assertEquals(listOf(null, evening, evening), places())

        // Corriger le moment ne détache rien ; le supprimer rend ses photos à la journée.
        journal.saveMoment(MomentEntity(id = evening, date = today, time = LocalTime.of(21, 0), globalScore = 10))
        assertEquals(2, photos.observeMoment(evening).first().size)
        journal.deleteMoment(evening)
        assertEquals(listOf(null, null, null), places())
    }

    @Test
    fun `une categorie supprimee emporte son moment, pas les photos qui y etaient`() = runTest {
        val criterion = firstCriterion()
        val moment = journal.saveMoment(MomentEntity(date = today, time = LocalTime.NOON), mapOf(criterion to 40))
        database.photoDao().add(PhotoEntity(date = today, file = "00000000-0000-0000-0000-000000000001.jpg", momentId = moment))
        criteria.deleteForever(criterion)
        assertEquals(0, moments().size)
        assertEquals(listOf<Long?>(null), database.photoDao().all().map { it.momentId })
        assertTrue(database.photoDao().hasOnlyPhotos(today))
    }

    @Test
    fun `une note hors limites est refusee sans rien ecrire`() = runTest {
        assertTrue(runCatching { journal.saveDay(today, 101, null) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(
            runCatching { journal.saveDay(today, 50, null, mapOf(firstCriterion() to -1)) }
                .exceptionOrNull() is IllegalArgumentException,
        )
        assertNull(day())
    }

    @Test
    fun `les journees sont lues par periode, bornes incluses`() = runTest {
        listOf("2025-12-31", "2026-12-31", "2026-01-01", "2027-01-01").forEach {
            journal.saveDay(LocalDate.parse(it), 50, null)
        }
        val days = journal.observeRecords(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)).first()
        assertEquals(listOf("2026-01-01", "2026-12-31"), days.map { it.day.date.toString() })
    }

    @Test
    fun `la note globale ne remplit ni ne modifie aucune categorie`() = runTest {
        val id = firstCriterion()
        journal.saveDay(today, 74, null)
        assertTrue("non notée, elle reste vide", ownScores().isEmpty())

        journal.saveDay(today, 74, null, mapOf(id to 74))
        assertEquals("même valeur, sa propre ligne", listOf(CriterionScoreEntity(today, id, 74)), ownScores())
        journal.saveDay(today, 60, null)
        assertEquals(74, ownScores().single().score)

        journal.saveDay(today, null, null, mapOf(id to null))
        assertTrue("effacée", ownScores().isEmpty())
        assertEquals("sans note globale donnée, l'ancienne reste", 60, day()!!.globalScore)
    }

    @Test
    fun `des categories seules ne closent pas la journee, elles l'estiment`() = runTest {
        val (work, health) = criteria.observeActive().first().map { it.id }
        journal.saveDay(today, null, "Sans note globale", mapOf(work to 80, health to 60))
        assertNull(day()!!.globalScore)
        assertEquals(DaySummary(today, 70, estimated = true, reason = "Sans note globale"), record()!!.summary())

        journal.saveMoment(MomentEntity(date = today, time = LocalTime.NOON), mapOf(work to 20))
        assertEquals("(2×80 + 2×60 + 20) / 5", 60, record()!!.estimate)
        journal.saveDay(today, 90, null)
        assertEquals(DaySummary(today, 90, estimated = false), record()!!.summary())
    }

    @Test
    fun `enregistrer une journee ecrit la note et les categories touchees ensemble`() = runTest {
        val (work, health, relations) = criteria.observeActive().first().map { it.id }
        journal.saveDay(today, null, null, mapOf(health to 20, relations to 90))

        journal.saveDay(today, 74, "Présentation", mapOf(work to 88, health to null))
        assertEquals(DayEntity(today, 74, "Présentation"), day())
        assertEquals(mapOf(work to 88, relations to 90), ownScores().associate { it.criterionId to it.score })

        assertTrue(runCatching { journal.saveDay(today, 50, null, mapOf(work to 101)) }.isFailure)
        assertEquals("tout ou rien", 74, day()!!.globalScore)
    }

    @Test
    fun `un moment note plusieurs categories et ne clot jamais la journee`() = runTest {
        val (work, health) = criteria.observeActive().first().map { it.id }
        val id = journal.saveMoment(
            MomentEntity(date = today, time = LocalTime.of(21, 0), globalScore = 40),
            mapOf(work to 80, health to 20),
        )
        journal.saveMoment(MomentEntity(date = today, time = LocalTime.of(8, 40), reason = "Réveil"), mapOf(health to 38))
        assertEquals(listOf(38, 40), moments().map { it.value })
        assertEquals(mapOf(work to 80, health to 20), moments()[1].scores.associate { it.criterionId to it.score })
        assertNull(day()!!.globalScore)

        // Corriger remplace toutes ses notes ; sans note globale, sa valeur vient de ses catégories.
        journal.saveMoment(MomentEntity(id, today, LocalTime.of(20, 0)), mapOf(work to 90, health to 60))
        assertEquals(75, moments()[1].value)
        journal.deleteMoment(id)
        assertEquals(1, moments().size)
        assertEquals(1, database.backupDao().allMomentScores().size)
        val gone = MomentEntity(id, today, LocalTime.NOON, globalScore = 10)
        assertTrue(runCatching { journal.saveMoment(gone) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `un moment sans aucune note est refuse`() = runTest {
        val empty = MomentEntity(date = today, time = LocalTime.NOON, reason = "Rien")
        assertTrue(runCatching { journal.saveMoment(empty) }.exceptionOrNull() is IllegalArgumentException)
        assertNull(day())
    }

    @Test
    fun `archiver un critere garde ses notes`() = runTest {
        val id = firstCriterion()
        journal.saveDay(today, null, null, mapOf(id to 20))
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
        journal.saveDay(today, null, null, mapOf(id to 20))
        assertThrows(SQLiteConstraintException::class.java) {
            database.openHelper.writableDatabase.execSQL("DELETE FROM criteria WHERE id = $id")
        }
    }

    @Test
    fun `supprimer une categorie efface ses notes et rien d'autre`() = runTest {
        val (work, health) = criteria.observeActive().first().map { it.id }
        journal.saveDay(today, 74, "Bien", mapOf(work to 80, health to 20))
        journal.setManuallyMemorable(today, true)
        fun moment(hour: Int, global: Int? = null) =
            MomentEntity(date = today, time = LocalTime.of(hour, 0), globalScore = global, reason = "Moment $hour")
        journal.saveMoment(moment(8), mapOf(work to 10))
        journal.saveMoment(moment(9), mapOf(work to 10, health to 30))
        journal.saveMoment(moment(10, global = 50), mapOf(work to 10))
        val tomorrow = today.plusDays(1)
        journal.saveDay(tomorrow, null, null, mapOf(work to 80, health to 20))
        val expected = DeletionImpact(days = 2, moments = 3, emptiedMoments = 1, changedEstimates = 1)
        assertEquals(expected, DeletionImpact.of(journal.observeAllRecords().first(), work))

        criteria.deleteForever(work)
        assertEquals(DayEntity(today, 74, "Bien", manuallyMemorable = true), day())
        assertEquals(listOf(CriterionScoreEntity(today, health, 20)), ownScores())
        assertEquals("le moment vidé disparaît", listOf("Moment 9", "Moment 10"), moments().map { it.moment.reason })
        assertEquals(listOf(30, 50), moments().map { it.value })
        assertEquals("estimation recalculée", 20, journal.observeRecord(tomorrow).first()!!.estimate)
        assertTrue(criteria.observeAll().first().none { it.id == work })

        val again = criteria.add("Travail")
        assertTrue("le nom est libre, mais c'est une nouvelle catégorie", again > work)
        assertEquals(1, ownScores().size)
    }

    @Test
    fun `une suppression qui echoue ne change rien`() = runTest {
        val id = firstCriterion()
        journal.saveDay(today, null, null, mapOf(id to 20))
        journal.saveMoment(MomentEntity(date = today, time = LocalTime.NOON), mapOf(id to 30))
        val before = database.backupDao().readAll()
        database.openHelper.writableDatabase.execSQL(
            "CREATE TEMP TRIGGER refuse BEFORE DELETE ON criteria BEGIN SELECT RAISE(ABORT, 'refus'); END",
        )
        assertTrue(runCatching { criteria.deleteForever(id) }.isFailure)
        assertEquals(before, database.backupDao().readAll())
    }

    @Test
    fun `on peut supprimer toutes les categories, archivees comprises`() = runTest {
        criteria.archive(firstCriterion())
        criteria.observeAll().first().forEach { criteria.deleteForever(it.id) }
        assertEquals(emptyList<CriterionEntity>(), criteria.observeAll().first())
        assertEquals("première position", 0, criteria.add("Loisirs").let { criteria.observeAll().first().single().position })
    }

    @Test
    fun `ajouter, renommer et reordonner les criteres`() = runTest {
        val added = criteria.add("  Loisirs ")
        assertEquals("Loisirs", criteria.observeActive().first().last().name)
        criteria.rename(added, "Jeux")
        criteria.reorder(criteria.observeActive().first().map { it.id }.reversed())
        assertEquals(
            listOf("Jeux", "Sommeil", "Énergie", "Relations", "Santé", "Travail"),
            criteria.observeActive().first().map { it.name },
        )
        assertTrue(runCatching { criteria.add(" ") }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `la note rapide ne change que la note globale, et s'annule`() = runTest {
        val id = firstCriterion()
        journal.saveDay(today, 62, "Écrit avant", mapOf(id to 40))
        journal.setManuallyMemorable(today, true)
        val before = day()

        val note = journal.quickRate(today, 70)
        assertEquals(QuickNote(today, written = 70, previous = 62, existed = true), note)
        assertEquals(before!!.copy(globalScore = 70), day())
        assertEquals(40, ownScores().single().score)

        assertTrue(journal.undo(note))
        assertEquals(before, day())
        assertEquals(40, ownScores().single().score)
    }

    @Test
    fun `annuler la premiere note du jour ne laisse rien`() = runTest {
        val note = journal.quickRate(today, 70)
        assertTrue(journal.undo(note))
        assertNull(day())
    }

    @Test
    fun `annuler garde ce qui a ete ajoute depuis, et n'ecrase pas une note plus recente`() = runTest {
        val first = journal.quickRate(today, 70)
        journal.setManuallyMemorable(today, true)
        assertTrue(journal.undo(first))
        assertEquals(DayEntity(today, null, null, manuallyMemorable = true), day())

        val second = journal.quickRate(today, 70)
        journal.saveDay(today, 55, "Plus tard")
        assertFalse(journal.undo(second))
        assertEquals(55, day()!!.globalScore)
    }

    @Test
    fun `une note automatique cede la place a toute note choisie`() = runTest {
        val id = firstCriterion()
        assertTrue(journal.applyAutomatic(today, id, 70))
        assertTrue("elle peut être corrigée", journal.applyAutomatic(today, id, 75))
        assertEquals(CriterionScoreEntity(today, id, 75, automatic = true), ownScores().single())
        assertEquals(75, record()!!.summary().score)
        assertNull(day()!!.globalScore)

        journal.saveDay(today, 60, "Autre chose")
        assertTrue("enregistrer le reste ne la choisit pas", ownScores().single().automatic)
        journal.saveDay(today, 60, null, mapOf(id to 75))
        assertFalse(ownScores().single().automatic)
        assertFalse(journal.applyAutomatic(today, id, 20))
        assertEquals(75, ownScores().single().score)
    }

    @Test
    fun `effacer une note automatique l'empeche de revenir, seulement ce jour-la`() = runTest {
        val id = firstCriterion()
        journal.applyAutomatic(today, id, 70)
        journal.saveDay(today, null, null, mapOf(id to null))
        assertFalse(journal.applyAutomatic(today, id, 70))
        assertTrue(ownScores().isEmpty())
        assertTrue(journal.applyAutomatic(today.plusDays(1), id, 70))
        criteria.deleteForever(id)
    }

    @Test
    fun `un moment note apres coup l'emporte sur la note automatique`() = runTest {
        val id = firstCriterion()
        journal.applyAutomatic(today, id, 90)
        journal.saveMoment(MomentEntity(date = today, time = LocalTime.NOON), mapOf(id to 20))
        assertEquals(CategoryValue(20, fromMoments = true), record()!!.categoryValue(id))
        assertEquals(20, record()!!.estimate)
    }
}
