package fr.timothesandt.pixelyear.place

import android.content.Context
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.AddressEntity
import fr.timothesandt.pixelyear.data.AddressSource
import fr.timothesandt.pixelyear.data.PlaceTarget
import fr.timothesandt.pixelyear.domain.City
import fr.timothesandt.pixelyear.domain.CityIndex
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
import java.util.zip.GZIPInputStream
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

    private val cities = scope.async(start = CoroutineStart.LAZY) {
        withContext(Dispatchers.IO) { app.assets.open("places.bin").use { CityIndex.read(GZIPInputStream(it)) } }
    }

    /** La ville la plus proche, trouvée sur le téléphone. */
    suspend fun cityNear(place: Place): City? = cities.await().let { withContext(Dispatchers.Default) { it.nearest(place) } }

    private companion object {
        const val ENABLED = "enabled"
        const val ONLINE = "online_addresses"
        const val ANSWERED = "answered"
        const val REFUSED = "refused"
        val WAIT = 45.seconds
    }
}
