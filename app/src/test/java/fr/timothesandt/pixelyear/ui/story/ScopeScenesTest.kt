package fr.timothesandt.pixelyear.ui.story

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.story.FakeLife
import fr.timothesandt.pixelyear.story.FakeYear
import fr.timothesandt.pixelyear.story.Scene
import fr.timothesandt.pixelyear.story.StoryTopics
import fr.timothesandt.pixelyear.ui.recap.scoreColor
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.YearMonth

/** Les dessins des récaps de mois et « depuis le début » : ils se dessinent vraiment, et se lisent à voix haute. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScopeScenesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private fun draw(topics: StoryTopics, id: String, spoken: String): Bitmap {
        val topic = checkNotNull(topics.topic(id))
        val recap: YearRecap = topics.recap
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            PixelYearTheme(dark = false) {
                val colors = neutralColors()
                Column(Modifier.fillMaxSize().background(colors.background).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    SceneView(topic.scene, recap, StoryClock(0f, still = true), colors)
                    Facts(topic.facts, StoryClock(0f, still = true), colors)
                }
            }
        }
        compose.waitForIdle()
        assertEquals(spoken, 1, compose.onAllNodes(hasContentDescription(spoken, substring = true)).fetchSemanticsNodes().size)
        val view = controller.get().window.decorView
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }.also { controller.pause().stop().destroy() }
    }

    private fun Bitmap.has(score: Int): Boolean = scoreColor(score).toArgb().let { color -> (0 until height).any { y -> (0 until width).any { x -> getPixel(x, y) == color } } }

    @Test
    fun `le mois en pixels`() {
        val may = StoryTopics.of(YearMonth.of(2026, 5), FakeYear.full().recap)
        val image = draw(may, "graphique:mensuel:pixels", "Mai 2026")
        may.recap.days.values.mapNotNull { it.score }.distinct().forEach { assertTrue(Score.format(it), image.has(it)) }
    }

    @Test
    fun `deux et dix annees en pixels, puis cote a cote`() {
        listOf(2, 10).forEach { count ->
            val all = StoryTopics.of(FakeLife.of(count))
            assertTrue(draw(all, "graphique:tout:pixels", "${2022 + count}, 36").has(all.recap.days.values.first { it.score != null }.score!!))
            draw(all, "graphique:tout:annees", (checkNotNull(all.topic("graphique:tout:annees")).scene as Scene.Bars).rows.last().let { "${it.name}, ${it.value}" })
        }
    }
}
