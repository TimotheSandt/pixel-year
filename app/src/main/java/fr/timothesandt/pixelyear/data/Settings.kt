package fr.timothesandt.pixelyear.data

import android.content.Context
import androidx.core.content.edit
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.ReminderSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime

data class AppSettings(
    val reminder: ReminderSettings = ReminderSettings(),
    val thresholds: MemorableThresholds = MemorableThresholds(),
    val dayEnd: DayEnd = DayEnd(),
)

/** Lecture du sommeil dans Santé Connect. Hors de l'export : l'accord ne vaut que pour ce téléphone. */
data class SleepSettings(
    val enabled: Boolean = false,
    val categoryId: Long? = null,
    /** Plage du matin où l'app cherche la nuit. [from] précède toujours [to]. */
    val from: LocalTime = LocalTime.of(5, 0),
    val to: LocalTime = LocalTime.of(12, 0),
) {
    /** Change le début ; pousse la fin s'il le faut. */
    fun startingAt(time: LocalTime): SleepSettings {
        val start = minOf(time, LAST_START)
        return copy(from = start, to = maxOf(to, start.plusHours(1)))
    }

    /** Change la fin ; avance le début s'il le faut. */
    fun endingAt(time: LocalTime): SleepSettings {
        val end = maxOf(time, FIRST_END)
        return copy(to = end, from = minOf(from, end.minusHours(1)))
    }

    private companion object {
        val LAST_START: LocalTime = LocalTime.of(22, 0)
        val FIRST_END: LocalTime = LocalTime.of(1, 0)
    }
}

/** Réglages enregistrés sur le téléphone. */
class SettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())

    val settings: StateFlow<AppSettings> = state.asStateFlow()

    private val sortState = MutableStateFlow(
        MemorableSort.entries.find { it.name == preferences.getString(SORT, null) } ?: MemorableSort.NEWEST,
    )

    /** Ordre choisi dans Mémorables. Hors de l'export : c'est un choix d'affichage. */
    val memorableSort: StateFlow<MemorableSort> = sortState.asStateFlow()

    fun saveMemorableSort(sort: MemorableSort) {
        preferences.edit { putString(SORT, sort.name) }
        sortState.value = sort
    }

    private val phrasesState = MutableStateFlow(preferences.getBoolean(AI_PHRASES, true))

    /** Montrer dans le récap ce qu'une IA a écrit. Le masquer ne l'efface pas. Hors de l'export : c'est un choix d'affichage. */
    val aiPhrases: StateFlow<Boolean> = phrasesState.asStateFlow()

    fun saveAiPhrases(shown: Boolean) {
        preferences.edit { putBoolean(AI_PHRASES, shown) }
        phrasesState.value = shown
    }

    private val sleepState = MutableStateFlow(readSleep())

    val sleep: StateFlow<SleepSettings> = sleepState.asStateFlow()

    fun saveSleep(sleep: SleepSettings) {
        preferences.edit {
            putBoolean(SLEEP, sleep.enabled)
            putLong(SLEEP_CATEGORY, sleep.categoryId ?: 0)
            putString(SLEEP_FROM, sleep.from.toString())
            putString(SLEEP_TO, sleep.to.toString())
        }
        sleepState.value = sleep
    }

    private fun readSleep(): SleepSettings {
        val default = SleepSettings()
        return SleepSettings(
            enabled = preferences.getBoolean(SLEEP, default.enabled),
            categoryId = preferences.getLong(SLEEP_CATEGORY, 0).takeIf { it != 0L },
            from = preferences.getString(SLEEP_FROM, null)?.let(LocalTime::parse) ?: default.from,
            to = preferences.getString(SLEEP_TO, null)?.let(LocalTime::parse) ?: default.to,
        )
    }

    fun save(settings: AppSettings) {
        preferences.edit {
            putString(EVENING, settings.reminder.evening.toString())
            putBoolean(FOLLOW_UP, settings.reminder.followUp)
            putInt(HIGH, settings.thresholds.high)
            putInt(LOW, settings.thresholds.low)
            putInt(DAY_END, settings.dayEnd.hour)
        }
        state.value = settings
    }

    private fun read(): AppSettings {
        val default = AppSettings()
        return AppSettings(
            ReminderSettings(
                evening = preferences.getString(EVENING, null)?.let(LocalTime::parse) ?: default.reminder.evening,
                followUp = preferences.getBoolean(FOLLOW_UP, default.reminder.followUp),
            ),
            MemorableThresholds(
                high = preferences.getInt(HIGH, default.thresholds.high),
                low = preferences.getInt(LOW, default.thresholds.low),
            ),
            DayEnd(preferences.getInt(DAY_END, default.dayEnd.hour)),
        )
    }

    private companion object {
        const val EVENING = "reminder_evening"
        const val FOLLOW_UP = "reminder_follow_up"
        const val HIGH = "memorable_high"
        const val LOW = "memorable_low"
        const val DAY_END = "day_end_hour"
        const val SORT = "memorable_sort"
        const val AI_PHRASES = "ai_phrases"
        const val SLEEP = "sleep_enabled"
        const val SLEEP_CATEGORY = "sleep_category"
        const val SLEEP_FROM = "sleep_from"
        const val SLEEP_TO = "sleep_to"
    }
}
