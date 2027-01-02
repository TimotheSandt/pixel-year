package fr.timothesandt.pixelyear.place

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.MediaPlaceEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.PlaceSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.Place
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class PlacesTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private val lyon = Place(45.764, 4.8357)
    private val dao get() = app.database.placeDao()

    private val locator = object : Locator {
        var allowed = true
        var answer: CompletableDeferred<Fix?> = CompletableDeferred(Fix(lyon, 12.0))
        var asked = 0
        override fun isAllowed() = allowed
        override suspend fun current(): Fix? {
            asked++
            return answer.await()
        }
    }

    private val finder = object : AddressFinder {
        var answer: String? = "1 place Bellecour, 69002 Lyon"
        val asked = mutableListOf<Place>()
        override fun isAvailable() = true
        override suspend fun find(place: Place): String? {
            asked += place
            return answer
        }
    }

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        app.locator = locator
        app.addressFinder = finder
        runBlocking { app.database.journalDao().saveDay(today, 70, null) }
    }

    @After
    fun close() = app.database.close()

    private fun noted(date: LocalDate = today, moment: Long? = null) = runBlocking { app.places.onNoted(date, moment).join() }
    private fun place(date: LocalDate = today) = runBlocking { dao.findDay(date) }

    @Test
    fun `rien n'est mesure sans accord, sans permission ou pour un autre jour`() {
        noted()
        app.places.setEnabled(true)
        locator.allowed = false
        noted()
        locator.allowed = true
        runBlocking { app.database.journalDao().saveDay(today.minusDays(1), 50, null) }
        noted(today.minusDays(1))
        assertEquals(0, locator.asked)
        assertNull(place())
    }

    @Test
    fun `une mesure a l'enregistrement, pour la journee et pour un moment`() {
        app.places.setEnabled(true)
        noted()
        assertEquals(lyon to PlaceSource.AUTOMATIC, place()?.place to place()?.source)
        val id = runBlocking { app.database.journalDao().saveMoment(MomentEntity(date = today, time = LocalTime.NOON, globalScore = 50), emptyMap()) }
        noted(moment = id)
        assertEquals(12.0, runBlocking { dao.findMoment(id) }?.accuracy)
        assertEquals(2, locator.asked)
    }

    @Test
    fun `un lieu choisi ou retire pendant la mesure n'est jamais remplace`() {
        app.places.setEnabled(true)
        locator.answer = CompletableDeferred()
        val measure = app.places.onNoted(today)
        val paris = Place(48.85, 2.35)
        runBlocking {
            dao.set(PlaceTarget(today), paris, PlaceSource.MANUAL)
            locator.answer.complete(Fix(lyon, 12.0))
            measure.join()
            assertEquals(paris, place()?.place)
            dao.remove(PlaceTarget(today))
        }
        noted()
        assertEquals(PlaceSource.REMOVED to null, place()?.source to place()?.place)
    }

    @Test
    fun `une journee supprimee pendant la mesure ne revient pas`() {
        app.places.setEnabled(true)
        locator.answer = CompletableDeferred()
        val measure = app.places.onNoted(today)
        runBlocking {
            app.database.openHelper.writableDatabase.execSQL("DELETE FROM days")
            locator.answer.complete(Fix(lyon, 12.0))
            measure.join()
        }
        assertNull(place())
    }

    @Test
    fun `le service d'adresses n'est jamais appele tant que la personne n'a pas dit oui`() {
        app.places.setEnabled(true)
        noted()
        assertFalse(runBlocking { app.places.findAddress(lyon) })
        assertFalse("coupé au départ", app.places.online.value)
        assertEquals(emptyList<Place>(), finder.asked)
        app.places.setOnline(true)
        app.places.setOnline(false)
        assertFalse(runBlocking { app.places.findAddress(lyon) })
        assertEquals(emptyList<Place>(), finder.asked)
    }

    @Test
    fun `une fois permis, un nouveau lieu a son adresse, demandee une seule fois`() {
        app.places.setEnabled(true)
        app.places.setOnline(true)
        noted()
        assertTrue(runBlocking { app.places.findAddress(lyon) })
        assertEquals(listOf(lyon), finder.asked)
        assertEquals("1 place Bellecour, 69002 Lyon", runBlocking { dao.findAddress("45.7640,4.8357") }?.text)
        // Déplacer le point : une autre case, donc plus cette adresse.
        assertNull(runBlocking { dao.findAddress("45.7700,4.8357") })
    }

    @Test
    fun `sans reponse, le lieu reste et rien n'est garde`() {
        app.places.setEnabled(true)
        app.places.setOnline(true)
        finder.answer = null
        noted()
        assertEquals(lyon, place()?.place)
        assertNull(runBlocking { dao.findAddress("45.7640,4.8357") })
    }

    @Test
    fun `un seul changement de nom vaut partout`() = runBlocking {
        dao.rename(lyon, null, "  Maison ")
        dao.rename(Place(45.7641, 4.8357), null, "Chez moi")
        assertEquals(listOf("Chez moi"), dao.observeNames().first().map { it.name })
        dao.rename(Place(48.85, 2.35), null, "Hôtel")
        dao.rename(lyon, null, " ")
        assertEquals(listOf("Hôtel"), dao.observeNames().first().map { it.name })
    }

    @Test
    fun `une journee qui n'a qu'un lieu choisi reste, pas celle qui n'a qu'un lieu mesure`() = runBlocking {
        val (chosen, measured) = today.minusDays(1) to today.minusDays(2)
        listOf(chosen to PlaceSource.MANUAL, measured to PlaceSource.AUTOMATIC).forEach { (date, source) ->
            dao.set(PlaceTarget(date), lyon, source)
            app.database.photoDao().deleteIfEmpty(date)
        }
        assertEquals(lyon, dao.findDay(chosen)?.place)
        assertNull(dao.findDay(measured))
    }

    @Test
    fun `la ville vient du telephone`() {
        assertEquals("Lyon", runBlocking { app.places.cityNear(lyon) }?.name)
        assertEquals(emptyList<Place>(), finder.asked)
    }

    @Test
    fun `un lieu choisi a la main cree la journee passee, et la retirer l'efface si elle n'avait que lui`() = runBlocking {
        val past = today.minusDays(30)
        app.places.choose(PlaceTarget(past), lyon).join()
        assertEquals(lyon to PlaceSource.MANUAL, place(past)?.place to place(past)?.source)
        app.places.remove(PlaceTarget(past))
        assertFalse(dao.dayExists(past))
        app.places.remove(PlaceTarget(today))
        assertTrue("une journée notée reste", dao.dayExists(today))
        assertEquals(PlaceSource.REMOVED, place()?.source)
    }

    @Test
    fun `choisir le lieu d'un moment supprime entre-temps ne fait rien`() = runBlocking {
        app.places.choose(PlaceTarget(today, 999), lyon).join()
        assertNull(dao.findMoment(999))
    }

    @Test
    fun `choisir un lieu ne cherche son adresse que si c'est permis`() = runBlocking {
        app.places.choose(PlaceTarget(today), lyon).join()
        assertEquals(emptyList<Place>(), finder.asked)
        app.places.setOnline(true)
        app.places.choose(PlaceTarget(today), lyon).join()
        assertEquals(listOf(lyon), finder.asked)
    }

    private val harbour = Place(-33.8568, 151.2153)
    private val near = Place(-33.8600, 151.2100)
    private fun names() = runBlocking { dao.names() }.map { it.name to Place(it.latitude, it.longitude) }

    @Test
    fun `un lieu mis a plusieurs journees s'annule, sans toucher a ce qui a change depuis`() = runBlocking {
        val days = (1L..3L).map { today.minusDays(it) }
        days.forEach { app.database.journalDao().saveDay(it, 50, null) }
        dao.set(PlaceTarget(days[0]), lyon, PlaceSource.AUTOMATIC, 8.0)
        dao.remove(PlaceTarget(days[1]))
        val gone = PlaceTarget(today.minusDays(50))
        app.places.moveAll(days.map { PlaceTarget(it) } + gone, harbour).join()
        assertEquals(List(3) { harbour to PlaceSource.MANUAL }, days.map { place(it)?.place to place(it)?.source })
        assertFalse("une journée disparue ne revient pas", dao.dayExists(gone.date))
        assertEquals(3, app.places.change.value?.notes?.size)
        dao.set(PlaceTarget(days[2]), near, PlaceSource.MANUAL)
        app.places.undoChange().join()
        assertEquals(lyon to 8.0, place(days[0])?.place to place(days[0])?.accuracy)
        assertEquals(PlaceSource.REMOVED, place(days[1])?.source)
        assertEquals("corrigée entre-temps", near, place(days[2])?.place)
        assertNull(app.places.change.value)
    }

    @Test
    fun `reunir deux endroits - le nom suit, et revient avec l'annulation`() = runBlocking {
        val day = today.minusDays(1)
        app.database.journalDao().saveDay(day, 50, null)
        val moment = app.database.journalDao().saveMoment(MomentEntity(date = day, time = LocalTime.NOON, globalScore = 50), emptyMap())
        val targets = listOf(PlaceTarget(day), PlaceTarget(day, moment))
        targets.forEach { dao.set(it, near, PlaceSource.AUTOMATIC) }
        dao.rename(near, null, "Quai")
        app.places.moveAll(targets, harbour, near).join()
        assertEquals(listOf("Quai" to harbour), names())
        assertEquals(harbour, dao.findMoment(moment)?.place)
        app.places.undoChange().join()
        assertEquals(listOf("Quai" to near), names())
        assertEquals(near, dao.findMoment(moment)?.place)
        dao.rename(harbour, null, "Opéra")
        app.places.moveAll(targets, harbour, near).join()
        assertEquals("l'autre avait déjà un nom", listOf("Opéra" to harbour), names())
        app.places.undoChange().join()
        app.database.mediaInfoDao().putPlace(MediaPlaceEntity("00000000-0000-0000-0000-000000000001.jpg", near.latitude, near.longitude))
        app.places.moveAll(targets, harbour, near).join()
        assertEquals("des photos restent là-bas", setOf("Quai" to near, "Opéra" to harbour), names().toSet())
    }

    @Test
    fun `corriger un endroit vu dans une seule annee laisse son nom aux autres`() = runBlocking {
        val (now, before) = today.minusDays(1) to today.minusYears(1)
        listOf(now, before).forEach {
            app.database.journalDao().saveDay(it, 50, null)
            dao.set(PlaceTarget(it), near, PlaceSource.AUTOMATIC)
        }
        dao.rename(near, null, "Maison")
        app.places.moveAll(listOf(PlaceTarget(now)), harbour, near).join()
        assertEquals("aux deux endroits", setOf("Maison" to near, "Maison" to harbour), names().toSet())
        app.places.undoChange().join()
        assertEquals(listOf("Maison" to near), names())
    }

    @Test
    fun `annuler ne touche pas aux noms donnes depuis`() = runBlocking {
        val day = today.minusDays(1)
        app.database.journalDao().saveDay(day, 50, null)
        dao.set(PlaceTarget(day), near, PlaceSource.AUTOMATIC)
        dao.rename(near, null, "Quai")
        app.places.moveAll(listOf(PlaceTarget(day)), harbour, near).join()
        dao.rename(lyon, null, "Bureau")
        app.places.undoChange().join()
        assertEquals(setOf("Quai" to near, "Bureau" to lyon), names().toSet())

        app.places.moveAll(listOf(PlaceTarget(day)), harbour, near).join()
        dao.rename(harbour, null, "Opéra")
        app.places.undoChange().join()
        assertEquals("renommé entre-temps", setOf("Opéra" to harbour, "Bureau" to lyon), names().toSet())
    }

    @Test
    fun `un double toucher garde de quoi annuler, et une journee vide ne reste pas`() = runBlocking {
        val (day, photos) = today.minusDays(1) to today.minusDays(2)
        app.database.journalDao().saveDay(day, 50, null)
        dao.set(PlaceTarget(day), lyon, PlaceSource.AUTOMATIC)
        app.database.photoDao().add(PhotoEntity(date = photos, file = "00000000-0000-0000-0000-000000000001.jpg"))
        val targets = listOf(PlaceTarget(day), PlaceTarget(photos))
        repeat(2) { app.places.moveAll(targets, harbour).join() }
        app.database.photoDao().remove(app.database.photoDao().all())
        assertTrue(dao.dayExists(photos))
        app.places.undoChange().join()
        assertEquals(lyon, place(day)?.place)
        assertFalse(dao.dayExists(photos))
    }

    @Test
    fun `la recherche part d'ici et se relit apres avoir ete rendue`() = runBlocking {
        assertEquals("GB", app.places.findTowns("london").first().town.country)
        app.places.releaseSearch()
        assertEquals("CA", app.places.findTowns("london", Place(43.0, -81.2)).first().town.country)
    }
}
