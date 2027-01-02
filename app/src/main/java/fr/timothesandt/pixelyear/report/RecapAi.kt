package fr.timothesandt.pixelyear.report

import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.online.Spent
import fr.timothesandt.pixelyear.story.StoryTopics
import kotlinx.coroutines.flow.StateFlow

/** Pourquoi une IA n'a rien donné, quelle qu'elle soit. Jamais le message d'un service : certains y recopient une partie de la clé. */
enum class AiFailure {
    NO_KEY, VAULT, KEY_REFUSED, NO_CREDIT, TOO_MANY, UNKNOWN_MODEL, TOO_LONG, REJECTED, SERVICE_DOWN, NO_NETWORK, TIMEOUT, NOT_SECURE, INTERRUPTED,

    /** Le service ne donne pas la liste de ses modèles. */
    NO_LIST,

    /** La réponse s'arrête avant la fin. */
    CUT,
    DECLINED,
    UNREADABLE,

    /** C'est la demande elle-même, renvoyée telle quelle. */
    ECHO,

    /** Trop peu de journées pour que l'IA du téléphone ait deux phrases à relier. */
    TOO_LITTLE,

    /** Aucune page de l'IA du téléphone n'a passé la relecture. */
    NOTHING_SURE,

    /** Le service refuse la forme de réponse demandée. Le prochain envoi s'en passera. */
    NO_SCHEMA,

    /** Le téléphone n'a pas pu noter ce qui allait partir : rien n'est parti. */
    NO_TRACE,

    /** Une réponse, mais rien dont on puisse faire une story. */
    UNUSABLE,
    BROKEN,
}

/** [status] : le code HTTP du service, s'il a répondu. [connection] et [service] : celle qui a échoué, et son nom. [spent] : compté quand même. */
data class AiFailed(val why: AiFailure, val status: Int? = null, val connection: String? = null, val spent: Spent? = null, val service: String = "")

sealed interface AiState {
    /** [failure] : pourquoi la dernière demande n'a rien donné. [spent] : ce que la dernière réponse a compté. Les deux pour [scope]. */
    data class Idle(val failure: AiFailed? = null, val scope: String? = null, val spent: Spent? = null) : AiState

    /**
     * [done] pages sur [total], ou zéro si l'IA ne le dit pas. [stopping] : annulé, mais la page en cours se termine d'abord.
     * [service] : à qui le texte est parti. [correcting] : la seconde demande, annoncée avant l'envoi.
     */
    data class Writing(val scope: String, val done: Int = 0, val total: Int = 0, val stopping: Boolean = false, val service: String = "", val correcting: Boolean = false) : AiState
}

/**
 * Ce qu'on demande à une IA. [text] : la consigne et les notes, telles que la personne vient de les lire en entier. Nul pour
 * l'IA du téléphone : elle ne reçoit jamais un texte de la personne, seulement les phrases du récap, avec sa propre consigne.
 * [keys] : ce que désignent les numéros de ce texte (`StoryRequest.keys`).
 */
data class RecapOrder(val topics: StoryTopics, val text: String?, val keys: List<String> = emptyList()) {
    val recap: YearRecap get() = topics.recap
}

/**
 * Une IA qui peut écrire le rapport d'une année : l'app d'IA de la personne, celle du téléphone ou un service en ligne. Sa
 * réponse passe toujours par [AnswerCheck], puis attend d'être relue dans [Reports.incoming].
 */
interface RecapAi {
    val author: ReportAuthor
    val state: StateFlow<AiState>

    /** Seulement depuis un bouton. Une demande, et une seconde au plus, annoncée avant, si rien de la première ne peut servir. */
    fun write(order: RecapOrder)
    fun cancel()
}
