package fr.timothesandt.pixelyear.download

import android.content.Context
import android.os.StatFs
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.DownloadRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class DownloadFailure {
    NO_ROOM,

    /** Le site refuse ou est en panne. */
    SITE,
    INTERRUPTED,

    /** Arrivé en entier, mais pas rangé, faute de place le plus souvent : rien à télécharger de nouveau. */
    NOT_STORED,

    /** Ce n'est pas le fichier attendu, ou il est abîmé. */
    WRONG_FILE,

    /** Ce téléphone n'a pas de téléchargeur, ou il est désactivé. */
    UNAVAILABLE,
}

/** Un fichier que l'app sait prendre. [id] le retrouve après une fermeture. [bytes] : exact si [isExact], sinon à peu près. */
data class Downloadable(val id: String, val name: String, val address: String, val bytes: Long, val isExact: Boolean = true, val working: Long = 0) {
    val room: Long get() = DownloadRules.room(bytes, working)
}

/**
 * Les fichiers que la personne demande d'un toucher. Rien ne part sans ce toucher : ni recherche de mise à jour, ni
 * préparation. Le téléphone télécharge, même app fermée ; l'app vérifie et installe dès qu'elle est ouverte.
 */
class Downloads(private val app: PixelYearApplication) {
    sealed interface State {
        /** [total] : zéro si le site ne l'a pas dit. */
        data class Running(val done: Long, val total: Long, val waiting: Waiting? = null) : State

        /** Arrivé : l'app le vérifie et le range. */
        data object Installing : State
        data class Failed(val why: DownloadFailure) : State
    }

    /** Remplacés dans les tests. */
    internal var fetcher: Fetcher = PhoneFetcher(app)
    internal var pause = 1_000L
    internal var free: () -> Long = { StatFs(app.filesDir.path).availableBytes }

    private val preferences = app.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val current = MutableStateFlow<Map<String, State>>(emptyMap())
    private val works = mutableMapOf<String, Job>()

    /** Ceux qui avancent ou ont échoué. Un fichier installé n'y est plus. */
    val states: StateFlow<Map<String, State>> = current.asStateFlow()

    private fun show(id: String, state: State?) = current.update { if (state == null) it - id else it + (id to state) }

    /** Reprend le suivi de ce que le téléphone a fait pendant que l'app était fermée. Ne demande rien à aucun site. */
    fun resume() {
        preferences.all.forEach { (id, number) -> if (number is Long && !isUnderway(id)) follow(id, number, retries = 0, again = null) }
    }

    /** Vrai si le fichier est déjà là, et n'attend que d'être rangé. */
    fun isArrived(id: String): Boolean = current.value[id] == State.Failed(DownloadFailure.NOT_STORED)

    /** Vrai s'il y a la place. À dire avant de commencer. */
    fun hasRoom(wanted: Downloadable): Boolean = free() >= wanted.room

    fun start(wanted: Downloadable, mobileData: Boolean) {
        if (isUnderway(wanted.id)) return
        val arrived = preferences.getLong(wanted.id, -1)
        if (arrived >= 0) {
            show(wanted.id, State.Installing)
            return follow(wanted.id, arrived, retries = 0, again = null)
        }
        if (!hasRoom(wanted)) return show(wanted.id, State.Failed(DownloadFailure.NO_ROOM))
        begin(wanted, mobileData, RETRIES)
    }

    /** Fini ou en échec, il peut recommencer, même si son suivi n'a pas tout à fait rendu la main. */
    private fun isUnderway(id: String) = when (current.value[id]) {
        is State.Running, State.Installing -> true
        is State.Failed -> false
        // Repris au lancement, et rien à montrer encore.
        null -> preferences.contains(id) && synchronized(works) { works[id]?.isCompleted == false }
    }

    private fun begin(wanted: Downloadable, mobileData: Boolean, retries: Int) {
        val number = fetcher.start(wanted.address, wanted.name, mobileData) ?: return show(wanted.id, State.Failed(DownloadFailure.UNAVAILABLE))
        preferences.edit(commit = true) { putLong(wanted.id, number) }
        show(wanted.id, State.Running(0, wanted.bytes))
        follow(wanted.id, number, retries) { begin(wanted, mobileData, retries - 1) }
    }

    /** [again] : recommence après un refus passager du site, s'il reste des [retries]. */
    private fun follow(id: String, number: Long, retries: Int, again: (() -> Unit)?) {
        val work = scope.launch(start = CoroutineStart.LAZY) {
            while (true) {
                when (val now = fetcher.look(number)) {
                    is Fetched.Running -> show(id, State.Running(now.done, maxOf(0, now.total), now.waiting))
                    is Fetched.Done -> {
                        show(id, State.Installing)
                        val failure = install(id, now.file)
                        if (failure != DownloadFailure.NOT_STORED) forget(id, number)
                        return@launch show(id, failure?.let(State::Failed))
                    }
                    is Fetched.Failed -> {
                        forget(id, number)
                        if (now.why == DownloadFailure.SITE && retries > 0 && again != null) {
                            // Un site peut avoir plusieurs serveurs, dont un qui refuse : deux autres essais, pas plus.
                            delay(pause * 3)
                            return@launch again()
                        }
                        return@launch show(id, State.Failed(now.why))
                    }
                    Fetched.Gone -> {
                        // Peut-être déjà déplacé quand l'app s'est arrêtée : il ne reste alors qu'à le vérifier.
                        if (install(id, File(app.cacheDir, "absent")) != null) installerOf(id).discard(id)
                        forget(id, number)
                        return@launch show(id, null)
                    }
                }
                delay(pause)
            }
        }
        synchronized(works) { works[id] = work }
        work.start()
    }

    private fun forget(id: String, number: Long) {
        fetcher.remove(number)
        preferences.edit(commit = true) { remove(id) }
    }

    /** Va au bout même si on annule : un rangement coupé laisserait un morceau. */
    private suspend fun install(id: String, file: File): DownloadFailure? = try {
        withContext(NonCancellable) { installerOf(id).install(id, file) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        if (file.exists()) DownloadFailure.NOT_STORED else DownloadFailure.INTERRUPTED
    }

    private fun installerOf(id: String) = installers().first { it.owns(id) }

    internal var installers: () -> List<Installer> = { listOf(app.localAi.model, app.phoneWriter.model, app.regions, app.addressFiles) }

    /** Arrête et efface ce qui est arrivé. Sans effet pendant le rangement, qui est court. */
    fun cancel(id: String) {
        val now = current.value[id]
        if (now !is State.Running && now != State.Failed(DownloadFailure.NOT_STORED)) return
        val work = synchronized(works) { works[id] }
        scope.launch {
            work?.cancelAndJoin()
            val number = preferences.getLong(id, -1)
            if (number >= 0) forget(id, number)
            installerOf(id).discard(id)
            show(id, null)
        }
    }

    private companion object {
        const val RETRIES = 2
    }
}

/** Ce qui vérifie et range un fichier arrivé. */
interface Installer {
    fun owns(id: String): Boolean

    /**
     * Range [file] et rend la raison d'un refus, ou nul. Ne laisse jamais un fichier faux. Appelé à nouveau avec le même [file]
     * si l'app s'est arrêtée au milieu.
     */
    suspend fun install(id: String, file: File): DownloadFailure?

    /** Efface ce qu'un rangement abandonné a laissé. */
    suspend fun discard(id: String) = Unit
}
