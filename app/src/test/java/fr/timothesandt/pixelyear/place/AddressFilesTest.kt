package fr.timothesandt.pixelyear.place

import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.AddressSource
import fr.timothesandt.pixelyear.domain.Place
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.util.zip.GZIPOutputStream

@RunWith(AndroidJUnit4::class)
class AddressFilesTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val files get() = app.addressFiles
    private val lyon = Place(45.764, 4.8357)
    private var asked = 0

    @Before
    fun setUp() {
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
        app.addressFinder = object : AddressFinder {
            override fun isAvailable() = true
            override suspend fun find(place: Place): String? = null.also { asked++ }
        }
    }

    @After
    fun close() = app.database.close()

    private fun csv(street: String, department: String = "69") =
        "numero;rep;nom_voie;code_postal;code_insee;nom_commune;lon;lat\n18;;$street;69002;${department}382;Lyon;4.8357;45.7640\n"

    private fun import(text: String, name: String = "a.csv.gz", zipped: Boolean = true) = runBlocking {
        val file = File(app.cacheDir, name)
        if (zipped) GZIPOutputStream(file.outputStream()).use { it.write(text.toByteArray()) } else file.writeText(text)
        files.import(file.toUri()).join()
    }

    @Test
    fun `importer, remplacer, puis effacer un departement`() {
        import(csv("Rue de la République"))
        assertEquals(listOf("69" to 1), files.state.value.departments.map { it.code to it.count })
        import(csv("Rue Neuve"), zipped = false)
        import(csv("Rue d'Ajaccio", "2A"))
        assertEquals(listOf("2A", "69"), files.state.value.departments.map { it.code })
        runBlocking { files.delete("2A").join() }
        assertEquals("18 Rue Neuve, 69002 Lyon", runBlocking { files.find(lyon) })
        assertEquals("relu après un redémarrage", 1, AddressFiles(app).state.value.departments.size)
        runBlocking { files.delete("69").join() }
        assertNull(runBlocking { files.find(lyon) })
    }

    @Test
    fun `un mauvais fichier se dit et ne remplace rien`() {
        import(csv("Rue Neuve"))
        import("rien du tout")
        assertEquals(AddressFiles.Failure.NOT_ADDRESSES, files.state.value.failure)
        runBlocking { files.import(File(app.cacheDir, "absent").toUri()).join() }
        assertEquals(AddressFiles.Failure.UNREADABLE, files.state.value.failure)
        assertEquals(listOf("69"), files.state.value.departments.map { it.code })
        assertEquals(listOf("69.adr"), File(app.filesDir, "addresses").list().orEmpty().toList())
    }

    @Test
    fun `l'adresse du fichier passe avant le service du telephone, qui n'est pas appele`() = runBlocking {
        import(csv("Rue de la République"))
        assertTrue(app.places.findAddress(lyon))
        app.places.setOnline(true)
        assertTrue(app.places.findAddress(lyon))
        val saved = app.database.placeDao().findAddress("45.7640,4.8357")
        assertEquals("18 Rue de la République, 69002 Lyon" to AddressSource.FILE, saved?.text to saved?.source)
        assertEquals(0, asked)
        assertFalse(app.places.findAddress(Place(48.85, 2.35)))
        assertEquals("loin du département, le service permis prend le relais", 1, asked)
    }
}
