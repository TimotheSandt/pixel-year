package fr.timothesandt.pixelyear.ui.sleep

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.SleepSettings
import fr.timothesandt.pixelyear.domain.SleepStage
import fr.timothesandt.pixelyear.domain.SleepStageKind
import fr.timothesandt.pixelyear.sleep.FakeSleepSource
import fr.timothesandt.pixelyear.sleep.SleepAccess
import fr.timothesandt.pixelyear.sleep.night
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class SleepScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val source = FakeSleepSource()
    private val today = LocalDate.of(2026, 9, 16)
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun setUp() {
        app.now = { today.atTime(8, 0) }
        app.sleepSource = source
        val whole = night(today.minusDays(1).atTime(23, 0), today.atTime(7, 0), source = "com.montre")
        source.nights = listOf(
            whole.copy(stages = listOf(SleepStage(SleepStageKind.DEEP, whole.start, whole.start + Duration.ofMinutes(95)))),
        )
    }

    @After
    fun tearDown() {
        scenario.close()
        runBlocking { app.sleep.sync().join() }
        app.database.close()
    }

    private fun sleepId() = runBlocking { app.database.criterionDao().observeActive().first() }.single { it.name == "Sommeil" }.id
    private fun enable() = app.settings.saveSleep(SleepSettings(enabled = true, categoryId = sleepId()))

    private fun waitFor(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun press(text: String) = compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()

    private fun openSleep() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("Mercredi 16 septembre")
        compose.onNode(hasText("Mémorables") and hasClickAction()).performClick()
        waitFor("Jours mémorables")
        compose.onNodeWithContentDescription("Réglages").performClick()
        waitFor("Sommeil au réveil")
        press("Sommeil au réveil")
        waitFor("Si ta montre envoie tes nuits")
    }

    @Test
    fun `sans sante connect, l'ecran l'explique et ne propose rien`() {
        source.access = SleepAccess.UNAVAILABLE
        openSleep()
        waitFor("Santé Connect n’existe pas")
        compose.onNode(hasText("Activer")).assertDoesNotExist()
    }

    @Test
    fun `sans accord, seule l'activation est proposee`() {
        source.access = SleepAccess.NOT_GRANTED
        openSleep()
        waitFor("Activer")
        compose.onNode(hasText("Tout arrêter")).assertDoesNotExist()
    }

    @Test
    fun `active - la note se voit dans la journee, et tout arreter la garde`() {
        enable()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("d’après ta nuit")
        waitFor("Estimée : exceptionnelle")
        scenario.close()

        openSleep()
        waitFor("Tout arrêter")
        press("Tout arrêter")
        waitFor("Activer")
        assertFalse(app.settings.sleep.value.enabled)
        val record = runBlocking { app.database.journalDao().observeRecord(today).first() }!!
        assertEquals(90, record.scores.single().score)
        assertNull(record.day.globalScore)
    }

    @Test
    fun `accord retire ailleurs - l'ecran le dit`() {
        enable()
        source.access = SleepAccess.NOT_GRANTED
        openSleep()
        waitFor("L’accord a été retiré")
        waitFor("Activer")
    }

    @Test
    fun `la page de verification montre la nuit telle quelle`() {
        enable()
        openSleep()
        waitFor("Ce que Santé Connect donne")
        press("Ce que Santé Connect donne")
        waitFor("Nuit d’aujourd’hui : note proposée 9,0")
        listOf("com.montre", "8 h 00", "Nuit", "15 septembre, 23:00", "Sommeil profond", "1 h 35").forEach(::waitFor)
    }
}
