package fr.timothesandt.pixelyear.ui.recap

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.DatedPhoto
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.domain.DayPart
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.MoodLevel
import fr.timothesandt.pixelyear.domain.PlaceRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.ui.components.BackButton
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.components.label
import fr.timothesandt.pixelyear.ui.components.moodWord
import fr.timothesandt.pixelyear.ui.fullLabel
import java.time.LocalDate

internal val DayPart.label: Int get() = when (this) {
    DayPart.MORNING -> R.string.recap_part_morning
    DayPart.AFTERNOON -> R.string.recap_part_afternoon
    DayPart.EVENING -> R.string.recap_part_evening
    DayPart.NIGHT -> R.string.recap_part_night
}

@Composable
internal fun MoodLevel.range(): String = stringResource(R.string.recap_level_range, Score.format(scores.first), Score.format(scores.last))

/** Ce que les journées de [group] ont en commun. */
@Composable
private fun titleOf(group: DayGroup, count: Int, recap: YearRecap): String {
    val portraits = recap.pageOf<RecapPage.TagPortraits>()
    return when (group) {
        is DayGroup.InMonth -> French.sentence(monthName(group.month))
        is DayGroup.OnWeekday -> French.sentence(French.weekday(group.day))
        is DayGroup.InPart -> stringResource(group.part.label)
        is DayGroup.AtLevel -> "${stringResource(group.level.label)}, ${group.level.range()}"
        is DayGroup.WithTag -> portraits?.of(group.id)?.tag?.name.orEmpty()
        is DayGroup.WithPair -> portraits?.let { stringResource(R.string.recap_pair, it.of(group.first)?.tag?.name.orEmpty(), it.of(group.second)?.tag?.name.orEmpty()) }.orEmpty()
        is DayGroup.InCategory -> recap.pageOf<RecapPage.Categories>()?.evolutions?.find { it.first.id == group.id }?.first?.name.orEmpty()
        is DayGroup.NearCity -> stringResource(R.string.recap_city, PlaceRules.of(group.city))
        DayGroup.Best -> portraits?.best?.let { stringResource(R.string.recap_peak_best, it.dates.size, Score.format(it.limit)) }.orEmpty()
        DayGroup.Worst -> portraits?.worst?.let { stringResource(R.string.recap_peak_worst, it.dates.size, Score.format(it.limit)) }.orEmpty()
        DayGroup.GoodStreak -> "${days(count)} ${stringResource(R.string.recap_streak_good)}"
        DayGroup.RatedStreak -> "${days(count)} ${stringResource(R.string.recap_streak_rated)}"
    }
}

/** Les journées derrière un chiffre, mois par mois ; pour un tag, d'abord ce que l'année dit de lui. */
@Composable
internal fun GroupScreen(
    group: DayGroup,
    found: GroupDays,
    recap: YearRecap,
    onOpenDay: (LocalDate, Boolean) -> Unit,
    onOpenPhoto: (DatedPhoto) -> Unit,
    onOpenTag: (Long) -> Unit,
    onOpen: (DayGroup) -> Unit,
    onBack: () -> Unit,
) {
    val categories = recap.pageOf<RecapPage.Categories>()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(titleOf(group, found.dates.size, recap), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item {
                val count = days(found.dates.size)
                val average = found.average?.let { stringResource(if (group is DayGroup.InPart) R.string.recap_moments_average else R.string.recap_average_of, Score.format(it)) }
                // Une journée avec le tag peut n'avoir aucune note : la moyenne dit alors sur combien elle porte.
                val rated = found.dates.count { it in found.scores }
                val on = if (rated < found.dates.size && average != null) " (${pluralStringResource(R.plurals.recap_days_rated, rated, rated)})" else ""
                Muted(listOfNotNull(count, average).joinToString(" · ") + on)
            }
            found.portrait?.let { portrait ->
                item {
                    val pairs = recap.pageOf<RecapPage.TagPortraits>()?.pairs.orEmpty()
                    Portrait(portrait, onOpen, { onOpenPhoto(portrait.photos[it]) }, { onOpenTag(portrait.tag.id) }) { other ->
                        // La paire garde l'ordre où le récap l'a rangée.
                        pairs.first { setOf(it.first.id, it.second.id) == setOf(other, portrait.tag.id) }.let { DayGroup.WithPair(it.first.id, it.second.id) }
                    }
                }
            }
            if (group is DayGroup.InCategory) {
                val effects = recap.pageOf<RecapPage.TagPortraits>()?.onCategories.orEmpty().filter { it.second.category?.id == group.id }
                if (effects.isNotEmpty() && categories != null) {
                    item {
                        Section(stringResource(R.string.recap_tags_gaps), stringResource(R.string.recap_tags_warning)) {
                            GapLegend(effects.first().second.gap.with)
                            effects.forEach { (tag, effect) -> GapRow(tag.name, signed(effect.gap), gapDetail(effect.gap), effect.gap) { onOpen(DayGroup.WithTag(tag.id)) } }
                        }
                    }
                }
            }
            found.dates.groupBy { it.monthValue }.forEach { (month, dates) ->
                if (group !is DayGroup.InMonth) {
                    item(key = "month-$month") {
                        Text(
                            French.sentence(monthName(month)) + " · " + days(dates.size),
                            Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
                items(dates, key = { "$it" }) { date ->
                    val day = recap.days[date]
                    DayRow(date, found.scores[date], day?.reason) { onOpenDay(date, day?.score != null) }
                }
            }
        }
    }
}

@Composable
private fun DayRow(date: LocalDate, score: Int?, reason: String?, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.recap_open_day), onClick = onOpen).heightIn(min = 60.dp).padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    ScoreTile(score, 48.dp, 30.dp)
    Column(Modifier.weight(1f)) {
        Muted(date.fullLabel())
        Text(
            reason?.takeIf { it.isNotBlank() }?.let { "« ${it.trim()} »" } ?: score?.let { moodWord(it) } ?: stringResource(R.string.day_not_rated),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
