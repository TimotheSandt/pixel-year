package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.MapRules
import fr.timothesandt.pixelyear.domain.MediaInfo
import fr.timothesandt.pixelyear.domain.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class MapContentTest {
    private val today = LocalDate.of(2026, 9, 16)
    private val lyon = Place(45.7578, 4.8320)
    private val paris = Place(48.8566, 2.3522)
    private fun file(n: Int) = "00000000-0000-0000-0000-%012d.jpg".format(n)
    private fun at(file: Int, place: Place) = MediaPlaceEntity(file(file), place.latitude, place.longitude)
    private fun placed(date: LocalDate, place: Place?) =
        DayPlaceEntity(date, place?.latitude, place?.longitude, null, if (place == null) PlaceSource.REMOVED else PlaceSource.AUTOMATIC)

    private fun content(
        records: List<DayRecord> = emptyList(),
        periods: List<PeriodRecord> = emptyList(),
        photos: List<PhotoEntity> = emptyList(),
        places: List<MediaPlaceEntity> = emptyList(),
        infos: Map<String, MediaInfo> = emptyMap(),
        dayEnd: DayEnd = DayEnd(),
    ) = mapContent(records, periods, photos, places, infos, dayEnd, today, ZoneId.of("Europe/Paris"))

    private fun MapContent.averages(year: Int? = null) = MapRules.places(tracesOf(year), values).associate { it.place to it.average }
    private fun takenOn(text: String) = MediaInfo.of(mapOf("DateTimeOriginal" to text))

    @Test
    fun `une photo place sa journee la ou elle a ete prise, meme notee ailleurs`() {
        val day = DayRecord(DayEntity(today, 80), place = placed(today, lyon))
        val found = content(listOf(day), photos = listOf(PhotoEntity(1, today, file(1)), PhotoEntity(2, today, file(2))), places = listOf(at(2, paris)))
        assertEquals(mapOf(lyon to 80, paris to 80), found.averages())
        assertEquals("pour l'ouvrir à la bonne page", 1, found.media.getValue(file(2)).index)
    }

    @Test
    fun `un lieu retire ne se montre plus, et rien d'une journee a venir`() {
        val records = listOf(DayRecord(DayEntity(today, 80), place = placed(today, null)), today.plusDays(1).let { DayRecord(DayEntity(it), place = placed(it, lyon)) })
        assertEquals(emptyList<Any>(), content(records).traces)
    }

    @Test
    fun `un moment note son endroit, et la journee le sien`() {
        val moment = MomentRecord(MomentEntity(7, today, LocalTime.NOON, globalScore = 20), place = MomentPlaceEntity(7, paris.latitude, paris.longitude, 5.0, PlaceSource.AUTOMATIC))
        val day = DayRecord(DayEntity(today, 80), moments = listOf(moment), place = placed(today, lyon))
        assertEquals(mapOf(lyon to 80, paris to 20), content(listOf(day)).averages())
    }

    @Test
    fun `la valeur d'une journee suit ses periodes et ses estimations`() {
        val day = DayRecord(DayEntity(today), place = placed(today, lyon))
        val period = PeriodRecord(PeriodEntity(1, today.minusDays(3), today, score = 60))
        assertEquals(mapOf(lyon to null), content(listOf(day)).averages())
        assertEquals(mapOf(lyon to 60), content(listOf(day), listOf(period)).averages())
        val estimated = day.copy(moments = listOf(MomentRecord(MomentEntity(7, today, LocalTime.NOON, globalScore = 30))))
        assertEquals(mapOf(lyon to 30), content(listOf(estimated)).averages())
    }

    @Test
    fun `une photo de periode prend la valeur du jour de sa prise de vue, s'il en a une`() {
        val text = PeriodEntity(1, LocalDate.of(2025, 12, 30), LocalDate.of(2026, 1, 2), text = "Vacances")
        val period = PeriodRecord(text, photos = listOf(PeriodPhotoEntity(1, 1, file(1)), PeriodPhotoEntity(2, 1, file(2))))
        val places = listOf(at(1, lyon), at(2, paris))
        val noted = LocalDate.of(2026, 1, 1)
        val records = listOf(DayRecord(DayEntity(noted, 90)))
        val infos = mapOf(file(1) to takenOn("2026:01:02 01:30:00"))
        val found = content(records, listOf(period), places = places, infos = infos, dayEnd = DayEnd(4))
        assertEquals("prise à 1 h 30, encore la veille", mapOf(lyon to 90, paris to null), found.averages())
        assertNull(found.media.getValue(file(2)).date)
        assertEquals("sans date, elle est des deux années de sa période", setOf(paris), found.averages(2025).keys)
        assertEquals(setOf(lyon, paris), found.averages(2026).keys)
        assertEquals(listOf(2026, 2025), found.years)
        assertFalse("rien d'inventé pour un jour sans valeur", content(emptyList(), listOf(period), places = places, infos = infos).averages().values.any { it != null })
    }

    @Test
    fun `journees, moments, periodes et photos de la carte, et ce qui est memorable`() {
        val moment = MomentRecord(MomentEntity(7, today, LocalTime.of(0, 30), globalScore = 95, reason = "Étoiles", afterMidnight = true), place = MomentPlaceEntity(7, paris.latitude, paris.longitude, 5.0, PlaceSource.AUTOMATIC))
        val starred = today.minusDays(5)
        val records = listOf(DayRecord(DayEntity(today, 50), moments = listOf(moment), place = placed(today, lyon)), DayRecord(DayEntity(starred, 50, "Refuge", manuallyMemorable = true), place = placed(starred, paris)))
        val periods = listOf(
            PeriodRecord(PeriodEntity(1, today.minusDays(1), today, text = "Week-end", manuallyMemorable = true)),
            PeriodRecord(PeriodEntity(2, today.minusDays(40), today.minusDays(30), text = "Sans lieu")),
        )
        val found = content(records, periods, photos = listOf(PhotoEntity(1, starred, file(1))), places = listOf(at(1, lyon)))
        assertEquals(listOf("PERIOD/1", "DAY/$today", "MOMENT/7", "DAY/$starred", "MEDIA/${file(1)}"), found.entries.map { it.key })
        assertEquals("partout où la personne était ces jours-là", setOf(lyon, paris), found.entries.first().places.toSet())
        assertEquals(listOf("Week-end", null, "Étoiles", "Refuge", null), found.entries.map { it.text })
        assertEquals(listOf("PERIOD/1", "DAY/$starred"), found.entries.filter { it.memorable }.map { it.key })
        assertEquals("une très bonne note ne suffit pas", false, moment.isMemorable())
        // L'étoile sur le moment seul, à Paris, un jour passé surtout à Lyon.
        val marked = content(listOf(DayRecord(DayEntity(today, 50), moments = listOf(moment.copy(moment = moment.moment.copy(memorable = true))), place = placed(today, lyon))), emptyList(), photos = emptyList(), places = emptyList())
        assertEquals(listOf("MOMENT/7"), marked.entries.filter { it.memorable }.map { it.key })
        assertEquals("sa journée ne le devient pas", listOf(paris), marked.traces.filter(marked::isMemorable).map { it.place })
        assertEquals(setOf(today, starred), found.traces.filter(found::isMemorable).mapNotNull { it.date }.toSet())
    }
}
