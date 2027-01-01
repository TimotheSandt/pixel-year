package fr.timothesandt.pixelyear.ui.ai

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ai.FakeEmbedder
import fr.timothesandt.pixelyear.ai.ModelFile
import fr.timothesandt.pixelyear.ai.expect
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.domain.TagRanking
import fr.timothesandt.pixelyear.ui.Destination
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class AiScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private val model = File(app.cacheDir, "bon.litertlm").apply { writeBytes(ByteArray(1_000) { 7 }) }
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        app.localAi.model.expect(model)
        app.localAi.isSupported = true
        // Répond toujours comme un texte qui parle du premier tag de la liste : la plage.
        val names = app.assets.open("tag_vectors.bin").use(TagRanking::read).names
        check(names.first() == "plage")
        app.localAi.open = { FakeEmbedder({ beach() }) }
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
        runBlocking { app.database.journalDao().saveDay(today, 70, "Sable et serviettes") }
    }

    /** Le vecteur de texte du premier tag, lu dans le fichier : trois entiers, un nom, puis lui. */
    private fun beach(): FloatArray = app.assets.open("tag_vectors.bin").use { input ->
        val data = java.nio.ByteBuffer.wrap(input.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val dimension = data.getInt(0)
        data.position(12)
        data.position(14 + data.short)
        FloatArray(dimension) { data.float }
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

    private fun import() = runBlocking { app.localAi.model.import(model.toUri()).join() }

    @Test
    fun `les idees arrivent en haut du choix, et ne s'ajoutent qu'au toucher`() {
        import()
        launch(Destination.Rate(today))
        press(hasContentDescription("Ajouter un tag"))
        waitFor("Idées de l’IA")
        waitFor("Plage")
        val dao = app.database.tagDao()
        assertEquals(emptyList<String>(), runBlocking { dao.observeDay(today).first() }.names())
        press(hasText("Plage") and isToggleable())
        waitUntilIdle { runBlocking { dao.observeDay(today).first() }.names() == listOf("Plage") }
        assertEquals("la liste ne bouge pas sous le doigt", true, isShown("Idées de l’IA"))
    }

    @Test
    fun `sans elle, rien ne change`() {
        launch(Destination.Rate(today))
        press(hasContentDescription("Ajouter un tag"))
        waitFor("Fermer")
        assertEquals(false, isShown("IA"))
    }

    @Test
    fun `un telephone trop ancien le dit, sans proposer de telechargement`() {
        app.localAi.isSupported = false
        launch(Destination.Year)
        press(hasText("Mémorables"))
        press(hasContentDescription("Réglages"))
        press(hasText("IA pour les tags", substring = true))
        waitFor("Ce téléphone ne peut pas la faire tourner.")
        assertEquals(false, isShown("Ouvrir le téléchargement"))
    }

    @Test
    fun `une panne se dit`() {
        import()
        app.localAi.open = { error("non") }
        launch(Destination.Rate(today))
        press(hasContentDescription("Ajouter un tag"))
        waitFor("L’IA n’a pas pu répondre.")
    }

    @Test
    fun `reglages - expliquer, mauvais fichier, pret, effacer`() {
        launch(Destination.Year)
        press(hasText("Mémorables"))
        press(hasContentDescription("Réglages"))
        press(hasText("IA pour les tags", substring = true))
        waitFor("Elle se trompe souvent")
        waitFor("Ouvrir le téléchargement")
        runBlocking { app.localAi.model.import(File(app.cacheDir, "faux").apply { writeText("non") }.toUri()).join() }
        waitFor("Ce n’est pas le bon fichier")
        import()
        waitFor("L’IA est prête.")
        press(hasText("Effacer l’IA", substring = true))
        press(hasText("Effacer"))
        waitFor("Ouvrir le téléchargement")
        assertEquals(ModelFile.State.Absent(), app.localAi.model.state.value)
    }
}
