package fr.timothesandt.pixelyear.data

import androidx.room.TypeConverter
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Dates et heures en texte ISO : lisibles, sans fuseau, et triées comme le temps. */
class Converters {
    @TypeConverter
    fun dateToText(value: LocalDate?): String? = value?.toString()

    @TypeConverter
    fun textToDate(value: String?): LocalDate? = value?.let(LocalDate::parse)

    @TypeConverter
    fun timeToText(value: LocalTime?): String? = value?.toString()

    @TypeConverter
    fun textToTime(value: String?): LocalTime? = value?.let(LocalTime::parse)

    @TypeConverter
    fun momentToText(value: LocalDateTime?): String? = value?.toString()

    @TypeConverter
    fun textToMoment(value: String?): LocalDateTime? = value?.let(LocalDateTime::parse)
}
