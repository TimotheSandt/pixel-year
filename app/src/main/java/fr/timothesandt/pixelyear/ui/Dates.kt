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
