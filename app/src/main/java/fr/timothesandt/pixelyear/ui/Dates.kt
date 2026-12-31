package fr.timothesandt.pixelyear.ui

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val HourMinute = DateTimeFormatter.ofPattern("HH:mm", Locale.FRENCH)

/** « 16 septembre », « 1er mai ». */
fun LocalDate.dayAndMonth(): String {
    val day = if (dayOfMonth == 1) "1er" else "$dayOfMonth"
    return "$day ${month.getDisplayName(TextStyle.FULL, Locale.FRENCH)}"
}

/** « 16 sept. », pour les petits widgets. */
fun LocalDate.shortDayAndMonth(): String {
    val day = if (dayOfMonth == 1) "1er" else "$dayOfMonth"
    return "$day ${month.getDisplayName(TextStyle.SHORT, Locale.FRENCH)}"
}

/** « 16/09 », quand même le mois abrégé ne tient pas. */
fun LocalDate.numericDayAndMonth(): String = "%d/%02d".format(Locale.FRENCH, dayOfMonth, monthValue)

/** « 3 au 9 mars », « 28 février au 3 mars ». L'année n'est dite que si ce n'est pas [currentYear]. */
fun rangeLabel(start: LocalDate, end: LocalDate, currentYear: Int): String {
    val first = when {
        start.year != end.year -> "${start.dayAndMonth()} ${start.year}"
        start.month != end.month -> start.dayAndMonth()
        else -> if (start.dayOfMonth == 1) "1er" else "${start.dayOfMonth}"
    }
    val last = if (start.year == end.year && end.year == currentYear) end.dayAndMonth() else "${end.dayAndMonth()} ${end.year}"
    return "$first au $last"
}

/** « Mercredi 16 septembre ». */
fun LocalDate.fullLabel(): String {
    val weekday = dayOfWeek.getDisplayName(TextStyle.FULL, Locale.FRENCH)
    return "${weekday.replaceFirstChar { it.titlecase(Locale.FRENCH) }} ${dayAndMonth()}"
}

/** « 7 h 42 », ou « 42 min » en dessous d'une heure. */
fun Duration.label(): String {
    val minutes = toMinutes()
    return if (minutes < 60) "$minutes min" else "%d h %02d".format(Locale.FRENCH, minutes / 60, minutes % 60)
}

fun LocalTime.label(): String = format(HourMinute)
