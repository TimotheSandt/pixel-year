package fr.timothesandt.pixelyear.ui.sleep

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Ce que l'app fait du sommeil. Android l'ouvre depuis la demande d'accord et depuis Santé Connect. */
class SleepPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            PixelYearTheme {
                Surface(Modifier.fillMaxSize(), color = PixelYearTheme.colors.background) {
                    Column(Modifier.statusBarsPadding()) {
                        BackHeader(R.string.sleep_privacy_title, ::finish)
                        Column(
                            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()
                                .padding(horizontal = 20.dp),
                        ) {
                            Paragraph(R.string.sleep_intro)
                            Paragraph(R.string.sleep_privacy)
                            Paragraph(R.string.sleep_score_detail)
                            Paragraph(R.string.sleep_privacy_stop)
                        }
                    }
                }
            }
        }
    }
}
