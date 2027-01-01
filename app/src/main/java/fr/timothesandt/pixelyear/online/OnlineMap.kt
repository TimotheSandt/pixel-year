package fr.timothesandt.pixelyear.online

import android.content.Context
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.Place
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONException

/** Ce que la personne veut voir sous ses taches. */
enum class MapKind { OFFLINE, STREETS, SATELLITE }

/** [allowed] : l'accord, coupé au départ. [failure] : le service a échoué, plus rien ne lui est demandé jusqu'à [OnlineMap.retry]. */
data class OnlineMapState(val allowed: Boolean = false, val kind: MapKind = MapKind.STREETS, val failure: MapFailure? = null) {
    /** Ce que la carte montre vraiment. */
    val shown: MapKind get() = if (allowed) kind else MapKind.OFFLINE

    /** La carte peut-elle demander quelque chose à Internet ? */
    val isLive: Boolean get() = shown != MapKind.OFFLINE && failure == null
}

/** Ce que MapLibre garde des zones regardées. Derrière une interface : la vraie a besoin de code natif. */
interface MapCache {
    /** En octets. */
    fun size(): Long

    /** [onDone] reçoit vrai si tout est effacé. */
    fun erase(onDone: (Boolean) -> Unit)
}

sealed interface OnlineSearch {
    data class Found(val places: List<OnlinePlace>) : OnlineSearch
    data class Failed(val failure: MapFailure) : OnlineSearch
}

/**
 * La carte en ligne : rues, image satellite et recherche. Un accord à part de celui de l'IA, gardé hors de l'export. Sans lui,
 * [gate] refuse tout.
 */
class OnlineMap(app: PixelYearApplication, private val cache: () -> MapCache) {
    private val preferences = app.getSharedPreferences("online_map", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(
        OnlineMapState(preferences.getBoolean(ALLOWED, false), MapKind.entries.find { it.name == preferences.getString(KIND, null) } ?: MapKind.STREETS),
    )
    val state: StateFlow<OnlineMapState> = current.asStateFlow()
    val gate = MapGate(::mayPass, ::onFailure)

    private fun mayPass(service: MapService): Boolean = state.value.let { now ->
        when (service) {
            MapService.STREETS -> now.isLive && now.kind == MapKind.STREETS
            MapService.SATELLITE -> now.isLive && now.kind == MapKind.SATELLITE
            MapService.SEARCH -> now.allowed
        }
    }

    /** L'échec d'une recherche se dit à côté d'elle, et n'arrête pas la carte. */
    private fun onFailure(service: MapService, failure: MapFailure) {
        if (service != MapService.SEARCH && mayPass(service)) current.update { it.copy(failure = failure) }
    }

    /** La personne a lu ce qui sort, et l'accepte. */
    fun accept() {
        preferences.edit { putBoolean(ALLOWED, true) }
        current.update { it.copy(allowed = true, failure = null) }
    }

    /** Coupe tout de suite, et efface ce que la carte avait gardé. */
    fun refuse() {
        preferences.edit { putBoolean(ALLOWED, false) }
        current.update { it.copy(allowed = false, failure = null) }
        gate.cancelAll()
        erase()
    }

    fun choose(kind: MapKind) {
        preferences.edit { putString(KIND, kind.name) }
        current.update { it.copy(kind = kind, failure = null) }
        gate.cancelAll()
    }

    /** Un seul nouvel essai, quand la personne le demande ou rouvre la carte. */
    fun retry() = current.update { it.copy(failure = null) }

    /** Une demande par appel, et un appel par toucher. [around] part arrondi. */
    suspend fun search(words: String, around: Place?): OnlineSearch = try {
        OnlineSearch.Found(MapServices.FINDER.read(gate.get(MapServices.FINDER.address(words.trim(), around))))
    } catch (e: MapGateException) {
        OnlineSearch.Failed(e.failure ?: MapFailure.DOWN)
    } catch (_: JSONException) {
        OnlineSearch.Failed(MapFailure.UNREADABLE)
    }

    fun cacheSize(): Long = cache().size()

    private val erasing = AtomicInteger()

    /** Retenu tant que ce n'est pas fait : si l'app s'arrête avant, [finishErasing] recommence. */
    fun erase(onDone: (Boolean) -> Unit = {}) {
        preferences.edit { putBoolean(ERASE, true) }
        val turn = erasing.incrementAndGet()
        cache().erase { done ->
            if (done && turn == erasing.get()) preferences.edit { putBoolean(ERASE, false) }
            onDone(done)
        }
    }

    /** À l'ouverture de la carte : un effacement interrompu se termine là, jamais au démarrage de l'app. */
    fun finishErasing() {
        if (preferences.getBoolean(ERASE, false)) erase()
    }

    private companion object {
        const val ALLOWED = "allowed"
        const val KIND = "kind"
        const val ERASE = "erase"
    }
}
