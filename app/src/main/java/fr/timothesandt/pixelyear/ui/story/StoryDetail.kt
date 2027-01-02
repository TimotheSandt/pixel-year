package fr.timothesandt.pixelyear.ui.story

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.story.Scene
import fr.timothesandt.pixelyear.story.StoryDetail
import fr.timothesandt.pixelyear.story.YearStory
import fr.timothesandt.pixelyear.story.detailOf
import fr.timothesandt.pixelyear.story.isOfTag
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.recap.DayRow
import fr.timothesandt.pixelyear.ui.recap.Muted
import fr.timothesandt.pixelyear.ui.recap.days
import fr.timothesandt.pixelyear.ui.recap.monthName
import fr.timothesandt.pixelyear.ui.recap.scoreColor
import fr.timothesandt.pixelyear.ui.recap.spoken
import fr.timothesandt.pixelyear.ui.theme.PixelShape
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.LocalDate

/** Ce qu'il y a derrière une story : ses jours mois par mois, les tags qui y reviennent, et chacun d'eux à ouvrir. */
@Composable
internal fun StoryDetailPage(story: YearStory, recap: YearRecap, onOpenDay: (LocalDate, Boolean) -> Unit, onBack: () -> Unit) {
    val detail = remember(story, recap) { recap.detailOf(story) }
    Column(Modifier.fillMaxSize().background(PixelYearTheme.colors.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 20.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Column(Modifier.weight(1f)) {
                Text(story.title ?: stringResource(R.string.story_by_ai), Modifier.semantics { heading() }, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                Muted(stringResource(R.string.story_detail_of))
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp)) {
            val phrase = when (story) {
                is YearStory.Classic -> story.phrase
                is YearStory.Written -> story.text
                is YearStory.Closing -> null
            }
            if (phrase != null) item { AiPhrase(phrase, PixelYearTheme.colors.text, MaterialTheme.typography.bodyLarge.fontSize.value, Modifier.padding(bottom = 20.dp)) }
            if (story is YearStory.Written) {
                // Ce que l'app a calculé et ce que la personne a écrit, à côté de ce que l'IA en a compris.
                val (words, figures) = story.support.partition { it.words != null }
                if (figures.isNotEmpty()) item { Heading(stringResource(R.string.story_findings)) }
                items(figures) { Text(it.text, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium) }
                if (words.isNotEmpty()) item { Heading(stringResource(R.string.story_words)) }
                items(words) { finding ->
                    val date = finding.dates.firstOrNull() ?: return@items
                    val (_, head, _, text) = finding.words ?: return@items
                    Column(
                        Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.recap_open_day)) { onOpenDay(date, recap.days[date]?.score != null) }.heightIn(min = 48.dp).padding(vertical = 8.dp),
                    ) {
                        Muted(head)
                        Text("« $text »", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (detail.months.count { it.days > 0 } > 1) item { MonthByMonth(detail) }
            if (detail.years.isNotEmpty()) {
                item { Heading(stringResource(R.string.story_years)) }
                items(detail.years.toList()) { (year, there) -> TileRow(Scene.Tile(there.average, "$year", days(there.days)), Modifier.padding(vertical = 6.dp), neutralColors()) }
            }
            if (detail.tags.isNotEmpty()) {
                item { Heading(stringResource(if (story is YearStory.Classic && story.topic.isOfTag) R.string.story_other_tags else R.string.story_tags)) }
                items(detail.tags) { (tag, average, count) -> TileRow(Scene.Tile(average, tag.name, days(count)), Modifier.padding(vertical = 6.dp), neutralColors()) }
            }
            item { Heading(stringResource(R.string.story_days, days(detail.dates.size))) }
            items(detail.dates, key = { "$it" }) { date ->
                val day = recap.days[date]
                DayRow(date, day?.score, day?.reason, withYear = detail.years.isNotEmpty()) { onOpenDay(date, day?.score != null) }
            }
            if (detail.tags.isNotEmpty()) item { Muted(stringResource(R.string.recap_tags_warning), Modifier.padding(top = 16.dp)) }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 20.dp, bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)

/** La hauteur compte les jours, la couleur est leur moyenne. */
@Composable
private fun MonthByMonth(detail: StoryDetail) = Column {
    Heading(stringResource(R.string.recap_months))
    val most = detail.months.maxOf { it.days }
    val spoken = detail.months.withIndex().filter { it.value.days > 0 }.map { (i, it) -> monthName(i + 1) + " " + days(it.days) + it.average?.let { average -> ", ${Score.format(average)}" }.orEmpty() }.joinToString(". ")
    Row(Modifier.fillMaxWidth().spoken(spoken), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
        detail.months.forEachIndexed { i, month ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                PixelText("${month.days}", 20.dp, PixelYearTheme.colors.text)
                Spacer(Modifier.fillMaxWidth().height((80.dp * (month.days / most.toFloat())).coerceAtLeast(2.dp)).background(month.average?.let(::scoreColor) ?: PixelYearTheme.colors.line, PixelShape))
                PixelText(monthName(i + 1).take(1).uppercase(), 16.dp, PixelYearTheme.colors.mutedText)
            }
        }
    }
    Muted(stringResource(R.string.story_months_note), Modifier.padding(top = 10.dp))
}
