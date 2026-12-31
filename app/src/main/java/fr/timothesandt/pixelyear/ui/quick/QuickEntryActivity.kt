package fr.timothesandt.pixelyear.ui.quick

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.net.toUri
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.ui.Destination
import fr.timothesandt.pixelyear.ui.day.HandedDraft
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate

/** Petite fenêtre de saisie par-dessus l'écran d'accueil, ouverte par le widget « Aujourd'hui ». */
class QuickEntryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val date = intent.data?.lastPathSegment?.let(LocalDate::parse)
            ?: (application as PixelYearApplication).now().toLocalDate()
        // Ouvrir la fenêtre, c'est accepter la note posée depuis le widget.
        if (savedInstanceState == null) (application as PixelYearApplication).widgets.validateQuickRate(date)
        setContent {
            PixelYearTheme {
                QuickEntry(
                    date = date,
                    onClose = ::finish,
                    onOpenApp = { draft ->
                        (application as PixelYearApplication).handedDraft =
                            HandedDraft(date, draft).takeIf { !draft.isEmpty }
                        // La fenêtre couvre déjà l'écran : l'app apparaît à sa place, sans glisser.
                        val fade = ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
                        startActivity(Destination.Rate(date).intent(this), fade.toBundle())
                        finish()
                    },
                )
            }
        }
    }

    companion object {
        fun pendingIntent(context: Context, date: LocalDate): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, QuickEntryActivity::class.java)
                .setData("pixelyear:/quick/$date".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
