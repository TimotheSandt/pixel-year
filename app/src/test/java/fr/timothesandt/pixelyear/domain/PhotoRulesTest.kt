package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class PhotoRulesTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2026, 9, 16)

    private fun at(time: LocalDateTime) = time.atZone(zone).toInstant()

    private fun photo(name: String, taken: LocalDateTime?, added: LocalDateTime) =
        LibraryPhoto(name, taken?.let(::at), at(added))

    private fun suggest(vararg photos: LibraryPhoto) = PhotoRules.suggest(photos.toList(), day, day, zone)
        .let { found -> found.during.values.flatten().map { it.address } to found.nextDays.map { it.address } }

    @Test
    fun `celles du jour d'abord, dans l'ordre, puis les 7 jours suivants`() {
        val found = suggest(
            photo("soir", day.atTime(23, 59), day.atTime(23, 59)),
            photo("veille", day.minusDays(1).atTime(23, 59), day.minusDays(1).atTime(23, 59)),
            photo("matin", day.atStartOfDay(), day.atTime(8, 0)),
            photo("septieme", day.plusDays(7).atTime(23, 59), day.plusDays(7).atTime(23, 59)),
            photo("huitieme", day.plusDays(8).atStartOfDay(), day.plusDays(8).atStartOfDay()),
            photo("lendemain", day.plusDays(1).atTime(9, 0), day.plusDays(1).atTime(9, 0)),
        )
        assertEquals(listOf("matin", "soir") to listOf("lendemain", "septieme"), found)
    }

    @Test
    fun `la prise de vue compte avant l'arrivee`() {
        val found = suggest(
            photo("recue plus tard, avec sa date", day.atTime(15, 0), day.plusDays(4).atTime(10, 0)),
            photo("recue plus tard, sans date", null, day.plusDays(3).atTime(10, 0)),
            photo("ancienne, copiee aujourd'hui", day.minusYears(1).atTime(10, 0), day.atTime(10, 0)),
        )
        assertEquals(listOf("recue plus tard, avec sa date") to listOf("recue plus tard, sans date"), found)
    }

    @Test
    fun `une periode range ses photos par jour, puis propose les 7 jours apres sa fin`() {
        val last = day.plusDays(2)
        fun on(date: LocalDate, hour: Int) = photo("${date.dayOfMonth}-$hour", date.atTime(hour, 0), date.atTime(hour, 0))
        val found = PhotoRules.suggest(
            listOf(on(last, 9), on(day, 20), on(day, 8), on(last.plusDays(7), 23), on(last.plusDays(8), 0), on(day.minusDays(1), 23)),
            day, last, zone,
        )
        assertEquals(mapOf(day to listOf("16-8", "16-20"), last to listOf("18-9")), found.during.mapValues { (_, all) -> all.map { it.address } })
        assertEquals(listOf(day, last), found.during.keys.toList())
        assertEquals(listOf("25-23"), found.nextDays.map { it.address })
    }

    @Test
    fun `une longue periode se cherche par morceaux, sans trou ni recouvrement`() {
        assertEquals(listOf(day to day.plusDays(8)), PhotoRules.windows(day, day))
        val last = day.plusYears(2)
        val windows = PhotoRules.windows(day, last)
        assertEquals(day, windows.first().first)
        assertEquals(last.plusDays(8), windows.last().second)
        assertEquals(windows.dropLast(1).map { it.second }, windows.drop(1).map { it.first })
        assertEquals(24, windows.size)
    }

    @Test
    fun `reduite sans etre deformee ni agrandie`() {
        assertEquals(2048 to 1536, PhotoRules.fit(4000, 3000, 2048))
        assertEquals(1536 to 2048, PhotoRules.fit(3000, 4000, 2048))
        assertEquals(800 to 600, PhotoRules.fit(800, 600, 2048))
        assertEquals("panorama", 2048 to 1, PhotoRules.fit(50_000, 10, 2048))
        assertEquals(listOf(1, 1, 2, 4), listOf(2048, 4000, 4096, 12_000).map { PhotoRules.sampling(it, 100, 2048) })
    }

    @Test
    fun `une photo prise avant la fin de la journee compte pour la veille, et n'est perdue pour personne`() {
        fun taken(name: String, at: LocalDateTime) = photo(name, at, at)
        val photos = listOf(
            taken("cette nuit-la, debut", day.atTime(3, 59)),
            taken("matin", day.atTime(4, 0)),
            taken("fete", day.plusDays(1).atTime(2, 0)),
            taken("lendemain", day.plusDays(1).atTime(4, 0)),
            taken("septieme nuit", day.plusDays(8).atTime(3, 0)),
        )
        fun of(date: LocalDate) = PhotoRules.suggest(photos, date, date, zone, DayEnd(4)).let { found -> found.during.values.flatten().map { it.address } to found.nextDays.map { it.address } }
        assertEquals(listOf("matin", "fete") to listOf("lendemain", "septieme nuit"), of(day))
        assertEquals(listOf("cette nuit-la, debut"), of(day.minusDays(1)).first)
    }
}
