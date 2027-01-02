package fr.timothesandt.pixelyear.report

/** Le même contrôle pour la réponse de toutes les IA, avant que la personne la relise. */
object AnswerCheck {
    /** Bien plus que ce que la base garde : c'est le récap contrôlé qui doit y tenir, pas la réponse brute. */
    const val LONGEST = 60_000

    sealed interface Checked {
        data class Fine(val text: String) : Checked
        data class Refused(val why: AiFailure) : Checked
    }

    /** [isOrder] dit si ce texte est la demande elle-même, encore dans le presse-papiers ou renvoyée telle quelle. */
    fun check(answer: String?, isOrder: (String) -> Boolean = { false }): Checked = when {
        answer.isNullOrBlank() -> Checked.Refused(AiFailure.UNREADABLE)
        isOrder(answer) -> Checked.Refused(AiFailure.ECHO)
        else -> Checked.Fine(answer.trim().take(LONGEST))
    }
}
