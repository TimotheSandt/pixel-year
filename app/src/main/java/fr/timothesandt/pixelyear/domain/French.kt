package fr.timothesandt.pixelyear.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** De quoi écrire des phrases qui s'accordent : ce que les textes de `strings.xml` ne savent pas faire seuls. */
object French {
    fun month(month: Int): String = Month.of(month).getDisplayName(TextStyle.FULL, Locale.FRENCH)

    /** « mars 2026 ». */
    fun monthOf(month: YearMonth): String = "${month(month.monthValue)} ${month.year}"

    fun weekday(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, Locale.FRENCH)

    /** « noté au cœur de la nuit ». */
    fun during(part: DayPart): String = if (part == DayPart.NIGHT) "au cœur de la nuit" else part(part)

    /** « 1 jour », « 1,5 jour », « 2 jours » : le pluriel commence à deux. [tenths] : en dixièmes. */
    fun days(tenths: Int): String = if (tenths < 20) "jour" else "jours"

    /** Toujours au masculin, pour s'accorder comme un jour de la semaine. */
    fun part(part: DayPart): String = when (part) {
        DayPart.MORNING -> "le matin"
        DayPart.AFTERNOON -> "l’après-midi"
        DayPart.EVENING -> "le soir"
        DayPart.NIGHT -> "le cœur de la nuit"
    }

    /** « 1er mai ». */
    fun day(date: LocalDate): String = (if (date.dayOfMonth == 1) "1er" else "${date.dayOfMonth}") + " " + month(date.monthValue)

    /** « 1 jour », « 2 jours ». Zéro prend le singulier. */
    fun count(number: Int, one: String, many: String = one + "s"): String = "$number ${if (number < 2) one else many}"

    /** « a », « a et b », « a, b et c ». */
    fun list(items: List<String>): String = if (items.size < 2) items.joinToString("") else items.dropLast(1).joinToString() + " et " + items.last()

    /** « de mars », « d’avril ». */
    fun of(name: String): String = (if (name.first() in "aeiouyéèêh") "d’" else "de ") + name

    /** L'écart entre deux notes : « 1,2 point », « 2,0 points ». */
    fun points(gap: Int): String = Score.format(gap) + if (gap < 20) " point" else " points"

    fun sentence(text: String): String = text.replaceFirstChar { it.uppercase() }
}
