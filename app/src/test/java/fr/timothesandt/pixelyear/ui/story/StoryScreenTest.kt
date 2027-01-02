package fr.timothesandt.pixelyear.ui.story

import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.Destination
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Le temps n'avance que si le test le demande : une story ne passe donc jamais toute seule par surprise. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class StoryScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 3, 31)
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
        runBlocking {
            for (day in 0L..89L) {
                val date = today.minusDays(day)
                val sport = day % 3 == 0L
                app.database.journalDao().saveDay(date, if (sport) 74 else if (date.monthValue == 2) 42 else 55, if (day == 9L) "Une longue marche au bord de l’eau." else null)
                if (sport) app.database.tagDao().addToDay(date, "Sport")
            }
        }
    }

    @After
    fun tearDown() {
        scenario.close()
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    /** Une IA a répondu, et la personne a gardé sa réponse. */
    private fun told(text: String) = runBlocking {
        app.reports.setWriter(ReportWriter.APP)
        app.database.reportDao().put(YearReportEntity(2026, text, ReportAuthor.APP, today))
    }

    private val answer = """
        ## Le sport revient souvent
        Ces jours-là semblent plus légers que les autres.
        [jours:tag.1]

        [graphique:mois]
        Février semble à part.

        [graphique:tag:1]
        Un écart qui semble tenir toute l’année.

        [question]
        Et au printemps ?
    """.trimIndent()

    private fun frames(seconds: Float) {
        compose.mainClock.advanceTimeBy((seconds * 1000).toLong())
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < limit) { "attendu : $what" }
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun shows(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() || named(text)
    private fun named(text: String) = compose.onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = waitUntil(text) { shows(text) }
    private fun press(text: String) = compose.onAllNodes((hasText(text, substring = true) or hasContentDescription(text)) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    private fun at(position: Int, of: Int) = waitUntil("story $position sur $of") { named("Story $position sur $of") }

    /** Défiler demande des images : rien n'avance tout seul sur ces pages, le temps peut donc couler. */
    private fun reach(matcher: SemanticsMatcher) {
        compose.mainClock.autoAdvance = true
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(matcher)
        compose.mainClock.autoAdvance = false
    }

    private fun openRecap() {
        compose.mainClock.autoAdvance = false
        scenario = ActivityScenario.launch(shadowOf(Destination.Year.pendingIntent(app)).savedIntent)
        waitFor("Voir le récap")
        press("Voir le récap")
        waitUntil("les stories") { compose.onAllNodes(hasTestTag(STORY)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun openPage() {
        openRecap()
        press("Voir la page complète")
        waitFor("Voir en stories")
    }

    private fun play() = openRecap()

    private fun tap(share: Float) {
        compose.onNode(hasTestTag(STORY)).performTouchInput {
            down(Offset(width * share, height * 0.5f))
            up()
        }
        frames(0.1f)
    }

    private val count get() = checkNotNull(Regex("""sur (\d+)""").find(compose.onNode(hasContentDescription("Story ", substring = true)).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first())).groupValues[1].toInt()

    @Test
    fun `sans IA - les stories de l'app, aucune etiquette, et la derniere reste`() {
        play()
        waitFor("90 jours, un par un")
        val total = count
        assertTrue("$total", total in 5..20)
        repeat(total - 1) {
            assertFalse(shows("Phrase de l’IA"))
            assertFalse(shows("Interprété par l’IA"))
            tap(0.8f)
        }
        at(total, total)
        waitFor("Sans IA : tout est calculé")
        frames(60f)
        at(total, total)
        press("Revoir")
        at(1, total)
        repeat(total - 1) { tap(0.8f) }
        press("Voir la page complète")
        waitFor("Récap 2026")
    }

    @Test
    fun `avec une IA - ordre, etiquettes, source et question`() {
        told(answer)
        play()
        at(1, 4)
        waitFor("Interprété par l’IA")
        waitFor("D’après 30 jours avec « Sport »")
        tap(0.8f)
        waitFor("Phrase de l’IA : Février semble à part.")
        assertTrue("le titre est celui de l'app", shows("Mois après mois"))
        tap(0.8f)
        waitFor("Phrase de l’IA : Un écart")
        tap(0.8f)
        waitFor("Et au printemps ?")
        waitFor("elle peut se tromper")
    }

    @Test
    fun `toucher a gauche revient, jamais avant la premiere`() {
        told(answer)
        play()
        at(1, 4)
        tap(0.1f)
        at(1, 4)
        tap(0.5f)
        at(2, 4)
        tap(0.29f)
        at(1, 4)
    }

    @Test
    fun `avance seule, sauf pendant un appui ou une pause`() {
        told(answer)
        play()
        at(1, 4)
        val story = compose.onNode(hasTestTag(STORY))
        story.performTouchInput { down(Offset(width * 0.8f, height * 0.5f)) }
        frames(30f)
        at(1, 4)
        story.performTouchInput { up() }
        frames(0.5f)
        at(1, 4)
        press("Mettre en pause")
        frames(30f)
        at(1, 4)
        press("Reprendre")
        frames(16f)
        at(2, 4)
    }

    @Test
    fun `rotation - la meme story, en pause`() {
        told(answer)
        play()
        tap(0.8f)
        at(2, 4)
        frames(1f)
        scenario.recreate()
        at(2, 4)
        waitFor("Reprendre")
        frames(30f)
        at(2, 4)
        press("Reprendre")
        frames(16f)
        at(3, 4)
    }

    @Test
    fun `tourner des l'arrivee sur la derniere story ne la laisse pas a moitie vide`() {
        told(answer)
        play()
        // L'ouverture de l'écran est finie.
        frames(1f)
        repeat(3) { tap(0.8f) }
        at(4, 4)
        fun settled() = compose.onNode(hasTestTag(STORY)).fetchSemanticsNode().config[StorySettled]
        assertFalse("les boutons arrivent encore", settled())
        scenario.recreate()
        at(4, 4)
        frames(0.1f)
        assertTrue("aucun bouton ne relancerait l'animation", settled())
    }

    @Test
    fun `un texte corrige a la main dit de quand il est`() {
        app.reports.setWriter(ReportWriter.APP)
        runBlocking { app.database.reportDao().put(YearReportEntity(2026, answer, ReportAuthor.APP, LocalDate.of(2026, 3, 2), edited = true)) }
        play()
        at(1, 4)
        waitFor("Texte corrigé par toi, écrit le 2 mars 2026")
        tap(0.8f)
        at(2, 4)
        waitFor("Texte corrigé par toi, écrit le 2 mars 2026")
    }

    @Test
    fun `autre app puis retour - en pause aussi`() {
        told(answer)
        play()
        tap(0.8f)
        at(2, 4)
        // L'ouverture de l'écran est finie.
        frames(1f)
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        frames(30f)
        at(2, 4)
        assertTrue(shows("Reprendre"))
    }

    @Test
    fun `le detail arrete la story, ouvre ses jours, et y revient`() {
        told(answer)
        play()
        waitFor("D’après 30 jours")
        press("D’après 30 jours")
        waitFor("Le détail de cette story")
        waitFor("Ce que l’app a calculé")
        frames(30f)
        assertTrue("pas de story suivante dessous", shows("Le détail de cette story"))
        reach(hasText("Samedi 28 mars", substring = true))
        press("Samedi 28 mars")
        waitUntil("la journée") { !shows("Le détail de cette story") }
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Le détail de cette story")
        assertTrue("au même endroit de la page", shows("Samedi 28 mars"))
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        at(1, 4)
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("Voir le récap")
    }

    @Test
    fun `fermer par la croix`() {
        play()
        press("Fermer les stories")
        waitFor("Voir le récap")
    }

    @Test
    fun `phrases sur la page, puis masquees, sans rien effacer`() {
        told(answer)
        openPage()
        waitFor("Phrases de l’IA")
        reach(hasContentDescription("Phrase de l’IA : Février semble à part."))
        reach(hasContentDescription("Phrase de l’IA : « Sport » : Un écart qui semble tenir toute l’année."))
        reach(hasText("Phrases de l’IA"))
        press("Phrases de l’IA")
        waitUntil("réglage gardé") { !app.settings.aiPhrases.value }
        reach(hasText("Mois par mois"))
        // Les phrases se relisent hors du fil de l'écran.
        waitUntil("aucune phrase") { !named("Phrase de l’IA") }
        assertEquals(answer, runBlocking { app.database.reportDao().observe(2026).first()?.text })
        reach(hasText("Voir en stories"))
        press("Voir en stories")
        // Masquées sur la page seulement : l'IA est toujours autorisée.
        waitFor("Interprété par l’IA")
    }

    @Test
    fun `IA coupee - son recap est garde mais ne se montre plus seul`() {
        told(answer)
        app.reports.turn(false)
        play()
        waitFor("90 jours, un par un")
        val total = count
        repeat(total - 1) { tap(0.8f) }
        waitFor("Voir avec l’IA")
        press("Voir avec l’IA")
        waitFor("Interprété par l’IA")
        assertEquals(answer, runBlocking { app.database.reportDao().observe(2026).first()?.text })
    }

    @Test
    fun `reponse inutilisable - les stories de l'app, et pourquoi`() {
        told("Désolé, je ne peux pas.")
        openPage()
        waitFor("n’a pas pu être mis en stories")
        press("Voir en stories")
        waitFor("90 jours, un par un")
    }

    @Test
    fun `animations coupees - tout est la, rien n'avance`() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        told(answer)
        play()
        at(1, 4)
        frames(60f)
        at(1, 4)
        assertFalse("rien à mettre en pause", named("Mettre en pause"))
        tap(0.8f)
        at(2, 4)
    }

    @Test
    fun `lecteur d'ecran - rien n'avance, position, actions et boutons`() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        told(answer)
        play()
        at(1, 4)
        frames(60f)
        at(1, 4)
        fun actions() = compose.onNode(hasContentDescription("Story ", substring = true)).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Suivante"), actions().map { it.label })
        compose.runOnUiThread { actions().single().action() }
        at(2, 4)
        assertEquals(listOf("Suivante", "Précédente"), actions().map { it.label })
        press("Précédente")
        at(1, 4)
        assertEquals("Story 1 sur 4. Le sport revient souvent", compose.onNode(hasTestTag(STORY)).fetchSemanticsNode().config[SemanticsProperties.PaneTitle])
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun `petit ecran et grand texte - la story attend et defile jusqu'au lien`() {
        RuntimeEnvironment.setFontScale(2f)
        told(answer)
        play()
        at(1, 4)
        frames(60f)
        at(1, 4)
        press("D’après 30 jours")
        waitFor("Le détail de cette story")
    }
}
