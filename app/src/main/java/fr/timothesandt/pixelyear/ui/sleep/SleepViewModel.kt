package fr.timothesandt.pixelyear.ui.sleep

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.CriterionEntity
import fr.timothesandt.pixelyear.data.SleepSettings
import fr.timothesandt.pixelyear.domain.SleepRules
import fr.timothesandt.pixelyear.domain.SleepSession
import fr.timothesandt.pixelyear.sleep.SleepAccess
import fr.timothesandt.pixelyear.sleep.SleepWatch.Reading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

/** Ce que Santé Connect a répondu à la page de vérification. */
sealed interface SleepReading {
    data object Loading : SleepReading
    data object Failed : SleepReading

    /** [used] : la nuit d'aujourd'hui, celle qui sert à la note. */
    data class Found(val sessions: List<SleepSession>, val used: SleepSession?) : SleepReading
}

class SleepViewModel(private val app: PixelYearApplication) : ViewModel() {
    val settings: StateFlow<SleepSettings> = app.settings.sleep

    val categories: StateFlow<List<CriterionEntity>?> =
        app.database.criterionDao().observeActive().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Nul tant que Santé Connect n'a pas répondu. */
    var access by mutableStateOf<SleepAccess?>(null)
        private set

    /** L'accord vient d'être demandé et refusé : Android peut ne plus montrer la demande. */
    var refused by mutableStateOf(false)
        private set

    var reading by mutableStateOf<SleepReading>(SleepReading.Loading)
        private set

    /** Relu à chaque retour : l'accord se change aussi dans Santé Connect. */
    fun refresh() = launch { access = readAccess() }

    suspend fun permissions(): Set<String> = app.sleepSource.permissions()

    /** Après la demande d'accord. Sans accord, rien n'est activé. */
    fun onAnswered() = launch {
        val now = readAccess()
        access = now
        refused = !now.canRead
        if (!now.canRead) return@launch
        val current = settings.value
        val active = app.database.criterionDao().observeActive().first()
        val category = active.find { it.id == current.categoryId }
            ?: active.find { it.name.equals(app.getString(R.string.category_sleep), ignoreCase = true) }
        save(current.copy(enabled = true, categoryId = category?.id))
    }

    fun setCategory(id: Long) = launch { save(settings.value.copy(categoryId = id)) }

    fun setWindow(settings: SleepSettings) = launch { save(settings) }

    fun stop() = launch {
        app.sleep.stop().join()
        refused = false
        access = readAccess()
    }

    fun load() = launch {
        reading = SleepReading.Loading
        reading = try {
            val zone = ZoneId.systemDefault()
            val now = app.now()
            val from = now.toLocalDate().minusDays(DAYS_SHOWN).atStartOfDay(zone).toInstant()
            val sessions = app.sleepSource.sessions(from, now.atZone(zone).toInstant()).sortedByDescending { it.end }
            SleepReading.Found(sessions, SleepRules.mainNight(sessions, now.toLocalDate(), zone))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SleepReading.Failed
        }
    }

    private suspend fun save(settings: SleepSettings) {
        app.settings.saveSleep(settings)
        app.sleep.check(Reading.APP_OPEN).join()
    }

    private suspend fun readAccess(): SleepAccess = try {
        app.sleepSource.access()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        SleepAccess.UNAVAILABLE
    }

    private fun launch(action: suspend () -> Unit) {
        viewModelScope.launch { action() }
    }

    private companion object {
        const val DAYS_SHOWN = 3L
    }
}

@Composable
fun sleepViewModel(): SleepViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(factory = viewModelFactory { initializer { SleepViewModel(app) } })
}
