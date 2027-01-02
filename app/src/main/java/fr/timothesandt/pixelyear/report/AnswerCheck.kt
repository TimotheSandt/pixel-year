package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.data.YearReportEntity

/** Le même contrôle pour la réponse de toutes les IA, avant que la personne la relise. */
object AnswerCheck {
    sealed interface Checked {
        data class Fine(val text: String) : Checked
        data class Refused(val why: AiFailure) : Checked
    }

    /** [isOrder] dit si ce texte est la demande elle-même, encore dans le presse-papiers ou renvoyée telle quelle. */
    fun check(answer: String?, isOrder: (String) -> Boolean = { false }): Checked = when {
        answer.isNullOrBlank() -> Checked.Refused(AiFailure.UNREADABLE)
        isOrder(answer) -> Checked.Refused(AiFailure.ECHO)
        else -> Checked.Fine(answer.trim().take(YearReportEntity.LONGEST))
    }
}
