package fr.timothesandt.pixelyear.online

import android.content.Context
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.report.AiFailed
import fr.timothesandt.pixelyear.report.AiFailure
import fr.timothesandt.pixelyear.report.AiState
import fr.timothesandt.pixelyear.report.RecapAi
import fr.timothesandt.pixelyear.report.RecapOrder
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.report.period
import fr.timothesandt.pixelyear.report.scopeKey
import fr.timothesandt.pixelyear.story.StoryRequest
import fr.timothesandt.pixelyear.story.StoryTopics
import fr.timothesandt.pixelyear.story.tell
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Les services en ligne, avec la clé de la personne. Trois demandes seulement, chacune née d'un toucher : écrire le rapport
 * ([ai]), [test] et [readModels]. Une seule peut en entraîner une autre, et l'écran le dit et le compte avant : un récap dont
 * rien ne peut servir est redemandé une fois. Jamais de passage à un autre service.
 */
class OnlineWriter(private val app: PixelYearApplication) {
    internal val gateway = Gateway()

    /** Remplacé dans les tests, pour annuler avant le départ. */
    internal var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val works = mutableMapOf<String, Job>()

    @Volatile
    private var call = Gateway.Call()
    private val current = MutableStateFlow<AiState>(AiState.Idle())
    val state: StateFlow<AiState> = current.asStateFlow()

    /** [connection], telle que l'écran la montre : la changer ensuite ne change pas où part un texte déjà lu. */
    fun ai(connection: Connection): RecapAi = object : RecapAi {
        override val author = ReportAuthor.API
        override val state = this@OnlineWriter.state
        override fun write(order: RecapOrder) {
            if (app.reports.writer.value != ReportWriter.NOBODY) order.text?.let { send(order.topics.scopeKey, it, connection, order.topics, order.keys) }
        }
        override fun cancel() = this@OnlineWriter.cancel()
    }

    /** Une seule demande de chaque sorte à la fois. Retenue avant de commencer : annuler tout de suite marche aussi. */
    private fun once(work: String, before: () -> Unit, after: () -> Unit = {}, action: suspend CoroutineScope.() -> Unit): Job = synchronized(works) {
        val running = works[work]?.takeIf { !it.isCompleted }
        // Un envoi dont le résultat est déjà là ne fait que ranger ses traces : le suivant l'attend, sans être pris pour lui.
        if (running != null && (work != SEND || current.value is AiState.Writing)) running else run {
            before()
            scope.launch(start = CoroutineStart.LAZY) {
                if (running?.isCancelled == false) running.join()
                action()
            }.also { job ->
                works[work] = job
                job.invokeOnCompletion { synchronized(works) { if (works[work] === job) after() } }
                job.start()
            }
        }
    }

    /** Les modèles qui ont refusé la forme imposée : elle ne leur est plus envoyée. */
    private val plain = app.getSharedPreferences("online_schema", Context.MODE_PRIVATE)
    private val Connection.plainKey get() = "$id $address $model"
    internal fun schemaFor(connection: Connection): String? = StoryRequest.SCHEMA.takeIf { connection.provider.schema && !plain.getBoolean(connection.plainKey, false) }

    /**
     * Envoie [text], tel que l'écran vient de le montrer. Avec [topics], la réponse doit pouvoir devenir des stories : sinon une
     * seconde demande, et pas une troisième. Une phrase refusée n'en vaut pas une, ni une erreur, un refus ou une réponse coupée.
     */
    internal fun send(scope: String, text: String, connection: Connection, topics: StoryTopics? = null, keys: List<String> = emptyList()): Job = once(
        SEND,
        before = {
            call = Gateway.Call()
            current.value = AiState.Writing(scope, service = connection.service)
        },
        // Annulé avant d'avoir commencé : rien d'autre ne le dirait.
        after = {
            current.update { if (it is AiState.Writing) AiState.Idle() else it }
            // Annulé avant d'avoir commencé, il n'a pas rangé la trace que le précédent lui laissait.
            sending.edit { remove("$year") }
        },
    ) {
        var logged: String? = null
        var left = false
        var spent: Spent? = null
        try {
            logged = app.sentLog.begin(app.now(), connection, topics?.period ?: scope, text)
            if (logged == null) {
                current.value = AiState.Idle(AiFailed(AiFailure.NO_TRACE, connection = connection.id, service = connection.service), scope)
                return@once
            }
            val schema = if (topics == null) null else schemaFor(connection)
            // La trace couvre les deux demandes : elle ne s'efface qu'à la fin.
            val trace = {
                sending.edit(commit = true) { putString(scope, connection.service) }
                left = true
            }
            var answer = ask(connection, listOf(text), OnlineFormat.MOST_TOKENS, call, schema, trace)
            if ((answer as? OnlineAnswer.Failed)?.why in NEVER_SENT) left = false
            ensureActive()
            if ((answer as? OnlineAnswer.Failed)?.why == AiFailure.NO_SCHEMA) plain.edit { putBoolean(connection.plainKey, true) }
            // Certains serveurs, dont Ollama, coupent sans le dire ce qui dépasse la mémoire du modèle. Seul leur compte le montre.
            spent = answer.usage?.let { it.spent(connection.price).copy(unread = it.read in 1 until text.length / MOST_LETTERS_PER_TOKEN) }
            val again = topics?.let { correction(text, answer, it, keys) }
            if (again != null && app.sentLog.add(logged, again)) {
                current.value = AiState.Writing(scope, service = connection.service, correcting = true)
                // Une forme que le service n'a pas su tenir ne se redemande pas.
                answer = ask(connection, again, OnlineFormat.MOST_TOKENS, call, schema.takeIf { again.size > 1 }, trace)
                ensureActive()
                val second = answer.usage?.spent(connection.price)
                // Jamais partie, elle n'a rien pu coûter. Partie sans compte, elle manque au total.
                val sent = (answer as? OnlineAnswer.Failed)?.why !in NEVER_SENT
                spent = if (second == null && sent || spent == null) (spent ?: second)?.copy(partial = true) else spent.plus(second)
                if (correction(text, answer, topics, keys) != null) answer = OnlineAnswer.Failed(AiFailure.UNUSABLE)
            } else if (again != null) {
                answer = OnlineAnswer.Failed(AiFailure.UNUSABLE)
            }
            val result = when (answer) {
                is OnlineAnswer.Failed -> AiState.Idle(AiFailed(answer.why, answer.status, connection.id, spent, connection.service), scope)
                is OnlineAnswer.Text -> {
                    val refused = app.reports.accept(scope, answer.text, ReportAuthor.API, keys) { it.trim() == text.trim() }
                    AiState.Idle(refused?.let { AiFailed(it, connection = connection.id, spent = spent, service = connection.service) }, scope, spent)
                }
            }
            app.reports.remember(scope, result.failure)
            current.value = result
        } catch (e: CancellationException) {
            if (isLast()) current.value = AiState.Idle()
            throw e
        } finally {
            // Sauf si la suivante est pour le même récap : cette trace est alors la sienne.
            if (isLast() || (current.value as? AiState.Writing)?.scope != scope) sending.edit { remove(scope) }
            logged?.let { if (left) app.sentLog.finish(it, spent) else app.sentLog.forget(it) }
        }
    }

    /** Une demande annulée peut finir après que la suivante a commencé : elle ne doit toucher ni à son état, ni à sa trace. */
    private suspend fun isLast(): Boolean = currentCoroutineContext()[Job].let { job -> synchronized(works) { works[SEND] === job } }

    /** La conversation à renvoyer, ou nul si cette réponse peut servir ou ne peut pas être corrigée. */
    private fun correction(text: String, answer: OnlineAnswer, topics: StoryTopics, keys: List<String>): List<String>? = when (answer) {
        is OnlineAnswer.Failed -> if (answer.why == AiFailure.UNUSABLE) listOf(text) else null
        is OnlineAnswer.Text -> if (answer.text.trim() == text.trim()) {
            null
        } else {
            topics.tell(answer.text, keys = keys).takeIf { it.unusable != null }?.let { listOf(text, answer.text, StoryRequest.correction(it)) }
        }
    }

    /** L'échec a été lu. */
    fun forgetFailure() = current.update { if (it is AiState.Idle) AiState.Idle() else it }

    /** L'année de chaque envoi en cours, et le nom du service. Rien du texte. */
    private val sending = app.getSharedPreferences("sending", Context.MODE_PRIVATE)
    private val cutShort = MutableStateFlow(sending.all.mapValues { it.value.toString() })

    /** Les années dont l'envoi a été coupé par la fermeture de l'app : le service a pu compter une réponse jamais arrivée. */
    val interrupted: StateFlow<Map<String, String>> = cutShort.asStateFlow()

    fun forgetInterrupted(scope: String) {
        sending.edit { remove(scope) }
        cutShort.update { it - scope }
    }

    fun cancel() {
        synchronized(works) { works[SEND] }?.cancel()
        call.cancel()
        // Une connexion en train de s'ouvrir peut mettre longtemps à s'arrêter : l'écran n'a pas à l'attendre.
        current.update { if (it is AiState.Writing) AiState.Idle() else it }
    }

    sealed interface Test {
        data object Running : Test

        /** [connection] : telle qu'elle était. Une autre clé ou un autre modèle demande un autre essai. */
        data class Worked(val connection: Connection, val spent: Spent?) : Test
        data class Failed(val connection: Connection, val failed: AiFailed) : Test
    }

    private val tested = MutableStateFlow<Map<String, Test>>(emptyMap())
    val tests: StateFlow<Map<String, Test>> = tested.asStateFlow()

    /** Une petite demande, sans rien du journal. Coupée avant la fin ou non, une réponse dit que la clé et le modèle vont. */
    fun test(connection: Connection): Job = once("test " + connection.id, { tested.update { it + (connection.id to Test.Running) } }) {
        val answer = ask(connection, listOf(OnlineFormat.TEST_TEXT), OnlineFormat.TEST_TOKENS)
        val result = when (answer) {
            is OnlineAnswer.Text -> Test.Worked(connection, answer.usage?.spent(connection.price))
            is OnlineAnswer.Failed -> if (answer.why == AiFailure.CUT) Test.Worked(connection, answer.usage?.spent(connection.price)) else Test.Failed(connection, answer.by(connection))
        }
        tested.update { it + (connection.id to result) }
    }

    /** Une nouvelle clé demande un nouvel essai. */
    fun forgetTest(id: String) = tested.update { it - id }

    /** [list] : la dernière lue, même si la suivante a échoué. */
    data class Models(val list: ModelList? = null, val reading: Boolean = false, val failed: AiFailed? = null)

    private val listed = MutableStateFlow<Map<String, Models>>(emptyMap())
    val models: StateFlow<Map<String, Models>> = listed.asStateFlow()

    /** Quand la personne ouvre le choix d'un modèle. Une liste de moins de six heures suffit, sauf si [again]. */
    fun readModels(connection: Connection, again: Boolean = false): Job = once(
        "models " + connection.id,
        { listed.update { it + (connection.id to (it[connection.id] ?: Models()).copy(reading = true, failed = null)) } },
    ) {
        val kept = ModelLists.read(app, connection.id)
        val result = if (!connection.canList || (!again && kept?.isFresh(app.now()) == true)) Models(kept) else list(connection, kept)
        listed.update { it + (connection.id to result) }
    }

    private fun list(connection: Connection, kept: ModelList?): Models {
        fun failed(why: AiFailure, status: Int? = null) = Models(kept, failed = AiFailed(why, status, connection.id, service = connection.service))
        val key = when (val found = keyOf(connection)) {
            is Key.Missing -> return failed(found.why)
            is Key.Found -> found.key
        }
        val target = connection.target
        val models = mutableListOf<ListedModel>()
        var after: String? = null
        repeat(MOST_PAGES) {
            val page = attempt({ why -> return failed(why) }) { gateway.get(target.listUrl(after), OnlineFormat.headers(target, key, sends = false)) }
            if (page.status !in 200..299) return failed(OnlineFormat.listFailure(page.status, page.body), page.status)
            val read = OnlineFormat.models(target, page.body) ?: return failed(AiFailure.NO_LIST, page.status)
            models += read.models
            after = read.next.takeIf { connection.provider.format == WireFormat.CLAUDE } ?: return keep(connection, models)
        }
        return keep(connection, models)
    }

    private fun keep(connection: Connection, models: List<ListedModel>): Models {
        val list = ModelList(models.distinctBy { it.id }, app.now())
        // Effacée ou changée d'adresse pendant la lecture : cette liste n'est plus la sienne.
        if (app.connections.find(connection.id)?.address == connection.address) ModelLists.write(app, connection.id, list)
        return Models(list)
    }

    private sealed interface Key {
        data class Found(val key: String?) : Key
        data class Missing(val why: AiFailure) : Key
    }

    private fun keyOf(connection: Connection): Key {
        val key = try {
            app.connections.vault.read(connection.id, connection.target.server)
        } catch (_: KeyVaultException) {
            return Key.Missing(AiFailure.VAULT)
        }
        // Gardée à l'écran mais plus lisible : rien ne part sans elle, même si le service pourrait s'en passer.
        if (key == null && (connection.provider.needsKey || connection.keyEnding != null)) {
            app.connections.refresh()
            return Key.Missing(AiFailure.NO_KEY)
        }
        return Key.Found(key)
    }

    /** [onSend] : juste avant que le texte parte. */
    private suspend fun ask(
        connection: Connection,
        turns: List<String>,
        most: Int,
        call: Gateway.Call = Gateway.Call(),
        schema: String? = null,
        onSend: () -> Unit = {},
    ): OnlineAnswer {
        val key = when (val found = keyOf(connection)) {
            is Key.Missing -> return OnlineAnswer.Failed(found.why)
            is Key.Found -> found.key
        }
        // Déchiffrer prend un moment : annulé pendant ce temps, rien ne part.
        currentCoroutineContext().ensureActive()
        onSend()
        val target = connection.target
        val reply = attempt({ why -> return OnlineAnswer.Failed(why) }) { gateway.post(target.url, OnlineFormat.headers(target, key), OnlineFormat.body(target, turns, most, schema), call) }
        return OnlineFormat.read(target, reply.status, reply.body, schema != null)
    }

    private inline fun attempt(onFailure: (AiFailure) -> Nothing, exchange: () -> Gateway.Reply): Gateway.Reply = try {
        exchange()
    } catch (_: SocketTimeoutException) {
        onFailure(AiFailure.TIMEOUT)
    } catch (_: SSLHandshakeException) {
        // Avant le premier octet : rien n'est parti.
        onFailure(AiFailure.NOT_SECURE)
    } catch (_: SSLPeerUnverifiedException) {
        onFailure(AiFailure.NOT_SECURE)
    } catch (_: UnknownHostException) {
        onFailure(AiFailure.NO_NETWORK)
    } catch (_: ConnectException) {
        onFailure(AiFailure.NO_NETWORK)
    } catch (_: IOException) {
        // Coupé en route : impossible de savoir si le service a tout reçu.
        onFailure(AiFailure.INTERRUPTED)
    }

    private fun OnlineAnswer.Failed.by(connection: Connection) = AiFailed(why, status, connection.id, usage?.spent(connection.price), connection.service)

    private companion object {
        /** Aucun texte français ne tient en si peu de jetons. */
        const val MOST_LETTERS_PER_TOKEN = 7

        const val SEND = "send"
        val NEVER_SENT = setOf(AiFailure.NO_KEY, AiFailure.VAULT, AiFailure.NO_NETWORK, AiFailure.NOT_SECURE)

        /** Mille modèles par page : personne n'en a tant. */
        const val MOST_PAGES = 5
    }
}
