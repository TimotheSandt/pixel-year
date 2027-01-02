package fr.timothesandt.pixelyear.ui.story

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.ReportAuthor
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.RecapEntity
import fr.timothesandt.pixelyear.data.scored
import fr.timothesandt.pixelyear.domain.RecapScope
import fr.timothesandt.pixelyear.report.ReportWriter
import fr.timothesandt.pixelyear.report.withCurrentPhrases
import fr.timothesandt.pixelyear.story.KeptText
import fr.timothesandt.pixelyear.story.StoryTopics
import fr.timothesandt.pixelyear.story.Telling
import fr.timothesandt.pixelyear.story.classic
import fr.timothesandt.pixelyear.story.tell
import fr.timothesandt.pixelyear.ui.recap.rememberRecap
import fr.timothesandt.pixelyear.ui.year.yearViewModel
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [written] : une IA a écrit sur cette année, même si ses phrases sont masquées ou inutilisables. [correctedFrom] : le jour où a été
 * écrit un texte que la personne a corrigé depuis. Plus rien ne compare ses chiffres à ceux d'aujourd'hui : il faut le dire.
 */
class StoryData(val topics: StoryTopics, val telling: Telling, val written: Boolean, val correctedFrom: LocalDate? = null)

/**
 * Les stories de [recap], avec les phrases de l'IA si la personne en a gardé et les veut. Nul tant que tout n'est pas lu.
 * Le texte gardé est relu par [tell] à chaque fois : une journée corrigée depuis peut rendre une phrase fausse.
 */
@Composable
fun rememberStories(recap: YearRecap?): StoryData? {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    if (recap == null) return null
    val phrases by app.settings.aiPhrases.collectAsStateWithLifecycle()
    val writer by app.reports.writer.collectAsStateWithLifecycle()
    val (from, kept) = (rememberTopics(recap) ?: return null) to (rememberReport("${recap.year}") ?: return null).first()
    // IA coupée : ce qu'elle a écrit reste gardé, sans se montrer.
    return rememberTold(from, kept, phrases && writer != ReportWriter.NOBODY)
}

/** Le récap gardé de la portée [key] (`RecapScope.key`). Nul tant qu'il n'est pas lu ; nul dans la liste s'il n'y en a pas. */
@Composable
internal fun rememberReport(key: String): List<RecapEntity?>? {
    val dao = (LocalContext.current.applicationContext as PixelYearApplication).database.reportDao()
    val report by produceState<List<RecapEntity?>?>(null, key) { dao.observe(key).collect { value = listOf(it) } }
    return report
}

/** Les stories de [from], avec ou sans l'IA. Le contrôle relit tous les textes cités : hors du fil de l'écran. */
@Composable
internal fun rememberTold(from: StoryTopics, kept: RecapEntity?, withAi: Boolean): StoryData? {
    val told by produceState<StoryData?>(null, from, kept, withAi) {
        value = withContext(Dispatchers.Default) {
            StoryData(from, if (kept != null && withAi) from.tell(kept) else from.classic(), written = kept != null, kept?.writtenOn?.takeIf { kept.edited && withAi })
        }
    }
    return told
}

/** Ce dont [about] peut parler. Nul tant que tout n'est pas lu. */
@Composable
fun rememberTopics(about: RecapScope, today: LocalDate): StoryTopics? = when (about) {
    is RecapScope.Year -> rememberRecap(about.year, today, withPlaces = true)?.let { rememberTopics(it) }
    is RecapScope.Month -> rememberMonth(about, today)
    RecapScope.All -> rememberAll(today)
}

@Composable
private fun rememberMonth(about: RecapScope.Month, today: LocalDate): StoryTopics? {
    val recap = rememberRecap(about.month.year, today, withPlaces = true)
    val before by yearViewModel(about.month.year - 1).source.collectAsStateWithLifecycle()
    val topics by produceState<StoryTopics?>(null, about, recap, before) {
        val (from, last) = (recap ?: return@produceState) to (before ?: return@produceState)
        value = withContext(Dispatchers.Default) { StoryTopics.of(about.month, from, last.copy(today = LocalDate.of(about.month.year - 1, 12, 31)).data(null).days.values.toList().scored()) }
    }
    return topics
}

/** Toutes les années, relues à chaque changement du journal. */
@Composable
private fun rememberAll(today: LocalDate): StoryTopics? {
    val recaps = (LocalContext.current.applicationContext as PixelYearApplication).recaps
    val topics by produceState<StoryTopics?>(null, today) { recaps.changes.collect { value = recaps.topics(RecapScope.All) } }
    return topics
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

/**
 * Un récap gardé. Corrigé par la personne, ses mots sont les siens. Écrit par l'IA du téléphone, `PageCheck` l'a relu mot à mot :
 * il reste à voir si ses chiffres sont encore ceux d'aujourd'hui. Un ancien rapport de cette IA n'a pas été relu pour des stories.
 */
internal fun StoryTopics.tell(kept: RecapEntity): Telling = when {
    kept.edited -> tell(kept.text, trusted = true)
    kept.author == ReportAuthor.PHONE && KeptText.read(kept.text) != null -> tell(withCurrentPhrases(kept.text), trusted = true)
    else -> tell(kept.text)
}
