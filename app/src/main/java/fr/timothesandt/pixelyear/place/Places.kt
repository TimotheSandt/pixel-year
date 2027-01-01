package fr.timothesandt.pixelyear.place

import android.content.Context
import androidx.core.content.edit
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.PlaceTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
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
        app.database.placeDao().setAutomatic(PlaceTarget(date, momentId), fix.place, fix.accuracy)
    }

    private companion object {
        const val ENABLED = "enabled"
        const val ANSWERED = "answered"
        const val REFUSED = "refused"
        val WAIT = 45.seconds
    }
}
