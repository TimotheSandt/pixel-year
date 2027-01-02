package fr.timothesandt.pixelyear.report

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.ReportPart
import fr.timothesandt.pixelyear.data.Writing
import fr.timothesandt.pixelyear.data.RecapEntity
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.story.StoryFormat
import fr.timothesandt.pixelyear.story.StoryRequest
import fr.timothesandt.pixelyear.story.StoryTopics
import fr.timothesandt.pixelyear.story.tell
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * De quoi reconnaître un texte retiré : par sa place, et par ses mots avec sa date. Un import peut donner un autre numéro à un
 * moment ; un seul des deux suffit, car envoyer par erreur un texte retiré serait pire que d'en oublier un.
 */
private val Writing.marks: List<String> get() = listOf(id, "$from ${text.hashCode()}")

fun Writing.isRemoved(without: Set<String>): Boolean = marks.any { it in without }

/** La portée de ces sujets, telle qu'un récap gardé la nomme. */
val StoryTopics.scopeKey: String get() = scope.key

/** Une période en cours et la même, finie, sont deux récaps à demander. */
val StoryTopics.period: String get() = if (recap.ongoing) "$scopeKey en cours" else scopeKey

/** Qui écrit le rapport d'une année. Le récap calculé par l'app, lui, est toujours là. */
enum class ReportWriter { NOBODY, PHONE, APP, ONLINE }

/**
 * Les rapports écrits par une IA. Avec « mon app d'IA », Pixel Year n'envoie rien : elle prépare un texte, la personne le
 * partage avec l'app de son choix, puis en rapporte la réponse.
 */
class Reports(private val app: PixelYearApplication) {
    private val preferences = app.getSharedPreferences("reports", Context.MODE_PRIVATE)
    private val chosen = MutableStateFlow(ReportWriter.entries.find { it.name == preferences.getString(WRITER, null) } ?: ReportWriter.NOBODY)

    /** L'IA choisie, autorisée ou non : on la retrouve en rallumant. Personne si aucune ne l'a jamais été. */
    val picked: StateFlow<ReportWriter> = chosen.asStateFlow()

    /** L'interrupteur. Avant lui, choisir une IA valait autorisation, sauf en ligne : rien ne partait alors sans relecture. */
    private var isOn = preferences.getBoolean(ALLOWED, chosen.value == ReportWriter.PHONE || chosen.value == ReportWriter.APP)
    private val sentParts = MutableStateFlow(preferences.getStringSet(PARTS, null)?.mapNotNull { name -> ReportPart.entries.find { it.name == name } }?.toSet() ?: ReportPart.DEFAULT)
    private val current = MutableStateFlow(effective())

    /**
     * Qui écrit, ou personne tant que l'IA n'est pas autorisée : rien ne lui est alors demandé, par aucun chemin. Coupé au départ.
     * Hors de l'export : un import ou un autre téléphone repart coupé.
     */
    val writer: StateFlow<ReportWriter> = current.asStateFlow()

    init {
        // Un service changé, effacé ou déplacé n'est plus celui que la personne a autorisé.
        app.connections.onChange = ::review
    }

    private fun effective(): ReportWriter = chosen.value.takeIf { isOn && (it != ReportWriter.ONLINE || isConsented()) } ?: ReportWriter.NOBODY

    /**
     * L'accord d'envoyer sans relecture, donné pour un service, son serveur et des sortes de contenu. Ajouter une sorte ou changer
     * de service le demande à nouveau ; changer de modèle, non.
     */
    fun isConsented(): Boolean {
        val (id, server, parts) = preferences.getString(CONSENT, null)?.split('\n')?.takeIf { it.size == 3 } ?: return false
        val connection = app.connections.find(app.connections.chosen.value) ?: return false
        return connection.id == id && connection.target.server == server && parts.split(',').toSet().containsAll(sentParts.value.map { it.name })
    }

    /** « Autoriser l'envoi automatique », pour le service choisi et ce qui est coché. */
    fun consent() {
        val connection = app.connections.find(app.connections.chosen.value) ?: return
        preferences.edit(commit = true) { putString(CONSENT, listOf(connection.id, connection.target.server, sentParts.value.joinToString(",") { it.name }).joinToString("\n")) }
        turn(true)
    }

    /** Choisir une IA l'autorise, sauf en ligne : il faut alors [consent]. Personne : oublier ce choix. */
    fun setWriter(writer: ReportWriter) {
        preferences.edit { putString(WRITER, writer.name) }
        chosen.value = writer
        turn(writer != ReportWriter.NOBODY)
    }

    /** Depuis quel jour l'IA est autorisée : ce qui était déjà fini ne se fait qu'à la demande. */
    fun allowedSince(today: LocalDate): LocalDate = preferences.getString(SINCE, null)?.let(LocalDate::parse)?.takeIf { it <= today }
        ?: today.also { preferences.edit { putString(SINCE, it.toString()) } }

    /** L'IA du téléphone n'a été essayée que sur une année. */
    fun canWrite(about: RecapScope, writer: ReportWriter = this.writer.value): Boolean = writer != ReportWriter.NOBODY && (writer != ReportWriter.PHONE || about is RecapScope.Year)

    /** L'interrupteur des réglages. Le couper arrête aussi une demande en cours. */
    fun turn(on: Boolean) {
        val wasOn = isOn
        isOn = on && chosen.value != ReportWriter.NOBODY
        preferences.edit(commit = true) {
            putBoolean(ALLOWED, isOn)
            if (!wasOn || !isOn) putString(SINCE, app.today().toString())
        }
        review()
    }

    private fun review() {
        val writer = effective()
        // Un accord perdu ne revient pas seul en remettant l'ancien réglage.
        if (isOn && writer == ReportWriter.NOBODY) {
            isOn = false
            preferences.edit(commit = true) { putBoolean(ALLOWED, false) }
        }
        // L'accord ne vaut que tant que ce service écrit : le reprendre plus tard remontre ce qui partirait.
        if (writer != ReportWriter.ONLINE) preferences.edit(commit = true) { remove(CONSENT) }
        val before = current.value
        current.value = writer
        // Celle qui écrivait ne le doit plus : rien d'autre ne doit lui partir, pas même la correction prévue.
        if (before == ReportWriter.ONLINE && writer != before) app.onlineWriter.cancel()
        if (before == ReportWriter.PHONE && writer != before) app.phoneWriter.cancel()
        // « Pixel Year » n'apparaît dans le partage des autres apps que si cela sert.
        app.packageManager.setComponentEnabledSetting(
            ComponentName(app.packageName, RECEIVER),
            if (writer == ReportWriter.APP) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
    }

    /** Choisit le service en ligne [connection]. Il n'écrira qu'une fois autorisé. */
    fun setWriter(connection: Connection) {
        app.connections.choose(connection.id)
        setWriter(ReportWriter.ONLINE)
    }

    /** Efface une connexion et sa clé. Si elle écrivait le rapport, plus personne ne l'écrit : aucune autre ne prend sa place. */
    fun delete(connection: Connection) {
        if (chosen.value == ReportWriter.ONLINE && app.connections.chosen.value == connection.id) setWriter(ReportWriter.NOBODY)
        app.connections.delete(connection.id)
    }

    /** Ce que la personne accepte de confier : son dernier choix, gardé. */
    val parts: StateFlow<Set<ReportPart>> = sentParts.asStateFlow()

    fun setParts(parts: Set<ReportPart>) {
        preferences.edit { putStringSet(PARTS, parts.map { it.name }.toSet()) }
        sentParts.value = parts
        review()
    }

    private val removed = MutableStateFlow(preferences.getStringSet(REMOVED, null).orEmpty().toSet())

    /** Les textes qu'elle a retirés un par un. Ils le restent la fois suivante. */
    val without: StateFlow<Set<String>> = removed.asStateFlow()

    fun setSent(writings: List<Writing>, sent: Boolean) {
        val marks = writings.flatMap { it.marks }.toSet()
        val now = if (sent) removed.value - marks else removed.value + marks
        preferences.edit { putStringSet(REMOVED, now) }
        removed.value = now
    }

    /** L'année et l'empreinte du dernier texte confié : la réponse parle de cette année, et n'est pas ce texte. */
    fun markAsked(scope: String, text: String, keys: List<String> = emptyList(), print: Int? = null) = preferences.edit {
        putString(ASKED, scope)
        putString(ASKED_KEYS + scope, keys.joinToString("\n"))
        putInt(ASKED_TEXT, text.hashCode())
        remove(CORRECTED + scope)
        if (print != null) putInt(ASKED_PRINT + scope, print)
    }

    /** Un rapport arrivé pour [scope], pas encore gardé, tel que l'IA l'a écrit. [keys] : voir `StoryRequest.keys`. */
    data class Answer(val scope: String, val text: String, val author: ReportAuthor, val keys: List<String>? = null)

    /** Ce que désignaient les numéros du dernier texte confié pour [scope]. */
    fun askedKeys(scope: String): List<String>? = preferences.getString(ASKED_KEYS + scope, null)?.takeIf { it.isNotEmpty() }?.split('\n')

    private val arrived = MutableStateFlow(waiting())

    /**
     * Rapports partagés par une autre app ou finis par une IA, à relire : rien n'est enregistré sans la personne. Un par année,
     * gardés ici jusqu'à sa décision, même si Android ferme l'app, et non par l'écran : il peut en exister deux à la fois, le
     * temps d'une ouverture.
     */
    val incoming: StateFlow<Map<String, Answer>> = arrived.asStateFlow()

    private fun waiting(): Map<String, Answer> = preferences.all.keys.filter { it.startsWith(ARRIVED) }.mapNotNull { key ->
        val scope = key.removePrefix(ARRIVED)
        val (author, text) = preferences.getString(key, null)?.split('\n', limit = 2)?.takeIf { it.size == 2 } ?: return@mapNotNull null
        ReportAuthor.entries.find { it.name == author }?.let { Answer(scope, text, it, preferences.getString(ANSWER_KEYS + scope, null)?.split('\n')) }
    }.associateBy { it.scope }

    /** L'année à ouvrir, ou nul si ce texte n'était pas attendu : n'importe quelle app peut en envoyer un. */
    fun receive(text: String?): String? {
        if (writer.value != ReportWriter.APP || text.isNullOrBlank()) return null
        val scope = preferences.getString(ASKED, null) ?: preferences.getInt(ASKED_BEFORE, app.today().year).toString()
        // Le texte confié, renvoyé tel quel : l'écran s'ouvre, sans le prendre pour une réponse.
        accept(scope, text, ReportAuthor.APP, askedKeys(scope)) { it.hashCode() == preferences.getInt(ASKED_TEXT, 0) }
        return scope
    }

    /** Le même chemin pour toutes les IA : contrôlée, puis à relire. Rend la raison d'un refus, ou nul. */
    fun accept(scope: String, text: String?, author: ReportAuthor, keys: List<String>? = null, isOrder: (String) -> Boolean = { false }): AiFailure? = when (val checked = AnswerCheck.check(text, isOrder)) {
        is AnswerCheck.Checked.Refused -> checked.why
        is AnswerCheck.Checked.Fine -> {
            offer(Answer(scope, checked.text, author, keys?.takeIf { it.isNotEmpty() }))
            null
        }
    }

    internal fun offer(answer: Answer) {
        preferences.edit {
            putString(ARRIVED + answer.scope, answer.author.name + "\n" + answer.text)
            putString(ANSWER_KEYS + answer.scope, answer.keys?.joinToString("\n"))
        }
        arrived.update { it + (answer.scope to answer) }
    }

    /** [EMPTY] : rien de ce qui est coché n'a de contenu. [REFUSED] : une demande ou une réponse est déjà là, ou ce n'est pas le moment. */
    enum class Asked { STARTED, EMPTY, REFUSED }

    /**
     * Demande un récap à l'IA autorisée. [alone] : sans geste de la personne. Une seule fois par période, retenue avant le départ :
     * ni une panne, ni une fermeture au milieu n'en font partir une seconde. Une réponse déjà payée qui attend en tient lieu.
     */
    fun ask(topics: StoryTopics, alone: Boolean): Asked = synchronized(turn) { askNow(topics, alone) }

    /** L'écran et la fin d'un mois peuvent demander en même temps : une seule à la fois est prise, l'autre le sait. */
    private val turn = Any()

    private fun askNow(topics: StoryTopics, alone: Boolean): Asked {
        val scope = topics.scopeKey
        if (!topics.isEnough || isIncomplete(topics) || !canWrite(topics.scope) || isWriting || scope in arrived.value) return Asked.REFUSED
        if (alone && (isTried(topics) || scope in app.onlineWriter.interrupted.value)) return Asked.REFUSED
        val (ai, order) = when (writer.value) {
            ReportWriter.PHONE -> if (app.phoneWriter.isReady) app.phoneWriter to RecapOrder(topics, text = null) else return Asked.REFUSED
            ReportWriter.ONLINE -> {
                val connection = app.connections.find(app.connections.chosen.value)?.takeIf { it.isReady } ?: return Asked.REFUSED
                app.onlineWriter.ai(connection) to (orderOf(topics, StoryFormat.JSON) ?: return Asked.EMPTY)
            }
            // Le partage se fait à la main.
            ReportWriter.APP, ReportWriter.NOBODY -> return Asked.REFUSED
        }
        app.onlineWriter.forgetInterrupted(scope)
        preferences.edit(commit = true) {
            putBoolean(TRIED + topics.period, true)
            // Demander à nouveau, c'est accepter de remplacer ce qui est gardé, corrections comprises.
            remove(CORRECTED + scope)
            putInt(ASKED_PRINT + scope, topics.recap.fingerprint)
            // Effacé à la réponse. S'il reste, l'app a été fermée avant.
            putString(FAILED + scope, AiFailure.BROKEN.name.takeIf { ai.author == ReportAuthor.PHONE })
        }
        ai.write(order)
        return Asked.STARTED
    }

    /** Les villes doivent partir, et ne sont pas encore lues : dans un instant. */
    fun isIncomplete(topics: StoryTopics): Boolean = topics.recap.partial && ReportPart.CITIES in parts.value && writer.value == ReportWriter.ONLINE

    private val isWriting: Boolean get() = app.phoneWriter.state.value is AiState.Writing || app.onlineWriter.state.value is AiState.Writing

    /** Pourquoi le dernier essai n'a rien donné, même après une fermeture. Nul : rien à dire. */
    fun lastFailure(scope: String): AiFailed? {
        val (why, service) = preferences.getString(FAILED + scope, null)?.split('\n').orEmpty().let { it.getOrNull(0) to it.getOrElse(1) { "" } }
        return AiFailure.entries.find { it.name == why }?.let { AiFailed(it, service = service) }
    }

    internal fun remember(scope: String, failed: AiFailed?) = preferences.edit { putString(FAILED + scope, failed?.let { it.why.name + "\n" + it.service }) }

    /** La personne a corrigé le récap gardé : une réponse demandée avant ne le remplacera pas sans elle. */
    fun markCorrected(scope: String) = preferences.edit { putBoolean(CORRECTED + scope, true) }

    /** L'app a-t-elle déjà demandé ce récap ? Si oui, elle attend un geste. */
    fun isTried(topics: StoryTopics): Boolean = preferences.getBoolean(TRIED + topics.period, false)

    /** Quels textes partent pour « depuis le début », où toutes les années font un long texte. */
    enum class AllTexts { ALL, MARKED, NONE }

    /** Le dernier choix, gardé : « Mettre à jour » ne doit pas envoyer plus que ce qui avait été choisi. */
    var allTexts: AllTexts
        get() = preferences.getString(ALL_TEXTS, null)?.let(AllTexts::valueOf) ?: AllTexts.ALL
        set(chosen) = preferences.edit(commit = true) { putString(ALL_TEXTS, chosen.name) }

    /** Ce qui part, avec les parts et les textes que la personne a laissés. Nul s'il n'y a rien. */
    fun orderOf(topics: StoryTopics, format: StoryFormat, texts: AllTexts = allTexts): RecapOrder? {
        val besides = when (texts.takeIf { topics.scope == RecapScope.All } ?: AllTexts.ALL) {
            AllTexts.ALL -> emptySet()
            AllTexts.MARKED -> topics.ordinary.toSet()
            AllTexts.NONE -> topics.recap.writings.map { it.id }.toSet()
        }
        val gone = topics.recap.writings.filter { it.isRemoved(without.value) }.map { it.id }.toSet() + besides
        return StoryRequest.of(topics, parts.value, format, gone)?.let { RecapOrder(topics, it, StoryRequest.keys(topics, parts.value, gone)) }
    }

    /** Ce que l'app a retiré de la dernière réponse gardée, par année. */
    private val withdrawn = MutableStateFlow<Map<String, Int>>(emptyMap())
    val removedPassages: StateFlow<Map<String, Int>> = withdrawn.asStateFlow()

    enum class Settled { KEPT, USELESS, WAITS }

    /**
     * Contrôle [answer] et la garde si elle peut devenir des stories : elle se joue alors tout de suite, et remplace le récap
     * d'avant. Inutilisable : rien n'est touché. Elle attend si la personne a corrigé l'ancien depuis la demande, sauf si elle la
     * prend ([taken]). Va jusqu'au bout même si l'écran s'en va.
     */
    suspend fun settle(answer: Answer, topics: StoryTopics, taken: Boolean = false): Settled = withContext(NonCancellable + Dispatchers.Default) {
        val told = topics.tell(answer.text, trusted = answer.author == ReportAuthor.PHONE, keys = answer.keys)
        val text = told.text?.takeIf { told.unusable == null && it.length <= RecapEntity.LONGEST } ?: return@withContext Settled.USELESS
        if (!taken && preferences.getBoolean(CORRECTED + answer.scope, false)) return@withContext Settled.WAITS
        app.database.reportDao().put(RecapEntity(answer.scope, text, answer.author, app.today()))
        preferences.edit {
            // Les journées telles que l'IA les a lues, pas telles qu'elles sont à l'arrivée.
            putInt(MADE + answer.scope, preferences.getInt(ASKED_PRINT + answer.scope, topics.recap.fingerprint))
            remove(CORRECTED + answer.scope)
            remove(FAILED + answer.scope)
        }
        withdrawn.update { it + (answer.scope to told.refused.size) }
        forgetIncoming(answer)
        Settled.KEPT
    }

    /** Les journées ont-elles changé depuis le récap gardé ? Faux si on ne sait pas de quand il date : ancien, ou importé. */
    fun isOutdated(topics: StoryTopics): Boolean = topics.scopeKey.let { preferences.contains(MADE + it) && preferences.getInt(MADE + it, 0) != topics.recap.fingerprint }

    /** L'effacer n'est pas en demander un autre : même un récap importé, ou d'une ancienne version, ne se refait pas seul. */
    suspend fun deleteKept(topics: StoryTopics) {
        val scope = topics.scopeKey
        preferences.edit(commit = true) {
            putBoolean(TRIED + topics.period, true)
            listOf(MADE, CORRECTED, FAILED).forEach { remove(it + scope) }
        }
        app.database.reportDao().delete(scope)
    }

    /** [seen] : la réponse que la personne a eue sous les yeux. Une autre, arrivée depuis, attend encore. */
    fun forgetIncoming(seen: Answer) {
        if (arrived.value[seen.scope] != seen) return
        preferences.edit {
            remove(ARRIVED + seen.scope)
            remove(ANSWER_KEYS + seen.scope)
        }
        arrived.update { it - seen.scope }
    }

    companion object {
        private const val WRITER = "writer"
        private const val ALLOWED = "allowed"
        private const val CONSENT = "consent"
        private const val SINCE = "allowed_since"
        private const val ALL_TEXTS = "all_texts"
        private const val TRIED = "tried_"
        private const val MADE = "made_"
        private const val ASKED_PRINT = "asked_print_"
        private const val CORRECTED = "corrected_"
        private const val FAILED = "failed_"
        private const val PARTS = "parts"
        private const val REMOVED = "without"
        private const val ASKED = "asked_scope"

        /** Une année, avant les récaps de mois. */
        private const val ASKED_BEFORE = "asked"
        private const val ASKED_TEXT = "asked_text"
        private const val ASKED_KEYS = "asked_keys_"
        private const val ARRIVED = "arrived_"
        private const val ANSWER_KEYS = "answer_keys_"
        const val RECEIVER = "fr.timothesandt.pixelyear.ReceiveReport"
    }
}
