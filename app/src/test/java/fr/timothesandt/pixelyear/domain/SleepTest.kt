package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class SleepTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2026, 9, 16)

    private fun at(time: LocalDateTime) = time.atZone(zone).toInstant()

    private fun session(start: LocalDateTime, end: LocalDateTime, source: String = "montre", awake: Long? = null) =
        SleepSession(
            start = at(start),
            end = at(end),
            source = source,
            stages = awake?.let {
                val wake = at(start).plusSeconds(3600)
                listOf(
                    SleepStage(SleepStageKind.LIGHT, at(start), wake),
                    SleepStage(SleepStageKind.AWAKE, wake, wake + Duration.ofMinutes(it)),
                )
            }.orEmpty(),
        )

    private val night = session(day.minusDays(1).atTime(23, 10), day.atTime(6, 50))

    private fun main(vararg sessions: SleepSession) = SleepRules.mainNight(sessions.toList(), day, zone)

    private fun hours(minutes: Long, awake: Long? = null) =
        SleepScore.of(session(day.atStartOfDay(), day.atStartOfDay().plusMinutes(minutes), awake = awake))

    @Test
    fun `la nuit est la plus longue periode qui finit ce jour-la`() {
        val nap = session(day.atTime(14, 0), day.atTime(15, 30))
        val yesterday = session(day.minusDays(2).atTime(22, 0), day.minusDays(1).atTime(8, 0))
        assertEquals(night, main(nap, night, yesterday))
        assertNull("une sieste seule n'est pas une nuit", main(nap))
        assertNull(main())
    }

    @Test
    fun `deux applications pour la meme nuit ne s'ajoutent pas`() {
        val other = session(day.minusDays(1).atTime(23, 30), day.atTime(6, 40), source = "téléphone")
        assertEquals("montre", main(other, night)!!.source)
        assertEquals(Duration.ofMinutes(460), main(other, night)!!.duration)
    }

    @Test
    fun `la nuit du changement d'heure dure ce qu'elle a vraiment dure`() {
        val change = LocalDate.of(2026, 10, 25)
        val long = session(change.minusDays(1).atTime(23, 0), change.atTime(7, 0))
        assertEquals(Duration.ofHours(9), SleepRules.mainNight(listOf(long), change, zone)!!.duration)
    }

    @Test
    fun `une nuit a peine finie peut encore s'allonger`() {
        assertFalse(SleepRules.isSettled(night, at(day.atTime(7, 4))))
        assertTrue(SleepRules.isSettled(night, at(day.atTime(7, 5))))
        assertFalse("elle finit plus tard", SleepRules.isSettled(night, at(day.atTime(5, 0))))
    }

    @Test
    fun `les passages vont du debut a la fin de la plage`() {
        val from = LocalTime.of(5, 0)
        val to = LocalTime.of(12, 0)
        fun next(time: LocalTime, found: LocalDate? = null) = SleepCheckRules.next(day.atTime(time), from, to, found)
        assertEquals(day.atTime(5, 0), next(LocalTime.of(0, 30)))
        assertEquals(day.atTime(5, 15), next(LocalTime.of(5, 0)))
        assertEquals("jamais après la fin", day.atTime(12, 0), next(LocalTime.of(11, 50)))
        assertEquals(day.plusDays(1).atTime(5, 0), next(LocalTime.of(12, 0)))
        assertEquals("trouvée hier : on cherche encore", day.atTime(7, 15), next(LocalTime.of(7, 0), day.minusDays(1)))
        assertEquals("trouvée : une seule relecture", day.atTime(12, 0), next(LocalTime.of(7, 0), day))
        assertEquals(day.plusDays(1).atTime(5, 0), next(LocalTime.of(12, 0), day))
    }

    @Test
    fun `la note suit la duree`() {
        assertEquals(10, hours(180))
        assertEquals(35, hours(300))
        assertEquals("entre deux points", 45, hours(330))
        assertEquals(80, hours(420))
        assertEquals(90, hours(480))
        assertEquals("trop dormir baisse aussi", 75, hours(600))
        assertEquals(50, hours(14 * 60))
    }

    @Test
    fun `les longs reveils baissent la note, les courts non`() {
        assertEquals(90, hours(480, awake = 20))
        assertEquals(80, hours(480, awake = 50))
        assertEquals("pas plus de 3 points", 60, hours(480, awake = 240))
        assertEquals("jamais sous zéro", 0, hours(185, awake = 180))
        assertNull(night.awake)
    }
}
