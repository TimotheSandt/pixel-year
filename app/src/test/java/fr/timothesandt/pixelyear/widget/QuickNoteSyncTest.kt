package fr.timothesandt.pixelyear.widget

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.QuickNoteStore
import fr.timothesandt.pixelyear.ui.day.DayViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate

/** La barre du widget et l'app écrivent la même note : le dernier geste doit toujours l'emporter. */
@RunWith(AndroidJUnit4::class)
class QuickNoteSyncTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val today = LocalDate.of(2026, 9, 16)
    private val journal get() = app.database.journalDao()

    @Before
    fun setUp() {
        app.now = { today.atTime(20, 0) }
    }

    @After
    fun close() {
        runBlocking { app.widgets.refresh().join() }
        app.database.close()
    }

    private fun global() = runBlocking { journal.observeDay(today).first() }?.globalScore
    private fun rate(score: Int) = runBlocking { app.widgets.quickRate(today, score).join() }

    private fun model(saved: SavedStateHandle = SavedStateHandle()) = DayViewModel(
        date = today,
        journal = journal,
        criteria = app.database.criterionDao(),
        periods = app.database.periodDao(),
        savedState = saved,
        onClosed = {},
        quickNotes = app.quickNotes,
        onUndoQuickNote = { app.widgets.undoQuickRate(it) },
        onValidateQuickNote = { app.widgets.validateQuickRate(it) },
        onDaysChanged = {},
        onCategoriesNoted = { _, _ -> },
        onSaveMoment = app.widgets::saveQuickMoment,
    )

    private fun waitUntil(condition: () -> Boolean) {
        val limit = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < limit) { "Rien ne vient" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    @Test
    fun `deux cases touchees coup sur coup s'enregistrent dans l'ordre`() {
        repeat(300) {
            app.widgets.quickRate(today, 70)
            runBlocking { app.widgets.quickRate(today, 80).join() }
            runBlocking { app.widgets.refresh().join() }
            assertEquals("essai $it", 80, global())
        }
    }

    @Test
    fun `toucher la case deja notee ne cree pas de note du widget`() {
        runBlocking { journal.saveDay(today, 70, null) }
        rate(70)
        assertTrue(app.quickNotes.notes.value.isEmpty())
        rate(30)
        rate(70)
        assertTrue("revenue à la note normale", app.quickNotes.notes.value.isEmpty())
    }

    @Test
    fun `la barre l'emporte sur une note en cours dans l'app, pas sur le reste de la saisie`() {
        runBlocking { journal.saveDay(today, 74, null) }
        val saved = SavedStateHandle()
        val model = model(saved)
        model.setGlobal(20)
        model.setReason("En cours")
        rate(50)
        waitUntil { model.draft.global == null }
        assertEquals("En cours", model.draft.reason)

        model.setGlobal(90)
        runBlocking { app.widgets.undoQuickRate(today).join() }
        waitUntil { model.draft.global == null }
        assertEquals(74, global())
        assertEquals("En cours", model.draft.reason)
    }

    @Test
    fun `enregistrer une categorie ne reecrit pas une ancienne note`() {
        runBlocking { journal.saveDay(today, 74, null) }
        val model = model()
        model.setCategory(1, 40)
        rate(50)
        model.save()
        waitUntil { runBlocking { journal.observeRecord(today).first() }!!.scores.isNotEmpty() }
        assertEquals(50, global())
        assertEquals("toujours annulable", 74, app.quickNotes.notes.value[today]?.previous)
    }

    @Test
    fun `une note en cours retrouvee apres l'arret de l'app est depassee par la barre`() {
        runBlocking { journal.saveDay(today, 74, null) }
        val saved = SavedStateHandle()
        model(saved).run {
            setGlobal(20)
            setReason("En cours")
        }
        assertEquals("sans geste du widget, elle est retrouvée", 20, model(saved).draft.global?.score)
        app.quickNotes.countGesture(today)
        assertEquals("relu depuis le téléphone", 1, QuickNoteStore(app).gestureOf(today))
        val restored = model(saved)
        assertNull(restored.draft.global)
        assertEquals("En cours", restored.draft.reason)
        restored.setGlobal(60)
        assertEquals("choisie après, elle compte", 60, model(saved).draft.global?.score)
    }

    @Test
    fun `annuler sans rien a annuler laisse la note en cours`() {
        runBlocking { journal.saveDay(today, 74, null) }
        val model = model()
        model.setGlobal(20)
        runBlocking { app.widgets.undoQuickRate(today).join() }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(20, model.draft.global?.score)
        assertEquals(74, global())
    }
}
