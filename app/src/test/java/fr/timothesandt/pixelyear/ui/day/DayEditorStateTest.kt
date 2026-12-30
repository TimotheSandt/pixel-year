package fr.timothesandt.pixelyear.ui.day

import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.CriterionScoreEntity
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DayEditorStateTest {
    private val date = LocalDate.of(2026, 9, 16)
    private val empty = StoredDay(
        day = null,
        allCriteria = listOf(
            CriterionEntity(1, "Travail", 0),
            CriterionEntity(2, "Santé", 1),
            CriterionEntity(3, "Ancien", 2, archived = true),
        ),
        criterionScores = emptyList(),
        moments = emptyList(),
        previousDayClosed = true,
        previousDayHasMoments = false,
    )

    @Test
    fun `sans rien, aucune note n'est affichee`() {
        val state = DayEditorState.of(empty, DayDraft())
        assertNull(state.global)
        assertNull(state.proposal)
        assertFalse(state.closed || state.dirty)
        assertEquals(listOf("Travail", "Santé"), state.criteria.map { it.name })
        assertTrue(state.criteria.all { it.effective == null })
    }

    @Test
    fun `un moment donne une proposition, jamais une note`() {
        val moments = listOf(MomentEntity(1, date, LocalTime.NOON, 60), MomentEntity(2, date, LocalTime.NOON, 41))
        val state = DayEditorState.of(empty.copy(moments = moments), DayDraft())
        assertEquals(51, state.proposal)
        assertNull(state.global)
        assertFalse(state.closed)
    }

    @Test
    fun `le brouillon recouvre la base sans la clore`() {
        val state = DayEditorState.of(empty, DayDraft(global = 74, criteria = mapOf(1L to 88)))
        assertEquals(74, state.global)
        assertTrue(state.dirty)
        assertFalse(state.closed)
        assertEquals(listOf(88 to 88, null to 74), state.criteria.map { it.own to it.effective })
    }

    @Test
    fun `suivre a nouveau la note du jour retire la note propre`() {
        val stored = empty.copy(
            day = DayEntity(date, 74, "Bien"),
            criterionScores = listOf(CriterionScoreEntity(date, 1, 20)),
        )
        assertEquals(20, DayEditorState.of(stored, DayDraft()).criteria[0].effective)
        val state = DayEditorState.of(stored, DayDraft(criteria = mapOf(1L to null)))
        assertNull(state.criteria[0].own)
        assertEquals(74, state.criteria[0].effective)
        assertEquals("Bien", state.reason)
        assertTrue(state.closed && state.dirty)
    }
}
