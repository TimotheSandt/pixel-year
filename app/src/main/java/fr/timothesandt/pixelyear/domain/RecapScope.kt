package fr.timothesandt.pixelyear.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException

/**
 * Ce qu'un récap raconte : un mois, une année, ou tout depuis le début. [key] : « 2026-03 », « 2026 » ou « tout ». Un récap gardé
 * se retrouve par elle : elle ne change jamais de forme.
 */
sealed interface RecapScope {
    val key: String

    /** « Mars 2026 », « 2026 », « Depuis le début ». */
    val title: String
    operator fun contains(date: LocalDate): Boolean

    /** Plus aucun de ses jours ne peut se remplir. [today] : le jour de l'app (`app.today()`), pas celui du calendrier. */
    fun isOver(today: LocalDate): Boolean

    data class Month(val month: YearMonth) : RecapScope {
        override val key get() = "$month"
        override val title get() = French.sentence(French.monthOf(month))
        override fun contains(date: LocalDate) = YearMonth.from(date) == month
        override fun isOver(today: LocalDate) = today > month.atEndOfMonth()
    }

    data class Year(val year: Int) : RecapScope {
        override val key get() = "$year"
        override val title get() = "$year"
        override fun contains(date: LocalDate) = date.year == year
        override fun isOver(today: LocalDate) = today.year > year
    }

    data object All : RecapScope {
        override val key get() = "tout"
        override val title get() = "Depuis le début"
        override fun contains(date: LocalDate) = true
        override fun isOver(today: LocalDate) = false
    }

    companion object {
        /** L'inverse de [key]. Nul si ce n'en est pas une. */
        fun of(key: String): RecapScope? = when {
            key == All.key -> All
            Regex("""\d{4}""").matches(key) -> Year(key.toInt())
            Regex("""\d{4}-\d{2}""").matches(key) -> try {
                Month(YearMonth.parse(key))
            } catch (_: DateTimeParseException) {
                null
            }
            else -> null
        }
    }
}
