package fr.timothesandt.pixelyear.ui.recap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.TagPortrait
import fr.timothesandt.pixelyear.data.YearRecap
import fr.timothesandt.pixelyear.data.shiftText
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.TagGap
import fr.timothesandt.pixelyear.domain.TagPeak
import fr.timothesandt.pixelyear.ui.photo.PhotoStrip
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

/** Combien d'éléments d'une longue liste avant « Voir les autres ». */
internal const val SHOWN = 5

@Composable
internal fun MoreButton(all: Boolean, hidden: Int, onClick: () -> Unit) = TextButton(onClick, contentPadding = PaddingValues(vertical = 12.dp)) {
    Text(if (all) stringResource(R.string.recap_less) else stringResource(R.string.recap_more, hidden))
}

/** Les premiers de [items], et un bouton pour les autres. */
@Composable
private fun <T> Several(items: List<T>, row: @Composable (T) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    Column {
        (if (all) items else items.take(SHOWN)).forEach { row(it) }
        if (items.size > SHOWN) MoreButton(all, items.size - SHOWN) { all = !all }
    }
}

@Composable
internal fun days(count: Int): String = pluralStringResource(R.plurals.recap_days, count, count)

/** « + 1,2 point ». */
internal fun signed(gap: TagGap): String = (if (gap.gap < 0) "− " else "+ ") + French.points(gap.size)

@Composable
internal fun gapDetail(gap: TagGap): String = stringResource(R.string.recap_tag_gap_days, Score.format(gap.with), days(gap.days), Score.format(gap.without), days(gap.others))

private fun spokenMonths(months: List<Int>): String =
    months.mapIndexedNotNull { i, count -> if (count == 0) null else "${monthName(i + 1)} $count" }.joinToString()

/** Les journées avec un tag à côté de celles sans lui, sur la note puis sur chaque catégorie. */
@Composable
internal fun TagGaps(page: RecapPage.TagPortraits, gaps: RecapPage.Tags?, onOpen: (DayGroup) -> Unit) {
    gaps?.let { Told(it) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val all = gaps?.let { it.better + it.worse }.orEmpty().sortedByDescending { it.second.gap }
        Muted(stringResource(R.string.recap_tags_warning) + if (all.isNotEmpty()) " " + stringResource(R.string.recap_tags_axis) else "")
        if (all.isEmpty()) {
            Muted(stringResource(R.string.recap_tags_no_gap, "${RecapRules.TAG_DAYS}"))
        } else {
            val reach = reach(all.map { it.second })
            // Les plus grands écarts d'abord choisis, puis rangés du meilleur au moins bon.
            val order = all.sortedByDescending { it.second.size }
            Several(order.take(SHOWN).sortedByDescending { it.second.gap } + order.drop(SHOWN)) { (tag, gap) -> GapRow(tag.name, gap, reach) { onOpen(DayGroup.WithTag(tag.id)) } }
        }
        if (page.onCategories.isNotEmpty()) {
            Section(stringResource(R.string.recap_tags_categories)) {
                val reach = reach(page.onCategories.map { it.second.gap })
                Several(page.onCategories) { (tag, effect) ->
                    GapRow(stringResource(R.string.recap_tag_on_category, effect.category?.name.orEmpty(), tag.name), effect.gap, reach) { onOpen(DayGroup.WithTag(tag.id)) }
                }
            }
        }
        if (all.isNotEmpty() || page.onCategories.isNotEmpty()) Muted(stringResource(R.string.recap_tags_rule, "${RecapRules.TAG_DAYS}"))
    }
}

/** L'écart qui atteint le bord : un point au moins, pour qu'un petit écart ne paraisse pas immense. */
internal fun reach(gaps: List<TagGap>): Int = gaps.maxOf { it.size }.coerceAtLeast(10)

@Composable
internal fun TagPairs(page: RecapPage.TagPortraits, onOpen: (DayGroup) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        page.pairs.take(MOST_PAIRS).forEach { pair ->
            Pill(stringResource(R.string.recap_pair, pair.first.name, pair.second.name), pluralStringResource(R.plurals.recap_days_together, pair.dates.size, pair.dates.size)) {
                onOpen(DayGroup.WithPair(pair.first.id, pair.second.id))
            }
        }
    }

private const val MOST_PAIRS = 8

/** Combien de jours pour chaque tag, et quand dans l'année. */
@Composable
internal fun TagUses(page: RecapPage.TagPortraits, onOpen: (DayGroup) -> Unit) {
    Told(page)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Muted(stringResource(R.string.recap_tags_most_note))
        val most = page.portraits.maxOf { it.months.max() }
        Several(page.portraits) { portrait ->
            val count = days(portrait.days)
            TagRow(portrait.tag.name, count, portrait.months, most, "${portrait.tag.name}, $count. ${spokenMonths(portrait.months)}") { onOpen(DayGroup.WithTag(portrait.tag.id)) }
        }
    }
}

/** Les tags qui reviennent dans les journées les mieux notées, ou les moins bien. */
@Composable
internal fun PeakTags(title: Int, peak: TagPeak, recap: YearRecap, onOpenDays: () -> Unit, onOpen: (DayGroup) -> Unit) {
    val (size, rated) = peak.dates.size to recap.days.values.count { it.score != null }
    Column {
        FactRow(stringResource(title, size, Score.format(peak.limit)), stringResource(R.string.recap_peak_tags), onOpenDays)
        peak.tags.forEach { share ->
            val tag = recap.pageOf<RecapPage.TagPortraits>()?.of(share.tag)?.tag ?: return@forEach
            val (here, everywhere) = stringResource(R.string.recap_peak_share, share.days, size) to stringResource(R.string.recap_peak_all, share.all, rated)
            BarRow(tag.name, here, everywhere, share.days.toFloat() / size, PixelYearTheme.colors.mutedText, "${tag.name}, $here, $everywhere") { onOpen(DayGroup.WithTag(tag.id)) }
        }
    }
}

/** Un tag à la loupe, au-dessus de ses journées. */
@Composable
internal fun Portrait(portrait: TagPortrait, recap: YearRecap, actions: Actions, onOpenPhoto: (Int) -> Unit, onEverything: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section(stringResource(R.string.recap_tag_scores), stringResource(R.string.recap_tags_warning).takeIf { portrait.effects.isNotEmpty() }) {
            val global = portrait.effects.find { it.category == null }
            val solid = portrait.effects.filter { it.solid && it.category != null }
            if (global == null) {
                Muted(stringResource(R.string.recap_tag_few, "${RecapRules.TAG_DAYS}"))
            } else {
                val reach = reach(solid.map { it.gap } + global.gap)
                GapRow(stringResource(R.string.recap_tag_global), global.gap, reach, sure = global.solid, onOpen = null)
                if (!global.solid) Muted(stringResource(R.string.recap_tag_unsure))
                solid.forEach { GapRow(it.category?.name.orEmpty(), it.gap, reach, onOpen = null) }
            }
        }
        Section(stringResource(R.string.recap_tag_year), portrait.shiftText()?.let { French.sentence(it) + "." }) {
            Pixels(recap, actions, portrait.dates.toSet())
            MonthColumns(portrait.months, portrait.months.max(), 48, Modifier.padding(top = 8.dp).spoken(spokenMonths(portrait.months)))
            MonthLetters()
        }
        if (portrait.photos.isNotEmpty()) {
            Section(stringResource(R.string.recap_tag_photos)) { PhotoStrip(portrait.photos.map { ShownPhoto(it.photo) }, onOpen = onOpenPhoto) }
        }
        val best = portrait.dates.mapNotNull { date -> recap.days[date]?.score?.let { date to it } }.sortedByDescending { it.second }.take(BEST_DAYS)
        // Avec si peu de jours, la liste entière suffit.
        if (portrait.days > 2 * BEST_DAYS && best.isNotEmpty()) {
            Section(stringResource(R.string.recap_tag_best)) {
                Column { best.forEach { (date, score) -> DayRow(date, score, recap.days[date]?.reason) { actions.day(date, true) } } }
            }
        }
        if (portrait.with.isNotEmpty()) {
            Section(stringResource(R.string.recap_tag_with)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // La paire garde l'ordre où le récap l'a rangée.
                    val pairs = recap.pageOf<RecapPage.TagPortraits>()?.pairs.orEmpty().filter { portrait.tag in listOf(it.first, it.second) }
                    pairs.take(MOST_PAIRS).forEach { pair ->
                        val other = if (pair.first == portrait.tag) pair.second else pair.first
                        Pill(other.name, pluralStringResource(R.plurals.recap_days_together, pair.dates.size, pair.dates.size)) { actions.group(DayGroup.WithPair(pair.first.id, pair.second.id)) }
                    }
                }
            }
        }
        TextButton(onClick = onEverything, contentPadding = PaddingValues(vertical = 12.dp)) { Text(stringResource(R.string.recap_tag_everything)) }
        Text(stringResource(R.string.recap_tag_days), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    }
}

private const val BEST_DAYS = 3
