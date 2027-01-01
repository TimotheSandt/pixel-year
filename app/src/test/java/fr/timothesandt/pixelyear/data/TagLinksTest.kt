package fr.timothesandt.pixelyear.data

import fr.timothesandt.pixelyear.domain.MemorableThresholds
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TagLinksTest {
    private val day = LocalDate.of(2026, 9, 16)
    private val beach = TagEntity(1, "Plage")
    private val photos = listOf(1L to day, 2L to day, 3L to day.plusDays(1), 4L to day.plusDays(1)).map { (id, date) -> PhotoEntity(id, date, "$id.jpg") }

    private fun links(vararg records: DayRecord, media: List<MediaTagEntity>): TagLinks {
        val source = YearSource(2026, records.toList(), MemorableThresholds(), 2026, emptyList(), mediaTags = media)
        return TagLinks(source, photos, source.data(null))
    }

    @Test
    fun `une journee taguee par une photo ne montre que cette photo, une journee taguee par elle-meme les montre toutes`() {
        val records = arrayOf(day, day.plusDays(1)).map { DayRecord(DayEntity(it, 70, ""), emptyList(), emptyList(), tags = listOf(beach)) }
        val links = links(*records.toTypedArray(), media = listOf(MediaTagEntity("2.jpg", 1)))
        assertEquals(setOf(day, day.plusDays(1)), links.days[1])
        assertEquals(listOf("2.jpg", "3.jpg", "4.jpg"), links.photosOf(1).map { it.photo.file })
        assertEquals(emptyList<DatedPhoto>(), links.photosOf(9))
    }
}
