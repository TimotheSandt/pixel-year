package fr.timothesandt.pixelyear.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PixelYearAppTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun `l'app s'ouvre sur Aujourd'hui et chaque onglet dit ce qui viendra`() {
        compose.onNodeWithText("noteras ta journée", substring = true).assertIsDisplayed()

        listOf(
            "Année" to "un pixel par jour",
            "Mémorables" to "journées extrêmes",
            "Aujourd’hui" to "noteras ta journée",
        ).forEach { (tab, text) ->
            compose.onNode(hasText(tab) and hasClickAction()).performClick().assertIsSelected()
            compose.onNodeWithText(text, substring = true).assertIsDisplayed()
            compose.onNodeWithText("Arrive dans une prochaine version.").assertIsDisplayed()
        }
    }
}
