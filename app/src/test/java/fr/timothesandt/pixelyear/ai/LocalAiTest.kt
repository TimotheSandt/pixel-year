package fr.timothesandt.pixelyear.ai

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LocalAiTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val ai get() = app.localAi
    private val good = File(app.cacheDir, "bon.litertlm").apply { writeBytes(ByteArray(300_000) { (it % 251).toByte() }) }
    private val embedder = FakeEmbedder({ text -> FloatArray(768) { if (it == (if ("Jardin" in text) 3 else 9)) 1f else 0f } })

    @Before
    fun setUp() {
        ai.model.expect(good)
        ai.open = { embedder }
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
    }

    @After
    fun close() = app.database.close()

    private fun import(file: File) = runBlocking { ai.model.import(file.toUri()).join() }
    private fun rank(text: String, photos: List<String> = emptyList(), known: List<String> = emptyList()) = runBlocking { ai.rank(text, photos, known).toList() }

    @Test
    fun `sans modele, rien n'est demande ni propose`() {
        assertEquals(ModelFile.State.Absent(), ai.model.state.value)
        assertEquals(emptyList<List<String>>(), rank("Foot avec des amis"))
        assertEquals(emptyList<String>(), embedder.texts)
    }

    @Test
    fun `seul le fichier attendu est pris, et rien d'autre ne reste`() {
        val folder = File(app.filesDir, "ai")
        val wrong = File(app.cacheDir, "autre.bin").apply { writeBytes(ByteArray(300_000)) }
        val cut = File(app.cacheDir, "coupe.bin").apply { writeBytes(good.readBytes().copyOf(1_000)) }
        val long = File(app.cacheDir, "long.bin").apply { writeBytes(good.readBytes() + 1) }
        listOf(wrong, cut, long).forEach {
            import(it)
            assertEquals(it.name, ModelFile.State.Absent(ModelFile.Failure.NOT_THIS_FILE), ai.model.state.value)
        }
        import(File(app.cacheDir, "absent"))
        assertEquals(ModelFile.State.Absent(ModelFile.Failure.UNREADABLE), ai.model.state.value)
        assertEquals(emptyList<String>(), folder.list().orEmpty().toList())
        import(good)
        assertEquals(ModelFile.State.Ready(300_000), ai.model.state.value)
        runBlocking { ai.delete().join() }
        assertFalse(folder.exists())
        assertEquals(ModelFile.State.Absent(), ai.model.state.value)
    }

    @Test
    fun `cinq tags au plus, avec le nom de la personne, et la memoire rendue`() {
        import(good)
        val ranked = rank("J'ai planté des tomates", known = listOf("SPORT", "Jardin"))
        assertEquals(1, ranked.size)
        assertEquals(5, ranked.single().size)
        assertTrue(ranked.single().all { it.first().isUpperCase() })
        assertEquals(1, embedder.closed)
        assertTrue("les mots des mesures", "title: none | text: J'ai planté des tomates" in embedder.texts)
        assertTrue("task: search result | query: une photo de Jardin" in embedder.texts)
        assertFalse("« sport » est déjà connu du modèle", embedder.texts.any { "SPORT" in it })
        embedder.texts.clear()
        assertEquals(ranked, rank("J'ai planté des tomates", known = listOf("SPORT", "Jardin")))
        assertEquals("le tag n'est calculé qu'une fois", listOf("title: none | text: J'ai planté des tomates"), embedder.texts)
    }

    @Test
    fun `une photo n'est regardee qu'une fois, et oubliee avec elle`() {
        import(good)
        val file = File(app.cacheDir, "p.jpg")
        file.outputStream().use { createBitmap(40, 30).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        val day = LocalDate.of(2026, 9, 16)
        val name = runBlocking {
            app.photos.add(day, listOf("file://${file.path}"))
            app.database.photoDao().observe(day).first().single().file
        }
        assertEquals("le texte, puis la photo", 2, rank("Balade", listOf(name)).size)
        assertEquals(1, rank("", listOf(name)).size)
        assertEquals(1, embedder.photos)
        ai.forgetAllBut(setOf(name))
        rank("", listOf(name))
        assertEquals(1, embedder.photos)
        ai.forgetAllBut(emptySet())
        rank("", listOf(name))
        assertEquals(2, embedder.photos)
        assertEquals("une photo perdue ne bloque rien", emptyList<List<String>>(), rank("", listOf("00000000-0000-0000-0000-000000000009.jpg")))
    }

    @Test
    fun `une panne du moteur se voit, et n'empeche pas de recommencer`() {
        import(good)
        ai.open = { error("modèle refusé") }
        assertTrue(runCatching { rank("Balade") }.isFailure)
        ai.open = { embedder }
        assertEquals(1, rank("Balade").size)
    }
}
