package fr.timothesandt.pixelyear.ui.place

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.MediaPlaceEntity
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.PlaceSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.place.AddressFinder
import fr.timothesandt.pixelyear.place.Fix
import fr.timothesandt.pixelyear.place.Locator
import fr.timothesandt.pixelyear.ui.Destination
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class PlaceScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private val lyon = Place(45.764, 4.8357)
    private val dao get() = app.database.placeDao()
    private var scenario: ActivityScenario<MainActivity>? = null
    private val asked = mutableListOf<Place>()
    private var address: String? = "1 place Bellecour, 69002 Lyon"

    @Before
    fun setUp() {
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
        app.now = { today.atTime(20, 0) }
        app.reminders.markOfferAnswered()
        app.locator = object : Locator {
            override fun isAllowed() = true
            override suspend fun current() = Fix(lyon, 12.0)
        }
        app.addressFinder = object : AddressFinder {
            override fun isAvailable() = true
            override suspend fun find(place: Place): String? {
                asked += place
                return address
            }
        }
    }

    @After
    fun tearDown() {
        scenario?.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun launch(destination: Destination) {
        scenario = ActivityScenario.launch(shadowOf(destination.pendingIntent(app)).savedIntent)
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun isShown(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = waitUntilIdle { isShown(text) }

    private fun press(matcher: SemanticsMatcher) {
        waitUntilIdle { compose.onAllNodes(matcher and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(matcher and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun press(text: String) = press(hasText(text))

    private fun placed(source: PlaceSource = PlaceSource.AUTOMATIC) = runBlocking {
        app.database.journalDao().saveDay(today, 70, null)
        dao.set(PlaceTarget(today), lyon, source, 12.0)
    }

    @Test
    fun `propose une fois apres une note, et le lieu de cette note suit`() {
        runBlocking { app.database.journalDao().saveDay(today, 70, null) }
        launch(Destination.Rate(today))
        waitFor("Garder aussi le lieu")
        press("Oui")
        waitFor("Près de Lyon")
        waitFor("Enregistré avec la note, à 12 m près")
        assertTrue(app.places.enabled.value)
        waitUntilIdle { !isShown("Garder aussi le lieu") }
    }

    @Test
    fun `un nom a soi remplace la ville, et s'enleve`() {
        placed()
        launch(Destination.Rate(today))
        press("Donner un nom")
        waitFor("Nom de cet endroit")
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Maison")
        press("Enregistrer")
        waitFor("Maison")
        waitFor("Près de Lyon")
        press("Changer le nom")
        waitFor("Nom de cet endroit")
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("")
        press("Enregistrer")
        waitFor("Donner un nom")
        assertEquals(0, runBlocking { dao.observeNames().first() }.size)
        assertEquals("le point ne bouge pas", lyon, runBlocking { dao.findDay(today) }?.place)
    }

    @Test
    fun `l'adresse se cherche seulement apres l'explication et l'accord`() {
        placed()
        launch(Destination.Rate(today))
        press("Chercher l’adresse")
        waitFor("les coordonnées du lieu sortent alors du téléphone")
        press("Annuler")
        waitUntilIdle { !isShown("Chercher les adresses ?") }
        assertEquals(emptyList<Place>(), asked)
        press("Chercher l’adresse")
        press("Accepter")
        waitFor("1 place Bellecour, 69002 Lyon")
        assertEquals(listOf(lyon), asked)
        waitUntilIdle { !isShown("Chercher l’adresse") }
    }

    @Test
    fun `avec le fichier du departement, l'adresse vient seule et le service n'est pas appele`() {
        placed()
        val csv = File(app.cacheDir, "a.csv").apply {
            writeText("numero;rep;nom_voie;code_postal;code_insee;nom_commune;lon;lat\n18;;Rue de la République;69002;69382;Lyon;4.8357;45.7640\n")
        }
        launch(Destination.Year)
        press("Mémorables")
        press(hasContentDescription("Réglages"))
        press(hasText("Adresses sans rien envoyer", substring = true))
        waitFor("aucune coordonnée ne sort du téléphone")
        runBlocking { app.addressFiles.import(csv.toUri()).join() }
        waitFor("Département 69")
        scenario?.close()
        launch(Destination.Rate(today))
        waitFor("18 Rue de la République, 69002 Lyon")
        assertEquals(emptyList<Place>(), asked)
    }

    @Test
    fun `une adresse introuvable le dit, et la ville reste`() {
        placed()
        address = null
        app.places.setOnline(true)
        launch(Destination.Rate(today))
        press("Chercher l’adresse")
        waitFor("Adresse introuvable pour l’instant.")
        waitFor("Près de Lyon")
    }

    @Test
    fun `retirer le lieu, puis reprendre celui d'une photo`() {
        placed()
        val name = "00000000-0000-0000-0000-000000000001.jpg"
        runBlocking {
            app.database.photoDao().add(PhotoEntity(date = today, file = name))
            app.database.mediaInfoDao().putPlace(MediaPlaceEntity(name, 48.853, 2.3499))
        }
        launch(Destination.Rate(today))
        waitFor("Près de Lyon")
        press(hasContentDescription("Retirer le lieu"))
        waitUntilIdle { !isShown("Près de Lyon") && runBlocking { dao.findDay(today) }?.source == PlaceSource.REMOVED }
        press("Reprendre le lieu d’une photo")
        waitFor("Près de Paris")
        waitFor("D’après une photo")
    }

    @Test
    fun `reglages - les adresses sont coupees au depart, et se coupent sans question`() {
        runBlocking { app.database.journalDao().saveDay(today, 70, null) }
        launch(Destination.Year)
        press("Mémorables")
        press(hasContentDescription("Réglages"))
        waitFor("Coupé : l’app donne la ville la plus proche")
        press(hasText("Adresses des lieux", substring = true))
        press("Accepter")
        waitFor("sont envoyées au service d’adresses")
        press(hasText("Adresses des lieux", substring = true))
        waitFor("Coupé : l’app donne la ville la plus proche")
        assertEquals(false, app.places.online.value)
        assertEquals(emptyList<Place>(), asked)
    }
}
