package fr.timothesandt.pixelyear

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.timothesandt.pixelyear.reminder.Reminders
import fr.timothesandt.pixelyear.ui.PixelYearApp
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate
import java.time.format.DateTimeParseException

class MainActivity : ComponentActivity() {
    private var dayToOpen by mutableStateOf<LocalDate?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        (application as PixelYearApplication).reminders.ensureScheduled()
        // Ni après une rotation, ni en revenant par les apps récentes : la notification a déjà été suivie.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) dayToOpen = intent.reminderDay()
        setContent {
            PixelYearTheme { PixelYearApp(dayToOpen, onDayOpened = { dayToOpen = null }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        dayToOpen = intent.reminderDay()
    }

    /** L'activité est ouverte aux autres apps : une date illisible est ignorée. */
    private fun Intent.reminderDay(): LocalDate? = try {
        getStringExtra(Reminders.EXTRA_DAY)?.let(LocalDate::parse)
    } catch (_: DateTimeParseException) {
        null
    }
}
