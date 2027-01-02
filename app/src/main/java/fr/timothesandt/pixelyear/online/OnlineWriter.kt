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
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Les services en ligne, avec la clé de la personne. Trois demandes seulement, chacune née d'un toucher : écrire le rapport
 * ([ai]), [test] et [readModels]. Aucune n'en entraîne une autre : ni nouvel essai, ni passage à un autre service.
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
            order.text?.let { send(order.recap.year, it, connection) }
        }
        override fun cancel() = this@OnlineWriter.cancel()
    }

    /** Une seule demande de chaque sorte à la fois. Retenue avant de commencer : annuler tout de suite marche aussi. */
    private fun once(work: String, before: () -> Unit, after: () -> Unit = {}, action: suspend CoroutineScope.() -> Unit): Job = synchronized(works) {
        works[work]?.takeIf { !it.isCompleted } ?: run {
            before()
            scope.launch(start = CoroutineStart.LAZY, block = action).also { job ->
                works[work] = job
                job.invokeOnCompletion { synchronized(works) { if (works[work] === job) after() } }
                job.start()
            }
        }
    }

    /** Envoie [text], tel que l'écran vient de le montrer. */
    internal fun send(year: Int, text: String, connection: Connection): Job = once(
        SEND,
        before = {
            call = Gateway.Call()
            current.value = AiState.Writing(year, service = connection.service)
        },
        // Annulé avant d'avoir commencé : rien d'autre ne le dirait.
        after = { current.update { if (it is AiState.Writing) AiState.Idle() else it } },
    ) {
        try {
            val answer = ask(connection, text, OnlineFormat.MOST_TOKENS, call) { sending.edit(commit = true) { putString("$year", connection.service) } }
            ensureActive()
            current.value = when (answer) {
                is OnlineAnswer.Failed -> AiState.Idle(answer.by(connection), year)
                is OnlineAnswer.Text -> {
                    val spent = answer.usage?.spent(connection.price)
                    val refused = app.reports.accept(year, answer.text, ReportAuthor.API) { it.trim() == text.trim() }
                    AiState.Idle(refused?.let { AiFailed(it, connection = connection.id, spent = spent, service = connection.service) }, year, spent)
                }
            }
        } catch (e: CancellationException) {
            current.value = AiState.Idle()
            throw e
        } finally {
            sending.edit { remove("$year") }
        }
    }

    /** L'échec a été lu. */
    fun forgetFailure() = current.update { if (it is AiState.Idle) AiState.Idle() else it }

    /** L'année de chaque envoi en cours, et le nom du service. Rien du texte. */
    private val sending = app.getSharedPreferences("sending", Context.MODE_PRIVATE)
    private val cutShort = MutableStateFlow(sending.all.mapNotNull { (year, service) -> year.toIntOrNull()?.let { it to service.toString() } }.toMap())

    /** Les années dont l'envoi a été coupé par la fermeture de l'app : le service a pu compter une réponse jamais arrivée. */
    val interrupted: StateFlow<Map<Int, String>> = cutShort.asStateFlow()

    fun forgetInterrupted(year: Int) {
        sending.edit { remove("$year") }
        cutShort.update { it - year }
    }

    fun cancel() {
        synchronized(works) { works[SEND] }?.cancel()
        call.cancel()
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
        val answer = ask(connection, OnlineFormat.TEST_TEXT, OnlineFormat.TEST_TOKENS)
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
    private suspend fun ask(connection: Connection, text: String, most: Int, call: Gateway.Call = Gateway.Call(), onSend: () -> Unit = {}): OnlineAnswer {
        val key = when (val found = keyOf(connection)) {
            is Key.Missing -> return OnlineAnswer.Failed(found.why)
            is Key.Found -> found.key
        }
        // Déchiffrer prend un moment : annulé pendant ce temps, rien ne part.
        currentCoroutineContext().ensureActive()
        onSend()
        val target = connection.target
        val reply = attempt({ why -> return OnlineAnswer.Failed(why) }) { gateway.post(target.url, OnlineFormat.headers(target, key), OnlineFormat.body(target, text, most), call) }
        return OnlineFormat.read(target, reply.status, reply.body)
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
        const val SEND = "send"

        /** Mille modèles par page : personne n'en a tant. */
        const val MOST_PAGES = 5
    }
}
