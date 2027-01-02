package fr.timothesandt.pixelyear.ui.recap

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.closeAfterWork
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.PeriodPhotoEntity
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.PlaceSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.fullLabel
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class RecapScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private val journal get() = app.database.journalDao()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
    }

    @After
    fun tearDown() {
        scenario?.close()
        app.closeAfterWork()
    }

    private fun waitUntilIdle(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun isShown(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun isNamed(name: String) = compose.onAllNodes(hasContentDescription(name, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = waitUntilIdle { isShown(text) }
    private fun waitNamed(name: String) = waitUntilIdle { isNamed(name) }

    /** L'écran vient de charger : un vrai toucher pourrait tomber à côté. */
    private fun press(text: String) = compose.onNode(hasText(text, substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    private fun pressNamed(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)

    private fun openRecap() {
        scenario = ActivityScenario.launch(shadowOf(Destination.Year.pendingIntent(app)).savedIntent)
        waitFor("Voir le récap")
        press("Voir le récap")
        // Trop peu de jours pour des stories : la page s'ouvre directement.
        waitUntilIdle { isNamed("Voir la page complète") || isShown("Récap 2026") }
        if (isNamed("Voir la page complète")) pressNamed("Voir la page complète")
        waitFor("Récap 2026")
    }

    /** Fait défiler la page jusqu'à ce que [matcher] se montre. */
    private fun reach(matcher: SemanticsMatcher) {
        // La page peut se recalculer juste à ce moment : ses morceaux n'y sont pas encore tous.
        waitUntilIdle { runCatching { compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(matcher) }.exceptionOrNull().let { if (it != null && it !is AssertionError) throw it else it == null } }
        waitUntilIdle { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun reach(text: String) = reach(hasText(text, substring = true))
    private fun reachNamed(name: String) = reach(hasContentDescription(name, substring = true))

    /** Ouvre une partie par le menu. */
    private fun jumpTo(part: String) {
        press("Aller à")
        waitFor(part)
        compose.onNode(hasText(part) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        waitUntilIdle { !compose.onAllNodes(isPopup()).fetchSemanticsNodes().any() && isShown(part) }
    }

    /** Une ligne du récap se lit d'un seul bloc : elle se trouve par ce qu'elle dit. */
    private fun pressRow(says: String) {
        reachNamed(says)
        compose.onAllNodes(hasContentDescription(says, substring = true) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    private val order = listOf(
        "Mois par mois", "Ton année en pixels", "Comment tes journées", "Avec un tag, et sans", "Tes tags dans l’année", "Ton rythme",
        "Tes catégories", "Ton plus beau jour", "Ton jour le plus dur", "Ce qui t’a marqué", "En images",
    )

    /** Une ligne et son fichier, comme après un vrai ajout. */
    private fun file(number: Int, extension: String = "jpg"): String {
        val name = "00000000-0000-0000-0000-%012d.$extension".format(number)
        val file = File(app.filesDir, "photos/$name")
        file.parentFile?.mkdirs()
        file.outputStream().use { createBitmap(20, 20).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return name
    }

    /** De quoi remplir toutes les parties, sauf les lieux. */
    private fun fullYear() = runBlocking {
        val work = app.database.criterionDao().add("Projet")
        for (day in 0L..19L) {
            journal.saveDay(today.minusDays(60 + day), if (day % 3 == 0L) 80 else 40, null, mapOf(work to 50))
            if (day % 3 == 0L) app.database.tagDao().addToDay(today.minusDays(60 + day), "Sport")
            journal.saveDay(today.minusDays(20 + day), 60, null)
        }
        journal.saveDay(today.minusDays(1), 97, "Le grand jour")
        app.database.photoDao().add(PhotoEntity(date = today.minusDays(1), file = file(1)))
        // Cette journée n'a que sa vidéo.
        app.database.photoDao().add(PhotoEntity(date = today.minusDays(2), file = file(2, "mp4"), duration = 65_000))
        val stage = app.database.periodDao().save(
            PeriodEntity(start = LocalDate.of(2025, 12, 29), end = LocalDate.of(2026, 1, 2), text = "Stage à la montagne", manuallyMemorable = true),
        )
        app.database.periodDao().insertPhotos(listOf(PeriodPhotoEntity(periodId = stage, file = file(3))))
    }

    @Test
    fun `rien d'enregistre - pas de recap`() {
        scenario = ActivityScenario.launch(shadowOf(Destination.Year.pendingIntent(app)).savedIntent)
        waitFor("Voir les tags")
        assertEquals(false, isShown("Voir le récap"))
    }

    @Test
    fun `un texte sans note - le recap dit ce qui manque`() {
        runBlocking { journal.saveDay(today, null, "Rien à dire") }
        openRecap()
        waitFor("Il faut au moins une journée notée.")
        assertEquals(false, isShown("Aller à"))
    }

    @Test
    fun `un seul jour - une page, sans rien comparer`() {
        runBlocking { journal.saveDay(today, 62, null) }
        openRecap()
        waitFor("1 jour compté sur 259.")
        waitFor("Année en cours, comptée jusqu’au 16 septembre.")
        assertEquals(false, isShown("Aller à"))
        assertEquals(false, isShown("Ton plus beau jour"))
        pressNamed("Retour")
        waitFor("Voir le récap")
    }

    @Test
    fun `une seule page, dans l'ordre, et chaque chiffre a ses jours`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés sur 259.")
        // Chaque partie se trouve en descendant, jamais en remontant.
        var last = -1
        order.forEach {
            reach(it)
            val index = compose.onAllNodes(hasScrollToNodeAction()).onFirst().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            assertTrue(it, index >= last)
            last = index.toInt()
        }
        jumpTo("Mois par mois")
        reachNamed("Septembre, ")
        reachNamed("Sport, + 2,7 points. 8,0 sur 7 jours avec, 5,3 sur 34 jours sans")
        reach("Ce sont des coïncidences")
        reachNamed("Sport, 7 jours. juin")
        reachNamed("Stable, de 5,0 à 5,0")
        reach("« Le grand jour »")
        reach("29 décembre 2025 au 2 janvier 2026")
        reachNamed("Photo, 1er janvier")
        assertEquals("personne n'écrit de récap", false, isShown("Faire écrire"))
    }

    @Test
    fun `faire ecrire le recap - montre seulement si une IA est choisie`() {
        fullYear()
        openRecap()
        app.reports.setWriter(ReportWriter.APP)
        try {
            waitFor("41 jours comptés")
            reach("Faire écrire mon récap")
            press("Faire écrire mon récap")
            waitFor("Récap par IA 2026")
        } finally {
            app.reports.setWriter(ReportWriter.NOBODY)
        }
    }

    @Test
    fun `un tag s'ouvre sur son portrait, puis une journee, et on revient au meme endroit`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        pressRow("Sport, 7 jours")
        waitFor("7 jours · 8,0 de moyenne")
        reachNamed("Note de la journée, + 2,7 points")
        reachNamed("Année 2026 en pixels. 7 jours")
        val day = today.minusDays(60)
        reach(day.fullLabel())
        press(day.fullLabel())
        waitNamed("Modifier cette journée")
        pressNamed("Retour")
        waitFor(day.fullLabel())
        pressNamed("Retour")
        waitFor("Tes tags dans l’année")
        pressNamed("Retour")
        waitFor("Voir le récap")
    }

    @Test
    fun `le portrait mene au tag de toutes les annees, et s'efface si le tag disparait`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        pressRow("Sport, 7 jours")
        waitFor("7 jours · 8,0 de moyenne")
        reach("Toutes années confondues")
        press("Toutes années confondues")
        waitNamed("Renommer le tag")
        runBlocking { app.database.tagDao().run { deleteForever(observeAll().first().single().id) } }
        // Ni le tag ni sa partie n'existent plus : le récap revient à la page.
        waitFor("Récap 2026")
        reach("Ton rythme")
        assertEquals(false, isNamed("Sport"))
    }

    @Test
    fun `un niveau, un mois et un pixel ouvrent leurs journees`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        pressRow("Exceptionnelle, 9,0 à 10,0, 1 jour")
        waitFor("« Le grand jour »")
        waitFor("1 jour · 9,7 de moyenne")
        pressNamed("Retour")
        waitFor("Comment tes journées")
        pressRow("Août, ")
        waitFor("20 jours · 6,0 de moyenne")
        pressNamed("Retour")
        reachNamed("Année 2026 en pixels")
        compose.onNode(hasContentDescription("Année 2026 en pixels", substring = true)).performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(today.minusDays(1).dayOfYear - 1f)) }
        reach("Mardi 15 septembre")
        press("Mardi 15 septembre")
        waitNamed("Modifier cette journée")
    }

    @Test
    fun `une journee ouverte ramene au meme endroit, meme si une partie a disparu`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        reach("Stage à la montagne")
        press("« Stage à la montagne »")
        waitFor("Modifier la période")
        // La partie des tags n'a plus de quoi exister.
        runBlocking { app.database.tagDao().run { deleteForever(observeAll().first().single().id) } }
        pressNamed("Retour")
        waitFor("Stage à la montagne")
        jumpTo("Mois par mois")
        press("Aller à")
        waitFor("En images")
        assertEquals(false, isShown("Tes tags dans l’année"))
    }

    @Test
    fun `une photo ouvre sa journee, a noter si elle ne l'est pas, ou sa periode`() {
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        reachNamed("Vidéo, 14 septembre")
        pressNamed("Vidéo, 14 septembre")
        waitNamed("Pourquoi cette note ?")
        pressNamed("Retour")
        waitNamed("Photo, 15 septembre")
        pressNamed("Photo, 15 septembre")
        waitNamed("Modifier cette journée")
        pressNamed("Retour")
        waitNamed("Photo, 1er janvier")
        pressNamed("Photo, 1er janvier")
        waitFor("Stage à la montagne")
    }

    @Test
    fun `les images d'un tag se montrent seules`() {
        fullYear()
        runBlocking {
            app.database.photoDao().add(List(3) { PhotoEntity(date = today.minusDays(60), file = file(10 + it)) })
        }
        openRecap()
        waitFor("41 jours comptés")
        reachNamed("Photo, 15 septembre")
        press("Sport, 3")
        waitUntilIdle { !isNamed("Photo, 15 septembre") }
        assertEquals(3, compose.onAllNodes(hasContentDescription("Photo, 18 juillet")).fetchSemanticsNodes().size)
        reach("Voir ce tag")
        press("Voir ce tag")
        waitFor("Ses journées et tes notes")
    }

    @Test
    fun `deux villes ont leur partie`() {
        runBlocking {
            for (day in 1L..12L) {
                journal.saveDay(today.minusDays(day), 60, null)
                // Lisbonne, puis Tokyo.
                app.database.placeDao().set(PlaceTarget(today.minusDays(day), null), if (day < 6) Place(38.7223, -9.1393) else Place(35.6895, 139.6917), PlaceSource.MANUAL)
            }
        }
        openRecap()
        waitFor("12 jours comptés")
        waitUntilIdle { runCatching { reach("Tes endroits") }.isSuccess }
        pressRow("Lisbonne, 5 jours notés, 6,0 de moyenne")
        waitFor("Près de Lisbonne")
    }

    @Test
    fun `le 1er janvier avant la fin de la journee, c'est encore l'annee d'avant`() {
        app.settings.save(app.settings.settings.value.copy(dayEnd = DayEnd(4)))
        app.now = { LocalDateTime.of(2027, 1, 1, 1, 0) }
        runBlocking { journal.saveDay(LocalDate.of(2026, 12, 31), 70, null) }
        openRecap()
        waitFor("Année en cours, comptée jusqu’au 31 décembre.")
        waitFor("1 jour compté sur 365.")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night")
    fun `texte a 180 pour cent, petit ecran sombre - toutes les parties se parcourent`() {
        RuntimeEnvironment.setFontScale(1.8f)
        fullYear()
        openRecap()
        waitFor("41 jours comptés")
        order.forEach(::reach)
        pressRow("Sport, 7 jours")
        waitFor("Ses journées et tes notes")
    }
}
