package fr.timothesandt.pixelyear.place

import android.content.Context
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.AddressEntity
import fr.timothesandt.pixelyear.data.AddressSource
import fr.timothesandt.pixelyear.data.PlaceChange
import fr.timothesandt.pixelyear.data.PlaceSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.City
import fr.timothesandt.pixelyear.domain.CityIndex
import fr.timothesandt.pixelyear.domain.FoundTown
import fr.timothesandt.pixelyear.domain.KnownPlace
import fr.timothesandt.pixelyear.domain.MapBounds
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.PlaceSearch
import fr.timothesandt.pixelyear.domain.SearchContext
import fr.timothesandt.pixelyear.domain.Town
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

/**
 * Le lieu d'une note donnée aujourd'hui, mesuré une fois après l'avoir enregistrée. Jamais de suivi, jamais pour un
 * autre jour, et rien ne l'attend : s'il n'arrive pas, la note reste sans lieu.
 */
class Places(private val app: PixelYearApplication) {
    private val preferences = app.getSharedPreferences("places", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val enabledState = MutableStateFlow(preferences.getBoolean(ENABLED, false))

    /** Hors de l'export : l'accord ne vaut que pour ce téléphone. */
    val enabled: StateFlow<Boolean> = enabledState.asStateFlow()

    fun setEnabled(enabled: Boolean) {
        preferences.edit {
            putBoolean(ENABLED, enabled)
            putBoolean(ANSWERED, true)
        }
        enabledState.value = enabled
    }

    /** À proposer une seule fois, après une note enregistrée. */
    val wasAnswered: Boolean get() = preferences.getBoolean(ANSWERED, false)

    /** Android a déjà reçu un refus : sa question ne s'affichera peut-être plus. */
    val wasRefused: Boolean get() = preferences.getBoolean(REFUSED, false)
    fun markRefused() = preferences.edit { putBoolean(REFUSED, true) }

    /** La journée [date], ou son moment [momentId], vient d'être noté. */
    fun onNoted(date: LocalDate, momentId: Long? = null): Job = scope.launch {
        if (!enabled.value || date != app.today() || !app.locator.isAllowed()) return@launch
        val fix = withTimeoutOrNull(WAIT) { app.locator.current() } ?: return@launch
        if (app.database.placeDao().setAutomatic(PlaceTarget(date, momentId), fix.place, fix.accuracy)) findAddress(fix.place)
    }

    private val onlineState = MutableStateFlow(preferences.getBoolean(ONLINE, false))

    /** Permettre au service du téléphone de chercher les adresses : les coordonnées en sortent. Coupé au départ, hors de l'export. */
    val online: StateFlow<Boolean> = onlineState.asStateFlow()

    fun setOnline(online: Boolean) {
        preferences.edit { putBoolean(ONLINE, online) }
        onlineState.value = online
    }

    /** Cherche l'adresse dans les fichiers du téléphone, et la garde. Rien ne sort : aucun accord à demander. */
    suspend fun findOnPhone(place: Place): Boolean {
        val text = app.addressFiles.find(place) ?: return false
        app.database.placeDao().putAddress(AddressEntity(PlaceRules.spot(place), text, AddressSource.FILE, app.today()))
        return true
    }

    /**
     * Cherche l'adresse de [place] et la garde, pour ne jamais la redemander. D'abord dans les fichiers du
     * téléphone, puis par son service si la personne l'a permis. Faux si elle reste inconnue.
     */
    suspend fun findAddress(place: Place): Boolean {
        val dao = app.database.placeDao()
        val spot = PlaceRules.spot(place)
        if (dao.findAddress(spot) != null || findOnPhone(place)) return true
        if (!online.value) return false
        val text = withTimeoutOrNull(WAIT) { app.addressFinder.find(place) } ?: return false
        dao.putAddress(AddressEntity(spot, text, AddressSource.PHONE, app.today()))
        return true
    }

    /**
     * La personne choisit elle-même le lieu d'une note, même passée. À l'app, pas à l'écran : se fermer ne l'arrête pas.
     * Rien si le moment a été supprimé entre-temps.
     */
    fun choose(target: PlaceTarget, place: Place): Job = scope.launch {
        val dao = app.database.placeDao()
        if (target.momentId != null && !dao.momentExists(target.momentId)) return@launch
        dao.set(target, Place(place.latitude, place.longitude), PlaceSource.MANUAL)
        app.widgets.refresh()
        findAddress(place)
    }

    /** Retire le lieu d'une note. Une journée qui n'avait que lui disparaît. */
    suspend fun remove(target: PlaceTarget) {
        app.database.placeDao().remove(target)
        if (target.momentId == null) app.database.photoDao().deleteIfEmpty(target.date)
        app.widgets.refresh()
    }

    private val cities = scope.async(start = CoroutineStart.LAZY) {
        withContext(Dispatchers.IO) { app.assets.open("places.bin").use { CityIndex.read(GZIPInputStream(it)) } }
    }

    /** La liste des villes est-elle déjà lue ? Sinon, la première recherche prend un moment. */
    val isReady: Boolean get() = cities.isCompleted

    /** La ville la plus proche, trouvée sur le téléphone. */
    suspend fun cityNear(place: Place): City? = cities.await().let { withContext(Dispatchers.Default) { it.nearest(place) } }

    /** La ville dont [place] est un quartier ou une banlieue, d'au moins [people] centaines d'habitants ; nul s'il n'y en a pas. */
    suspend fun largeCityNear(place: Place, people: Int): Town? = cities.await().let { withContext(Dispatchers.Default) { it.largeNear(place, people) } }

    /** Les jours de [year] passés près de chaque ville, d'après les notes et les photos. Deux villes du même nom ont leur pays. */
    suspend fun daysByCity(year: Int): Map<String, Set<LocalDate>> = daysByCity(year..year)

    suspend fun daysByCity(years: IntRange): Map<String, Set<LocalDate>> {
        val placed = app.database.placeDao().between(LocalDate.of(years.first, 1, 1), LocalDate.of(years.last, 12, 31))
        // À cent mètres près : les journées passées au même endroit ne se cherchent qu'une fois.
        val spots = placed.groupBy({ (it.latitude * 1000).roundToInt() to (it.longitude * 1000).roundToInt() }, { it })
        val cities = mutableMapOf<Pair<String, String>, MutableSet<LocalDate>>()
        for (days in spots.values) {
            val city = cityNear(Place(days.first().latitude, days.first().longitude)) ?: continue
            cities.getOrPut(city.name to city.country) { mutableSetOf() } += days.map { it.date }
        }
        val names = cities.keys.groupingBy { it.first }.eachCount()
        return cities.mapKeys { (city, _) -> if (names.getValue(city.first) > 1) "${city.first} (${city.second})" else city.first }
    }

    private var search: Deferred<PlaceSearch>? = null

    private fun searching(): Deferred<PlaceSearch> = synchronized(this) {
        search ?: scope.async {
            val known = cities.await()
            withContext(Dispatchers.IO) { app.assets.open("recherche.bin").use { PlaceSearch.read(known, GZIPInputStream(it)) } }
        }.also { search = it }
    }

    /** Lit le fichier de recherche avant la première lettre. */
    suspend fun prepareSearch() {
        searching().await()
    }

    /** Rend la mémoire de la recherche, une quinzaine de Mo, quand l'écran se ferme. */
    fun releaseSearch() = synchronized(this) { search = null }

    /** Les villes et quartiers qui s'appellent ainsi ou presque : près de [around] et déjà visités d'abord, puis les plus grands. */
    suspend fun findTowns(query: String, around: Place? = null): List<FoundTown> {
        val index = searching().await()
        val noted = app.database.placeDao().noted().map { it.date to Place(it.latitude, it.longitude) }
        return withContext(Dispatchers.Default) {
            index.search(query, SearchContext(around, noted.map { it.second })) { code -> Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.FRENCH) }
                .map { found -> found.copy(days = noted.filter { PlaceRules.distance(it.second, found.town.place) <= found.reach }.distinctBy { it.first }.size) }
        }
    }

    /** Les endroits que la personne connaît, à proposer avant toute frappe. */
    suspend fun known(): List<KnownPlace> {
        val dao = app.database.placeDao()
        val names = dao.names().map { it.name to Place(it.latitude, it.longitude) }
        val noted = dao.noted().map { it.date to Place(it.latitude, it.longitude) }
        return withContext(Dispatchers.Default) { PlaceRules.known(names, noted) }
    }

    /** Où est le téléphone, parce que la personne vient de le demander. Une seule mesure ; nul sans accord ou sans réponse. */
    suspend fun here(): Place? = if (app.locator.isAllowed()) withTimeoutOrNull(WAIT) { app.locator.current() }?.place else null

    private val lastChange = MutableStateFlow<PlaceChange?>(null)

    /** La dernière action groupée, tant qu'elle peut s'annuler. Oubliée à la fermeture de l'app. */
    val change: StateFlow<PlaceChange?> = lastChange.asStateFlow()

    fun forgetChange() {
        lastChange.value = null
    }

    /** Met toutes ces notes au même endroit. Voir [fr.timothesandt.pixelyear.data.PlaceDao.moveAll]. */
    fun moveAll(targets: List<PlaceTarget>, to: Place, from: Place? = null): Job = scope.launch {
        val change = app.database.placeDao().moveAll(targets, to, from)
        // Rien n'a bougé, après un double toucher par exemple : ce qui s'annule reste l'action d'avant.
        if (change.isEmpty) return@launch
        lastChange.value = change
        app.widgets.refresh()
        findAddress(to)
    }

    fun undoChange(): Job = scope.launch {
        val change = lastChange.value ?: return@launch
        lastChange.value = null
        app.database.placeDao().undo(change)
        app.widgets.refresh()
    }

    /** Les plus grandes villes d'une zone, pour les écrire sur la carte. */
    suspend fun townsIn(bounds: MapBounds, limit: Int, accept: (Town) -> Boolean): List<Town> =
        cities.await().let { withContext(Dispatchers.Default) { it.largest(bounds, limit, accept) } }

    private companion object {
        const val ENABLED = "enabled"
        const val ONLINE = "online_addresses"
        const val ANSWERED = "answered"
        const val REFUSED = "refused"
        val WAIT = 45.seconds
    }
}
