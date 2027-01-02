package fr.timothesandt.pixelyear.ui.story

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import fr.timothesandt.pixelyear.ui.recap.rememberRecap
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate

/** [year] en stories plein écran. [onPage] : la page complète du récap. */
@Composable
fun StoryScreen(year: Int, today: LocalDate, onOpenDay: (date: LocalDate, rated: Boolean) -> Unit, onPage: () -> Unit, onClose: () -> Unit) {
    // Avant le chargement : sinon perdus à une rotation.
    var place by rememberSaveable { mutableIntStateOf(0) }
    // La story elle-même : si une journée corrigée en retire une autre, on retrouve celle-ci.
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    var stopped by rememberSaveable { mutableStateOf(false) }
    var elapsed by rememberSaveable { mutableFloatStateOf(0f) }
    var detail by rememberSaveable { mutableStateOf(false) }
    // Le lieu où l'on est dans la page de détail, au retour d'une journée.
    val kept = rememberSaveableStateHolder()

    val recap = rememberRecap(year, today, withPlaces = true)
    val data = rememberStories(recap)
    val comfort = rememberComfort()
    val stories = data?.telling?.stories.orEmpty()
    if (recap == null || stories.isEmpty()) {
        Box(Modifier.fillMaxSize().background(PixelYearTheme.colors.background))
        // Plus assez de jours : il n'y a rien à jouer.
        if (data != null) LaunchedEffect(Unit) { onClose() }
        return
    }
    val index = stories.indexOfFirst { it.key == shown }.takeIf { it >= 0 } ?: place.coerceIn(stories.indices)
    val story = stories[index]
    val still = comfort.still || comfort.spoken
    val clock = remember(story.key, still) { StoryClock(elapsed, still) }
    val controls = object : StoryControls {
        override val index = index
        override val paused = stopped
        override val clock = clock
        override fun move(by: Int) {
            val to = (index + by).coerceIn(stories.indices)
            if (to == index) return
            place = to
            shown = stories[to].key
            elapsed = 0f
            stopped = false
        }

        override fun pause(stop: Boolean) {
            stopped = stop
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        // Rotation, autre app ou journée ouverte : la même story, arrêtée où elle en était.
        shown = story.key
        place = index
        elapsed = clock.elapsed
        stopped = true
    }
    if (detail) {
        fun back() {
            kept.removeState(story.key)
            detail = false
        }
        BackHandler(onBack = ::back)
        kept.SaveableStateProvider(story.key) { StoryDetailPage(story, recap, onOpenDay, ::back) }
    } else {
        StoryPlayer(
            requireNotNull(data).telling, data.correctedFrom, recap, controls, comfort,
            onDetail = {
                // Figée telle quelle : elle reprend au retour.
                shown = story.key
                elapsed = clock.elapsed
                detail = true
            },
            onPage, onClose,
        )
    }
}
