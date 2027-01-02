package fr.timothesandt.pixelyear.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.zip.GZIPInputStream

class PlaceSearchTest {
    private fun search(query: String, around: Place? = null, used: List<Place> = emptyList()) =
        index.search(query, SearchContext(around, used)) { Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.FRENCH) }

    private fun first(query: String, around: Place? = null) = search(query, around).firstOrNull()?.let { it.town.name to it.town.country }

    @Test
    fun `sans accents, majuscules ni tirets`() {
        assertEquals("Lyon" to "FR", first("lyon"))
        assertEquals("Paris" to "FR", first(" PARIS "))
        assertEquals("Saint-Étienne" to "FR", first("saint etienne"))
        assertEquals("São Paulo" to "BR", first("sao paulo"))
        assertEquals("PL", first("lodz")?.second)
        assertTrue("au milieu du nom", search("étienne").any { it.town.name == "Saint-Étienne" })
        assertEquals("un village qui s'appelle exactement ainsi passe avant", "Ars", search("ars").first().town.name)
        listOf("", " - ", "zzzzqq", "x".repeat(300)).forEach { assertEquals(it, emptyList<FoundTown>(), search(it)) }
        assertEquals(30, search("saint").size)
        assertTrue(search("y").isNotEmpty())
    }

    @Test
    fun `le debut d'un mot suffit, les grandes villes d'abord`() {
        assertEquals("Barcelone" to "ES", first("barcel"))
        assertEquals("Buenos Aires" to "AR", first("buenos a"))
    }

    @Test
    fun `autres noms et autres langues`() {
        mapOf("london" to "Londres", "londra" to "Londres", "firenze" to "Florence", "köln" to "Cologne", "munich" to "Munich", "münchen" to "Munich", "東京" to "Tokyo", "москва" to "Moscou", "bombay" to "Mumbai")
            .forEach { (query, name) -> assertEquals(query, name, first(query)?.first) }
        assertEquals("London", search("london").first().alias)
        assertEquals("le nom de chez nous ne se répète pas", null, search("londres").first().alias)
    }

    @Test
    fun `une faute de frappe`() {
        assertTrue("malgré un village de ce nom", search("barcelonne").take(3).any { it.town.name == "Barcelone" })
        mapOf("marseile" to "Marseille", "amstredam" to "Amsterdam", "copenague" to "Copenhague", "nwe york" to "New York", "johanesbourg" to "Johannesbourg", "stokholm" to "Stockholm")
            .forEach { (query, name) -> assertEquals(query, name, first(query)?.first) }
    }

    @Test
    fun `la region et le pays departagent les homonymes`() {
        val springfields = search("springfield")
        assertTrue("$springfields", springfields.count { it.town.name == "Springfield" } > 5)
        assertTrue(springfields.filter { it.town.name == "Springfield" }.map { listOf(it.region, it.near, it.town.people) }.let { it.size == it.toSet().size })
        assertEquals("Paris" to "US", first("paris texas"))
        assertEquals("Texas", search("Paris, Texas").first().region)
        assertEquals("Springfield" to "US", first("springfield illinois"))
        assertEquals("Illinois", search("springfield illinois").first().region)
        assertEquals("CA", first("london, canada")?.second)
    }

    @Test
    fun `pres d'ici et deja visites d'abord`() {
        val ontario = Place(43.0, -81.2)
        assertEquals("GB", first("london")?.second)
        assertEquals("CA", first("london", ontario)?.second)
        val small = search("san pedro").last().town.place
        assertEquals(small, search("san pedro", used = listOf(small), around = small).first().town.place)
    }

    @Test
    fun `des quartiers, avec leur grande ville`() {
        val quarter = search("shinjuku").firstOrNull { it.isQuarter } ?: search("montmartre").first { it.isQuarter }
        assertNotNull(quarter.near)
        assertTrue(index.size > 400_000)
    }

    @Test
    fun `assez rapide et assez petit`() {
        val queries = listOf("s", "san", "barcelonne", "saint etienne", "springfield illinois", "zzzzqq", "copenague", "xqwzkjhg")
        queries.forEach { search(it) }
        val spent = queries.associateWith { query ->
            val start = System.nanoTime()
            repeat(5) { search(query) }
            (System.nanoTime() - start) / 5_000_000.0
        }
        println("recherche : lue en $read ms, ${index.size} lieux, ${index.bytes / 1_000_000.0} Mo, $spent ms")
        assertTrue("$spent", spent.values.all { it < 1_500 })
        assertTrue("${index.bytes}", index.bytes < 25_000_000)
    }

    private companion object {
        var read = 0L

        /** Une seule lecture pour tous les essais. */
        val index by lazy {
            val cities = GZIPInputStream(File("src/main/assets/places.bin").inputStream()).use(CityIndex::read)
            val start = System.nanoTime()
            GZIPInputStream(File("src/main/assets/recherche.bin").inputStream()).use { PlaceSearch.read(cities, it) }.also { read = (System.nanoTime() - start) / 1_000_000 }
        }
    }
}
