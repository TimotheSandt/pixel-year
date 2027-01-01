package fr.timothesandt.pixelyear.domain

import java.time.LocalDate

/** Ce qui peut s'être passé quelque part. Pour un même jour, dans cet ordre. */
enum class ZoneKind { PERIOD, DAY, MOMENT, MEDIA }

/**
 * Quelque chose de situé : une journée, un moment, une période, une photo ou une vidéo. [id] : sa date, son numéro ou son
 * fichier. [places] : partout où il s'est passé. [date] : son jour, le dernier pour une période, nul pour une photo de
 * période sans date. [time] : son ordre dans la journée. [text] : les mots de la personne, tels quels.
 */
data class ZoneEntry(
    val kind: ZoneKind,
    val id: String,
    val date: LocalDate?,
    val places: List<Place>,
    val years: IntRange,
    val time: Int = 0,
    val memorable: Boolean = false,
    val text: String? = null,
) {
    val key: String get() = "$kind/$id"
}

/** Ce qu'une partie de la carte contient, du plus récent au plus ancien. */
class Zone(val entries: List<ZoneEntry>) {
    private val counts = entries.groupingBy { it.kind }.eachCount()
    fun count(kind: ZoneKind): Int = counts[kind] ?: 0
}

object ZoneRules {
    private val order: Comparator<ZoneEntry> = compareByDescending(nullsFirst<LocalDate>()) { entry: ZoneEntry -> entry.date }
        .thenBy { it.kind }.thenByDescending { it.time }.thenBy { it.id }

    fun sorted(entries: List<ZoneEntry>): List<ZoneEntry> = entries.sortedWith(order)

    /** Ce qui s'est passé dans [bounds], même en partie. [all] est déjà trié. */
    fun inside(all: List<ZoneEntry>, bounds: MapBounds, year: Int? = null): Zone =
        Zone(all.filter { entry -> (year == null || year in entry.years) && entry.places.any { it in bounds } })
}
