package fr.timothesandt.pixelyear.ui.day

import androidx.lifecycle.SavedStateHandle
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.CriterionScoreEntity
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.DayRecord
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.data.MomentScoreEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DayEditorStateTest {
    private val date = LocalDate.of(2026, 9, 16)
    private val categories = listOf(
        CriterionEntity(1, "Travail", 0),
        CriterionEntity(2, "Santé", 1),
        CriterionEntity(3, "Ancienne", 2, archived = true),
    )
    private val empty = StoredDay(record = null, allCriteria = categories)

    @Test
    fun `sans rien, aucune note n'est affichee`() {
        val state = DayEditorState.of(empty, EntryDraft())
        assertNull(state.global)
        assertNull(state.estimate)
        assertFalse(state.closed || state.dirty)
        assertEquals(listOf("Travail", "Santé"), state.categories.map { it.name })
        assertTrue(state.categories.all { it.score == null })
    }

    @Test
    fun `noter la journee ne remplit aucune categorie`() {
        val state = DayEditorState.of(empty, EntryDraft(global = Edit(74), categories = mapOf(1L to Edit(88))))
        assertEquals(74, state.global)
        assertEquals(listOf(88, null), state.categories.map { it.score })
        assertTrue(state.dirty)
        assertFalse(state.closed)
    }

    @Test
    fun `l'estimation suit la saisie en cours et compte les moments`() {
        val moment = MomentRecord(
            MomentEntity(1, date, LocalTime.NOON),
            listOf(MomentScoreEntity(1, 2, 20)),
        )
        val stored = empty.copy(
            record = DayRecord(DayEntity(date), listOf(CriterionScoreEntity(date, 1, 50)), listOf(moment)),
        )
        assertEquals("(2×50 + 20) / 3", 40, DayEditorState.of(stored, EntryDraft()).estimate)
        val edited = DayEditorState.of(stored, EntryDraft(categories = mapOf(1L to Edit(80))))
        assertEquals("(2×80 + 20) / 3", 60, edited.estimate)
        assertNull("une estimation n'est pas une note", edited.global)
        val cleared = DayEditorState.of(stored, EntryDraft(categories = mapOf(1L to Edit(null))))
        assertNull(cleared.categories[0].score)
        assertEquals(20, cleared.estimate)
    }

    @Test
    fun `une categorie archivee reste visible la ou elle a ete notee`() {
        val stored = empty.copy(record = DayRecord(DayEntity(date, 74), listOf(CriterionScoreEntity(date, 3, 20))))
        val state = DayEditorState.of(stored, EntryDraft())
        assertEquals(listOf("Travail", "Santé", "Ancienne"), state.categories.map { it.name })
        assertTrue(state.closed)
    }

    @Test
    fun `un moment demande au moins une note, globale ou de categorie`() {
        val stored = StoredMoment(null, categories)
        assertFalse(MomentEditorState.of(stored, EntryDraft(reason = "Rien")).canSave)
        assertTrue(MomentEditorState.of(stored, EntryDraft(global = Edit(0))).canSave)
        assertTrue(MomentEditorState.of(stored, EntryDraft(categories = mapOf(2L to Edit(30)))).canSave)

        val saved = StoredMoment(MomentRecord(MomentEntity(4, date, LocalTime.NOON, 60)), categories)
        assertEquals(60, MomentEditorState.of(saved, EntryDraft()).global)
        assertFalse("note globale effacée", MomentEditorState.of(saved, EntryDraft(global = Edit(null))).canSave)
    }

    @Test
    fun `la saisie de la petite fenetre l'emporte champ par champ`() {
        val holder = DraftHolder(SavedStateHandle())
        holder.setGlobal(Edit(40))
        holder.setReason("Dans l'app")
        holder.setCategory(1, 10)
        holder.setCategory(2, 20)
        holder.merge(EntryDraft(global = Edit(80), categories = mapOf(2L to Edit(null))))
        assertEquals(
            EntryDraft(Edit(80), mapOf(1L to Edit(10), 2L to Edit(null)), "Dans l'app"),
            holder.draft,
        )
    }
}
