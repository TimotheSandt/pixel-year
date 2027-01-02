package fr.timothesandt.pixelyear.report

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.online.Connection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Qui écrit le rapport d'une année. Le récap calculé par l'app, lui, est toujours là. */
enum class ReportWriter { NOBODY, PHONE, APP, ONLINE }

/**
 * Les rapports écrits par une IA. Avec « mon app d'IA », Pixel Year n'envoie rien : elle prépare un texte, la personne le
 * partage avec l'app de son choix, puis en rapporte la réponse.
 */
class Reports(private val app: PixelYearApplication) {
    private val preferences = app.getSharedPreferences("reports", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(ReportWriter.entries.find { it.name == preferences.getString(WRITER, null) } ?: ReportWriter.NOBODY)

    /** Personne au départ. Hors de l'export : ce choix ne vaut que pour ce téléphone. */
    val writer: StateFlow<ReportWriter> = current.asStateFlow()

    fun setWriter(writer: ReportWriter) {
        preferences.edit { putString(WRITER, writer.name) }
        current.value = writer
        // « Pixel Year » n'apparaît dans le partage des autres apps que si cela sert.
        app.packageManager.setComponentEnabledSetting(
            ComponentName(app.packageName, RECEIVER),
            if (writer == ReportWriter.APP) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
    }

    /** Le service en ligne [connection] écrira le rapport. */
    fun setWriter(connection: Connection) {
        app.connections.choose(connection.id)
        setWriter(ReportWriter.ONLINE)
    }

    /** Efface une connexion et sa clé. Si elle écrivait le rapport, plus personne ne l'écrit : aucune autre ne prend sa place. */
    fun delete(connection: Connection) {
        if (writer.value == ReportWriter.ONLINE && app.connections.chosen.value == connection.id) setWriter(ReportWriter.NOBODY)
        app.connections.delete(connection.id)
    }

    /** L'année et l'empreinte du dernier texte confié : la réponse parle de cette année, et n'est pas ce texte. */
    fun markAsked(year: Int, text: String, keys: List<String> = emptyList()) = preferences.edit {
        putInt(ASKED, year)
        putString(ASKED_KEYS + year, keys.joinToString("\n"))
        putInt(ASKED_TEXT, text.hashCode())
    }

    /** Un rapport arrivé pour [year], pas encore gardé, tel que l'IA l'a écrit. [keys] : voir `StoryRequest.keys`. */
    data class Answer(val year: Int, val text: String, val author: ReportAuthor, val keys: List<String>? = null)

    /** Ce que désignaient les numéros du dernier texte confié pour [year]. */
    fun askedKeys(year: Int): List<String>? = preferences.getString(ASKED_KEYS + year, null)?.takeIf { it.isNotEmpty() }?.split('\n')

    private val arrived = MutableStateFlow(waiting())

    /**
     * Rapports partagés par une autre app ou finis par une IA, à relire : rien n'est enregistré sans la personne. Un par année,
     * gardés ici jusqu'à sa décision, même si Android ferme l'app, et non par l'écran : il peut en exister deux à la fois, le
     * temps d'une ouverture.
     */
    val incoming: StateFlow<Map<Int, Answer>> = arrived.asStateFlow()

    private fun waiting(): Map<Int, Answer> = preferences.all.keys.filter { it.startsWith(ARRIVED) }.mapNotNull { key ->
        val year = key.removePrefix(ARRIVED).toIntOrNull() ?: return@mapNotNull null
        val (author, text) = preferences.getString(key, null)?.split('\n', limit = 2)?.takeIf { it.size == 2 } ?: return@mapNotNull null
        ReportAuthor.entries.find { it.name == author }?.let { Answer(year, text, it, preferences.getString(ANSWER_KEYS + year, null)?.split('\n')) }
    }.associateBy { it.year }

    /** L'année à ouvrir, ou nul si ce texte n'était pas attendu : n'importe quelle app peut en envoyer un. */
    fun receive(text: String?): Int? {
        if (writer.value != ReportWriter.APP || text.isNullOrBlank()) return null
        val year = preferences.getInt(ASKED, app.today().year)
        // Le texte confié, renvoyé tel quel : l'écran s'ouvre, sans le prendre pour une réponse.
        accept(year, text, ReportAuthor.APP, askedKeys(year)) { it.hashCode() == preferences.getInt(ASKED_TEXT, 0) }
        return year
    }

    /** Le même chemin pour toutes les IA : contrôlée, puis à relire. Rend la raison d'un refus, ou nul. */
    fun accept(year: Int, text: String?, author: ReportAuthor, keys: List<String>? = null, isOrder: (String) -> Boolean = { false }): AiFailure? = when (val checked = AnswerCheck.check(text, isOrder)) {
        is AnswerCheck.Checked.Refused -> checked.why
        is AnswerCheck.Checked.Fine -> {
            offer(Answer(year, checked.text, author, keys?.takeIf { it.isNotEmpty() }))
            null
        }
    }

    internal fun offer(answer: Answer) {
        preferences.edit {
            putString(ARRIVED + answer.year, answer.author.name + "\n" + answer.text)
            putString(ANSWER_KEYS + answer.year, answer.keys?.joinToString("\n"))
        }
        arrived.update { it + (answer.year to answer) }
    }

    /** [seen] : la réponse que la personne a eue sous les yeux. Une autre, arrivée depuis, attend encore. */
    fun forgetIncoming(seen: Answer) {
        if (arrived.value[seen.year] != seen) return
        preferences.edit {
            remove(ARRIVED + seen.year)
            remove(ANSWER_KEYS + seen.year)
        }
        arrived.update { it - seen.year }
    }

    companion object {
        private const val WRITER = "writer"
        private const val ASKED = "asked"
        private const val ASKED_TEXT = "asked_text"
        private const val ASKED_KEYS = "asked_keys_"
        private const val ARRIVED = "arrived_"
        private const val ANSWER_KEYS = "answer_keys_"
        const val RECEIVER = "fr.timothesandt.pixelyear.ReceiveReport"
    }
}
