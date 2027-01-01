package fr.timothesandt.pixelyear.ui.recap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.unit.dp
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.data.RecapPage
import fr.timothesandt.pixelyear.data.TagPortrait
import fr.timothesandt.pixelyear.data.shiftText
import fr.timothesandt.pixelyear.domain.French
import fr.timothesandt.pixelyear.domain.RecapRules
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.TagGap
import fr.timothesandt.pixelyear.domain.TagPeak
import fr.timothesandt.pixelyear.ui.components.ScoreTile
import fr.timothesandt.pixelyear.ui.photo.PhotoStrip
import fr.timothesandt.pixelyear.ui.photo.ShownPhoto
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme

private const val SHOWN = 5

/** Les premiers de [items], et un bouton pour les autres. */
@Composable
private fun <T> Several(items: List<T>, row: @Composable (T) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    Column {
        (if (all) items else items.take(SHOWN)).forEach { row(it) }
        if (items.size > SHOWN) {
            TextButton(onClick = { all = !all }, contentPadding = PaddingValues(vertical = 12.dp)) { Text(if (all) stringResource(R.string.recap_less) else stringResource(R.string.recap_more, items.size - SHOWN)) }
        }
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

/** Ce que les tags disent de l'année : d'abord lesquels, puis avec quelles notes, puis entre eux. */
@Composable
internal fun Tags(page: RecapPage.TagPortraits, gaps: RecapPage.Tags?, rated: Int, onOpen: (DayGroup) -> Unit) {
    Section(stringResource(R.string.recap_tags_most), stringResource(R.string.recap_tags_most_note)) {
        val most = page.portraits.maxOf { it.months.max() }
        Several(page.portraits) { portrait ->
            val count = days(portrait.days)
            TagRow(portrait.tag.name, count, portrait.months, most, "${portrait.tag.name}, $count. ${spokenMonths(portrait.months)}") { onOpen(DayGroup.WithTag(portrait.tag.id)) }
        }
    }
    val compared = page.portraits.any { it.effects.isNotEmpty() }
    if (compared) {
        Section(stringResource(R.string.recap_tags_gaps), stringResource(R.string.recap_tags_warning)) {
            val all = gaps?.let { it.better + it.worse }.orEmpty().sortedByDescending { it.second.size }
            if (all.isEmpty()) {
                Muted(stringResource(R.string.recap_tags_no_gap, "${RecapRules.TAG_DAYS}"))
            } else {
                GapLegend(all.first().second.with)
                Several(all) { (tag, gap) -> GapRow(tag.name, signed(gap), gapDetail(gap), gap) { onOpen(DayGroup.WithTag(tag.id)) } }
            }
        }
        if (page.onCategories.isNotEmpty()) {
            Section(stringResource(R.string.recap_tags_categories)) {
                Several(page.onCategories) { (tag, effect) ->
                    GapRow(stringResource(R.string.recap_tag_on_category, effect.category?.name.orEmpty(), tag.name), signed(effect.gap), gapDetail(effect.gap), effect.gap) { onOpen(DayGroup.WithTag(tag.id)) }
                }
            }
        }
        if (gaps != null || page.onCategories.isNotEmpty()) Muted(stringResource(R.string.recap_tags_rule, "${RecapRules.TAG_DAYS}"))
    }
    if (page.pairs.isNotEmpty()) {
        Section(stringResource(R.string.recap_tags_pairs)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                page.pairs.take(MOST_PAIRS).forEach { pair ->
                    Pill(stringResource(R.string.recap_pair, pair.first.name, pair.second.name), pluralStringResource(R.plurals.recap_days_together, pair.dates.size, pair.dates.size)) {
                        onOpen(DayGroup.WithPair(pair.first.id, pair.second.id))
                    }
                }
            }
        }
    }
    if (page.best != null || page.worst != null) {
        Section(stringResource(R.string.recap_tags_peaks)) {
            page.best?.let { Peak(R.string.recap_peak_best, it, page, rated, { onOpen(DayGroup.Best) }, onOpen) }
            page.worst?.let { Peak(R.string.recap_peak_worst, it, page, rated, { onOpen(DayGroup.Worst) }, onOpen) }
        }
    }
}

private const val MOST_PAIRS = 8

@Composable
private fun Peak(title: Int, peak: TagPeak, page: RecapPage.TagPortraits, rated: Int, onOpenDays: () -> Unit, onOpen: (DayGroup) -> Unit) {
    val size = peak.dates.size
    FactRow(stringResource(title, size, Score.format(peak.limit)), stringResource(R.string.recap_see_days), onOpenDays) { ScoreTile(peak.limit, 44.dp, 28.dp) }
    peak.tags.forEach { share ->
        val tag = page.of(share.tag)?.tag ?: return@forEach
        val (here, everywhere) = stringResource(R.string.recap_peak_share, share.days, size) to stringResource(R.string.recap_peak_all, share.all, rated)
        BarRow(tag.name, here, everywhere, share.days.toFloat() / size, PixelYearTheme.colors.mutedText, "${tag.name}, $here, $everywhere") { onOpen(DayGroup.WithTag(tag.id)) }
    }
}

/** Un tag à la loupe, au-dessus de ses journées. */
@Composable
internal fun Portrait(portrait: TagPortrait, onOpen: (DayGroup) -> Unit, onOpenPhoto: (Int) -> Unit, onEverything: () -> Unit, pairKey: (Long) -> DayGroup) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section(stringResource(R.string.recap_tag_year), portrait.shiftText()?.let { French.sentence(it) + "." }) {
            MonthColumns(
                portrait.months, portrait.months.max(), 72,
                Modifier.spoken(spokenMonths(portrait.months)),
            )
            MonthLetters()
        }
        Section(stringResource(R.string.recap_tag_scores), stringResource(R.string.recap_tags_warning).takeIf { portrait.effects.isNotEmpty() }) {
            val global = portrait.effects.find { it.category == null }
            if (global == null) {
                Muted(stringResource(R.string.recap_tag_few, "${RecapRules.TAG_DAYS}"))
            } else {
                GapLegend(global.gap.with)
                GapRow(stringResource(R.string.recap_tag_global), signed(global.gap).takeIf { global.solid }.orEmpty(), gapDetail(global.gap), global.gap, null)
                if (!global.solid) Muted(stringResource(R.string.recap_tag_unsure))
            }
            portrait.effects.filter { it.solid && it.category != null }.forEach { GapRow(it.category?.name.orEmpty(), signed(it.gap), gapDetail(it.gap), it.gap, null) }
        }
        if (portrait.with.isNotEmpty()) {
            Section(stringResource(R.string.recap_tag_with)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    portrait.with.take(MOST_PAIRS).forEach { (other, dates) ->
                        Pill(other.name, pluralStringResource(R.plurals.recap_days_together, dates.size, dates.size)) { onOpen(pairKey(other.id)) }
                    }
                }
            }
        }
        if (portrait.photos.isNotEmpty()) {
            Section(stringResource(R.string.recap_tag_photos)) { PhotoStrip(portrait.photos.map { ShownPhoto(it.photo) }, onOpen = onOpenPhoto) }
        }
        TextButton(onClick = onEverything, contentPadding = PaddingValues(vertical = 12.dp)) { Text(stringResource(R.string.recap_tag_everything)) }
    }
}
