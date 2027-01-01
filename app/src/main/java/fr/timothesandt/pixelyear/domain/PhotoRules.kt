package fr.timothesandt.pixelyear.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Une photo ou une vidéo du téléphone, pas encore ajoutée. [address] sert à l'ouvrir. */
data class LibraryPhoto(
    val address: String,
    /** Prise de vue ; souvent absente d'une photo reçue par messagerie. */
    val takenAt: Instant?,
    /** Arrivée sur le téléphone. */
    val addedAt: Instant,
    /** Marquée comme favorite dans la galerie. Seulement montré : l'app n'y change rien. */
    val favorite: Boolean = false,
    /** Durée d'une vidéo en millisecondes ; nulle pour une photo. */
    val duration: Long? = null,
    /** Taille de l'original, en octets. */
    val size: Long = 0,
    /** Dimensions annoncées par la galerie, sans dire si elle est tournée. Nulles si elle ne les connaît pas. */
    val dimensions: Pair<Int, Int>? = null,
) {
    /** Place que prendra la copie : une vidéo est gardée entière, une photo est réduite. */
    val copySize: Long get() = if (duration != null) size else PhotoRules.copySize(size)

    /** Le moment qui compte pour la proposer : la prise de vue, sinon l'arrivée. */
    val moment: Instant get() = takenAt ?: addedAt
}

/** Ce qu'on propose pour un ou plusieurs jours, de la plus ancienne à la plus récente. */
data class PhotoSuggestions(
    /** Celles de ces jours-là. */
    val during: Map<LocalDate, List<LibraryPhoto>> = emptyMap(),
    /** Des jours suivants : souvent des photos de ces jours-là, reçues plus tard. */
    val nextDays: List<LibraryPhoto> = emptyList(),
)

object PhotoRules {
    /** Jours proposés en plus après le dernier. */
    const val NEXT_DAYS = 7L

    /** Jours cherchés à la fois : une longue période s'affiche au fur et à mesure. */
    private const val WINDOW = 31L

    /** Une copie de photo pèse rarement plus. */
    private const val PHOTO_COPY = 1024L * 1024

    fun copySize(original: Long): Long = minOf(original, PHOTO_COPY)

    /** Dernier jour proposé pour une période finie le [day], compris. */
    fun lastDay(day: LocalDate): LocalDate = day.plusDays(NEXT_DAYS)

    /** Les recherches à faire l'une après l'autre pour [first]..[last] et les jours suivants. Fin non comprise. */
    fun windows(first: LocalDate, last: LocalDate): List<Pair<LocalDate, LocalDate>> {
        val end = lastDay(last).plusDays(1)
        return generateSequence(first) { it.plusDays(WINDOW) }.takeWhile { it < end }
            .map { it to minOf(it.plusDays(WINDOW), end) }.toList()
    }

    /** Une photo prise avant la fin de journée [end] compte pour la veille. */
    fun suggest(photos: List<LibraryPhoto>, first: LocalDate, last: LocalDate, zone: ZoneId, end: DayEnd = DayEnd()): PhotoSuggestions {
        val byDay = photos.sortedBy { it.moment }.groupBy { end.dayOf(it.moment.atZone(zone).toLocalDateTime()) }.toSortedMap()
        return PhotoSuggestions(
            during = byDay.filterKeys { it in first..last },
            nextDays = byDay.filterKeys { it > last && it <= lastDay(last) }.values.flatten(),
        )
    }

    /** Dimensions de la copie : le plus grand côté est ramené à [longest], jamais agrandi. */
    fun fit(width: Int, height: Int, longest: Int): Pair<Int, Int> {
        val side = maxOf(width, height)
        if (side <= longest) return width to height
        fun scaled(value: Int) = (value.toLong() * longest / side).toInt().coerceAtLeast(1)
        return scaled(width) to scaled(height)
    }

    /** Par combien lire une image pour économiser la mémoire, sans descendre sous la taille voulue. */
    fun sampling(width: Int, height: Int, longest: Int): Int {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= longest) sample *= 2
        return sample
    }
}
