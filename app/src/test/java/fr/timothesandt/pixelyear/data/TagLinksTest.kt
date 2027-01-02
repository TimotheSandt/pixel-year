package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.MemorableThresholds
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TagLinksTest {
    private val day = LocalDate.of(2026, 9, 16)
    private val beach = TagEntity(1, "Plage")
    private val photos = listOf(1L to day, 2L to day, 3L to day.plusDays(1), 4L to day.plusDays(1)).map { (id, date) -> PhotoEntity(id, date, name(id)) }
    private fun name(id: Long) = "00000000-0000-0000-0000-00000000000$id.jpg"

    private fun links(vararg records: DayRecord, media: List<MediaTagEntity>, own: List<DayTagEntity> = emptyList()): TagLinks {
        val source = YearSource(2026, records.toList(), MemorableThresholds(), 2026, emptyList(), mediaTags = media, dayTags = own)
        return TagLinks(source, photos, source.data(null))
    }

    @Test
    fun `une journee taguee par une photo ne montre que cette photo, une journee taguee par elle-meme les montre toutes`() {
        val records = arrayOf(day, day.plusDays(1)).map { DayRecord(DayEntity(it, 70, ""), emptyList(), emptyList(), tags = listOf(beach)) }
        val links = links(*records.toTypedArray(), media = listOf(MediaTagEntity(name(2), 1)), own = listOf(DayTagEntity(day.plusDays(1), 1)))
        assertEquals(setOf(day, day.plusDays(1)), links.days[1])
        assertEquals(listOf(2L, 3L, 4L).map(::name), links.photosOf(1).map { it.photo.file })
        assertEquals(emptyList<DatedPhoto>(), links.photosOf(9))
    }

    @Test
    fun `une journee taguee par elle-meme garde toutes ses photos quand l'une d'elles recoit aussi le tag`() {
        val record = DayRecord(DayEntity(day, 70, ""), emptyList(), emptyList(), tags = listOf(beach))
        val links = links(record, media = listOf(MediaTagEntity(name(2), 1)), own = listOf(DayTagEntity(day, 1)))
        assertEquals(listOf(1L, 2L).map(::name), links.photosOf(1).map { it.photo.file })
    }
}
