package fr.timothesandt.pixelyear.data

import android.content.Context
import androidx.core.content.edit
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.ReminderSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime

data class AppSettings(
    val reminder: ReminderSettings = ReminderSettings(),
    val thresholds: MemorableThresholds = MemorableThresholds(),
)

/** Réglages enregistrés sur le téléphone. */
class SettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())

    val settings: StateFlow<AppSettings> = state.asStateFlow()

    fun save(settings: AppSettings) {
        preferences.edit {
            putString(EVENING, settings.reminder.evening.toString())
            putBoolean(FOLLOW_UP, settings.reminder.followUp)
            putInt(HIGH, settings.thresholds.high)
            putInt(LOW, settings.thresholds.low)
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
        )
    }

    private companion object {
        const val EVENING = "reminder_evening"
        const val FOLLOW_UP = "reminder_follow_up"
        const val HIGH = "memorable_high"
        const val LOW = "memorable_low"
    }
}
