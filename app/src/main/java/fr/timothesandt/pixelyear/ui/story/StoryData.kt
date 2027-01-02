package fr.timothesandt.pixelyear.ui.story

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.YearReportEntity
import fr.timothesandt.pixelyear.data.scored
import fr.timothesandt.pixelyear.story.StoryTopics
import fr.timothesandt.pixelyear.story.Telling
import fr.timothesandt.pixelyear.story.classic
import fr.timothesandt.pixelyear.story.tell
import fr.timothesandt.pixelyear.ui.year.yearViewModel
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [written] : une IA a écrit sur cette année, même si ses phrases sont masquées ou inutilisables. */
class StoryData(val topics: StoryTopics, val telling: Telling, val written: Boolean)

/**
 * Les stories de [recap], avec les phrases de l'IA si la personne en a gardé et les veut. Nul tant que tout n'est pas lu.
 * Le texte gardé est relu par [tell] à chaque fois : une journée corrigée depuis peut rendre une phrase fausse.
 */
@Composable
fun rememberStories(recap: YearRecap?): StoryData? {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    if (recap == null) return null
    val aiPhrases by app.settings.aiPhrases.collectAsStateWithLifecycle()
    // Nul dans la liste : lu, et il n'y en a pas.
    val report by produceState<List<YearReportEntity?>?>(null, recap.year) { app.database.reportDao().observe(recap.year).collect { value = listOf(it) } }
    val (from, kept) = (rememberTopics(recap) ?: return null) to (report ?: return null).first()
    return remember(from, kept, aiPhrases) {
        StoryData(from, if (kept != null && aiPhrases) from.tell(kept) else from.classic(), written = kept != null)
    }
}

/** Ce dont l'année de [recap] peut parler. Nul tant que tout n'est pas lu. */
@Composable
fun rememberTopics(recap: YearRecap): StoryTopics? {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    val before by yearViewModel(recap.year - 1).source.collectAsStateWithLifecycle()
    val sleep by app.settings.sleep.collectAsStateWithLifecycle()
    val topics by produceState<StoryTopics?>(null, recap, before, sleep.categoryId) {
        val last = before ?: return@produceState
        // Une année finie, lue comme telle : aucun de ses jours n'est à venir.
        value = withContext(Dispatchers.Default) { StoryTopics.of(recap, sleep.categoryId, last.copy(today = LocalDate.of(recap.year - 1, 12, 31)).data(null).days.values.toList().scored()) }
    }
    return topics
}

/** Un récap gardé. Corrigé par la personne, ou relu mot à mot par `PageCheck` : ses phrases ne sont plus à contrôler. */
internal fun StoryTopics.tell(kept: YearReportEntity) = tell(kept.text, trusted = kept.edited || kept.author == ReportAuthor.PHONE)
