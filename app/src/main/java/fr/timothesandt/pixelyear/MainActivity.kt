package fr.timothesandt.pixelyear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import fr.timothesandt.pixelyear.ui.PixelYearApp
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            PixelYearTheme { PixelYearApp() }
        }
    }
}
