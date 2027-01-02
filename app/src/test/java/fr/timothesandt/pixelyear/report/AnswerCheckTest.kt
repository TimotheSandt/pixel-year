package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.data.YearReportEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerCheckTest {
    @Test
    fun `toutes les reponses passent le meme controle`() {
        assertEquals(AnswerCheck.Checked.Fine("Ton année."), AnswerCheck.check("  Ton année.\n"))
        listOf(null, "", " \n ").forEach { assertEquals(AnswerCheck.Checked.Refused(AiFailure.UNREADABLE), AnswerCheck.check(it)) }
        assertEquals(AnswerCheck.Checked.Refused(AiFailure.ECHO), AnswerCheck.check("demande") { it == "demande" })
        assertEquals(YearReportEntity.LONGEST, (AnswerCheck.check("a".repeat(90_000)) as AnswerCheck.Checked.Fine).text.length)
    }
}
