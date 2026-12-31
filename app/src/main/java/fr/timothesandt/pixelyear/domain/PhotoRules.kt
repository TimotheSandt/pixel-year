package fr.timothesandt.pixelyear.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Une photo du téléphone, pas encore ajoutée. [address] sert à l'ouvrir. */
data class LibraryPhoto(
    val address: String,
    /** Prise de vue ; souvent absente d'une photo reçue par messagerie. */
    val takenAt: Instant?,
    /** Arrivée sur le téléphone. */
    val addedAt: Instant,
) {
    /** Le moment qui compte pour la proposer : la prise de vue, sinon l'arrivée. */
    val moment: Instant get() = takenAt ?: addedAt
}

/** Ce qu'on propose pour une journée, de la plus ancienne à la plus récente. */
data class PhotoSuggestions(
    val sameDay: List<LibraryPhoto> = emptyList(),
    /** Des jours suivants : souvent des photos de la journée, reçues plus tard. */
    val nextDays: List<LibraryPhoto> = emptyList(),
)

object PhotoRules {
    /** Jours proposés en plus après la journée. */
    const val NEXT_DAYS = 7L

    /** Dernier jour proposé pour [day], compris. */
    fun lastDay(day: LocalDate): LocalDate = day.plusDays(NEXT_DAYS)

    fun suggest(photos: List<LibraryPhoto>, day: LocalDate, zone: ZoneId): PhotoSuggestions {
        val byDay = photos.sortedBy { it.moment }.groupBy { it.moment.atZone(zone).toLocalDate() }
        return PhotoSuggestions(
            sameDay = byDay[day].orEmpty(),
            nextDays = byDay.filterKeys { it > day && it <= lastDay(day) }.toSortedMap().values.flatten(),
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
