package fr.timothesandt.pixelyear.online

import android.content.Context
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.report.Reports
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException

/** Le rapport écrit par un service en ligne, avec la clé de la personne. Rien ne part sans [send], et [send] que d'un bouton. */
class OnlineWriter(private val app: PixelYearApplication) {
    /** [keyEnding] : voir [KeyVault.ending]. */
    data class Setup(val service: OnlineService, val address: String, val model: String, val keyEnding: String?) {
        /** Nul tant qu'il manque quelque chose. Un service compatible peut se passer de clé. */
        val target: OnlineTarget?
            get() = OnlineTarget(service, address, model).takeIf { address.isNotEmpty() && model.isNotEmpty() && (keyEnding != null || service == OnlineService.COMPATIBLE) }
    }

    sealed interface State {
        data class Idle(val failure: OnlineAnswer.Failed? = null) : State
        data class Sending(val year: Int) : State
    }

    internal val vault = KeyVault(app)
    internal val gateway = Gateway()
    private val preferences = app.getSharedPreferences("online", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    private val chosen = MutableStateFlow(read(OnlineService.entries.find { it.name == preferences.getString(SERVICE, null) } ?: OnlineService.CLAUDE))

    /** Hors de l'export, comme la clé : cela ne vaut que pour ce téléphone. */
    val setup: StateFlow<Setup> = chosen.asStateFlow()
    private val current = MutableStateFlow<State>(State.Idle())
    val state: StateFlow<State> = current.asStateFlow()

    private fun read(service: OnlineService) = when (service) {
        OnlineService.CLAUDE -> Setup(service, OnlineFormat.CLAUDE_ADDRESS, preferences.getString(MODEL + service, null) ?: OnlineFormat.CLAUDE_MODEL, vault.ending(service))
        OnlineService.COMPATIBLE -> Setup(service, preferences.getString(ADDRESS, "").orEmpty(), preferences.getString(MODEL + service, "").orEmpty(), vault.ending(service))
    }

    fun choose(service: OnlineService) {
        preferences.edit { putString(SERVICE, service.name) }
        chosen.value = read(service)
    }

    /**
     * Garde ce qui a été saisi. [address] : déjà vérifiée par [OnlineFormat.address]. [key] vide : garder l'ancienne, sauf si
     * l'adresse change de serveur, pour qu'une clé n'aille jamais ailleurs que là où la personne l'a destinée.
     */
    fun save(address: String, model: String, key: String) {
        val before = setup.value
        val service = before.service
        if (service == OnlineService.COMPATIBLE) {
            if (before.address.isNotEmpty() && OnlineTarget(service, before.address, "").host != OnlineTarget(service, address, "").host) vault.delete(service)
            preferences.edit { putString(ADDRESS, address) }
        }
        preferences.edit { putString(MODEL + service, model.trim()) }
        if (key.isNotBlank()) vault.save(service, key.trim())
        chosen.value = read(service)
    }

    fun forgetKey() {
        vault.delete(setup.value.service)
        chosen.value = read(setup.value.service)
    }

    /** Envoie [text] à [target], tels que l'écran vient de les montrer. Une seule demande, sans nouvel essai. */
    fun send(year: Int, text: String, target: OnlineTarget): Job {
        work?.takeIf { !it.isCompleted }?.let { return it }
        current.value = State.Sending(year)
        // Retenu avant de commencer : annuler tout de suite marche aussi.
        return scope.launch(start = CoroutineStart.LAZY) {
            try {
                val answer = ask(text, target)
                ensureActive()
                if (answer is OnlineAnswer.Text) app.reports.offer(Reports.Answer(year, answer.text.take(YearReportEntity.LONGEST), ReportAuthor.API))
                current.value = State.Idle(answer as? OnlineAnswer.Failed)
            } catch (e: CancellationException) {
                current.value = State.Idle()
                throw e
            }
        }.also {
            work = it
            it.start()
        }
    }

    private fun ask(text: String, target: OnlineTarget): OnlineAnswer {
        val key = vault.read(target.service)
        if (key == null && target.service == OnlineService.CLAUDE) {
            chosen.value = read(setup.value.service)
            return OnlineAnswer.Failed(OnlineFailure.NO_KEY)
        }
        return try {
            val reply = gateway.post(target.url, OnlineFormat.headers(target, key), OnlineFormat.body(target, text))
            OnlineFormat.read(target, reply.status, reply.body)
        } catch (_: SocketTimeoutException) {
            OnlineAnswer.Failed(OnlineFailure.TIMEOUT)
        } catch (_: SSLException) {
            OnlineAnswer.Failed(OnlineFailure.NOT_SECURE)
        } catch (_: IOException) {
            OnlineAnswer.Failed(OnlineFailure.NO_NETWORK)
        }
    }

    fun cancel() {
        work?.cancel()
        gateway.cancel()
    }

    private companion object {
        const val SERVICE = "service"
        const val ADDRESS = "address"
        const val MODEL = "model_"
    }
}
