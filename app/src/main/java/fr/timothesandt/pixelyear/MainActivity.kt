package fr.timothesandt.pixelyear

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.reminder.CategoryReminders
import fr.timothesandt.pixelyear.sleep.SleepWatch
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.PixelYearApp
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

class MainActivity : ComponentActivity() {
    private var destination by mutableStateOf<Destination?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        (application as PixelYearApplication).run {
            reminders.ensureScheduled()
            categoryReminders.sync(CategoryReminders.Sync.MISSING_ONLY)
            photos.sweep()
            // Ce que le téléphone a fini de télécharger pendant que l'app était fermée.
            downloads.resume()
        }
        // Ni après une rotation, ni en revenant par les apps récentes : le lien a déjà été suivi.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) destination = destinationOf(intent)
        setContent {
            PixelYearTheme { PixelYearApp(destination, onOpened = { destination = null }) }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as PixelYearApplication).run {
            // Rattrape un affichage qu'Android n'aurait pas mis à jour.
            widgets.refresh()
            sleep.check(SleepWatch.Reading.APP_OPEN)
            tagPass.onShown()
        }
    }

    override fun onStop() {
        super.onStop()
        // Une rotation ne quitte pas l'app.
        if (!isChangingConfigurations) (application as PixelYearApplication).tagPass.onHidden()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        destination = destinationOf(intent)
    }

    /** Un texte partagé est la réponse d'une app d'IA, si on en attend une. Il peut arriver avec sa mise en forme. */
    private fun destinationOf(intent: Intent): Destination? =
        if (intent.action == Intent.ACTION_SEND) {
            (application as PixelYearApplication).reports.receive(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())?.let(RecapScope::of)?.let(Destination::Report)
        } else {
            Destination.of(intent)
        }
}
