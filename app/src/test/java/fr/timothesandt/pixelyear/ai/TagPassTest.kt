package fr.timothesandt.pixelyear.ai

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.TagTarget
import fr.timothesandt.pixelyear.data.names
import fr.timothesandt.pixelyear.domain.TagRanking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TagPassTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val pass get() = app.tagPass
    private val runs get() = app.database.tagRunDao()
    private val tags get() = app.database.tagDao()
    private val journal get() = app.database.journalDao()
    private val day = LocalDate.of(2026, 9, 16)
    private val model = File(app.cacheDir, "modele.litertlm").apply { writeBytes(ByteArray(300_000) { (it % 251).toByte() }) }

    /** Le vecteur même de « plage » : aucune photo ne lui ressemblera plus. */
    private val beach = app.assets.open("tag_vectors.bin").use(TagRanking::read).vectorOf("plage").photo
    private var onPhoto: () -> Unit = {}
    private val embedder = FakeEmbedder({ FloatArray(768) { 0f } }, {
        onPhoto()
        beach
    })

    @Before
    fun setUp() {
        pass.battery = { Battery(80, plugged = false) }
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
    }

    @After
    fun close() {
        runBlocking { pass.pause(); app.widgets.refresh().join() }
        app.database.close()
    }

    private fun installAi() = runBlocking {
        app.localAi.isSupported = true
        app.localAi.model.expect(model)
        app.localAi.open = { embedder }
        app.localAi.model.import(model.toUri()).join()
    }

    private fun addPhotos(count: Int): List<String> = runBlocking {
        val file = File(app.cacheDir, "p.jpg")
        file.outputStream().use { createBitmap(40, 30).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        repeat(count) { app.photos.add(day.plusDays(it.toLong()), listOf("file://${file.path}")) }
        app.database.photoDao().all().map { it.file }
    }

    private fun run() = runBlocking { pass.start().join() }
    private fun at(target: TagTarget) = runBlocking { tags.tagsAt(target) }.map { it.tag }.names()

    @Test
    fun `sans l'IA, les mots-cles lisent les textes des journees, des moments et des periodes, et eux seuls`() = runBlocking {
        listOf("Sport", "Amis").forEach { tags.create(it) }
        journal.saveDay(day, 70, "Foot avec des amis")
        journal.saveDay(day.plusDays(1), 30, "Pas de foot")
        val moment = journal.saveMoment(MomentEntity(date = day, time = LocalTime.NOON, globalScore = 60, reason = "Piscine"))
        val period = app.database.periodDao().save(PeriodEntity(start = day, end = day.plusDays(3), text = "Stage de judo"))
        addPhotos(1)
        assertEquals("la photo ne sera pas lue, et on le dit avant", mapOf(TagPass.Kind.DAYS to TagPass.Count(0, 2), TagPass.Kind.MOMENTS to TagPass.Count(0, 1), TagPass.Kind.PERIODS to TagPass.Count(0, 1)), pass.plan().kinds)
        pass.start().join()
        assertEquals(listOf("Amis", "Sport"), at(TagTarget.Day(day)))
        assertEquals(emptyList<String>(), at(TagTarget.Day(day.plusDays(1))))
        assertEquals(listOf("Sport"), at(TagTarget.Moment(moment)))
        assertEquals(listOf("Sport"), at(TagTarget.Period(period)))
        val placed = tags.observe(TagTarget.Day(day)).first()
        assertTrue("d'après le texte, sans IA", placed.all { it.fromText && it.run != null && it.byAi == false })
        assertEquals(true, runs.last()?.finished)
        assertEquals(0, embedder.photos)
    }

    @Test
    fun `avec l'IA, chaque photo est regardee, et la memoire rendue a la fin`() {
        installAi()
        val files = addPhotos(3)
        assertEquals(mapOf(TagPass.Kind.PHOTOS to TagPass.Count(0, 3)), runBlocking { pass.plan() }.kinds)
        run()
        assertEquals("sûr à trois endroits, le tag est créé", List(3) { listOf("Plage") }, files.map { at(TagTarget.Media(it)) })
        assertEquals(listOf("Plage"), runBlocking { journal.observeRecord(day).first() }?.tags?.names())
        assertEquals(1, embedder.closed)
        assertNull(pass.progress.value)
    }

    @Test
    fun `batterie basse, il s'arrete et rend la memoire, puis reprend la ou il en etait`() {
        installAi()
        addPhotos(3)
        onPhoto = { if (embedder.photos == 1) pass.battery = { Battery(20, plugged = false) } }
        run()
        assertEquals(TagPass.Pause.BATTERY, pass.pause.value)
        assertEquals("deux images lues", 2, embedder.photos)
        assertEquals(1, embedder.closed)
        assertEquals(false, runBlocking { runs.last() }?.finished)
        assertEquals("rien n'est perdu", 2, runBlocking { runs.done(checkNotNull(runs.last()).id) }.size)
        assertEquals(66, runBlocking { pass.left() }?.percent)
        pass.battery = { Battery(20, plugged = true) }
        run()
        assertEquals("la troisième seulement", 3, embedder.photos)
        assertEquals(true, runBlocking { runs.last() }?.finished)
        assertEquals("un seul passage", 1L, runBlocking { runs.last() }?.id)
        assertNull(pass.pause.value)
    }

    @Test
    fun `l'app quittee l'arrete, et il repart quand elle revient`() {
        installAi()
        addPhotos(2)
        onPhoto = { if (embedder.photos == 0) pass.onHidden() }
        run()
        assertEquals(TagPass.Pause.AWAY, pass.pause.value)
        assertEquals(1, embedder.closed)
        onPhoto = {}
        pass.onShown()
        run()
        assertEquals(true, runBlocking { runs.last() }?.finished)
        // Une pause demandée, elle, attend la personne.
        addPhotos(1)
        onPhoto = { pass.pause() }
        run()
        pass.onShown()
        assertEquals(TagPass.Pause.ASKED, pass.pause.value)
    }

    @Test
    fun `une image qui arrete l'app d'un coup est sautee a la reprise`() {
        installAi()
        val files = addPhotos(2)
        app.getSharedPreferences("tag_pass", 0).edit().putString("reading", "media:${files[1]}").putString("suspect", "media:${files[1]}").putInt("stops", 1).commit()
        run()
        assertEquals(1, embedder.photos)
        assertEquals("et elle est comptée", 1, pass.unreadable.value)
        assertEquals(true, runBlocking { runs.last() }?.finished)
    }

    @Test
    fun `une image en cours quand l'app a ete fermee une fois est relue`() {
        installAi()
        val files = addPhotos(2)
        app.getSharedPreferences("tag_pass", 0).edit().putString("reading", "media:${files[1]}").commit()
        run()
        assertEquals(2, embedder.photos)
        assertEquals(0, pass.unreadable.value)
    }

    @Test
    fun `repartir aussitot apres un arret laisse l'ancien finir, et l'arret d'un import ne repart pas seul`() = runBlocking {
        journal.saveDay(day, 50, "Foot avec des amis")
        val first = pass.start()
        pass.onHidden()
        pass.onShown()
        pass.start().join()
        assertEquals(true, first.isCompleted)
        assertEquals(true, runs.last()?.finished)
        pass.start()
        pass.onHidden()
        pass.halt {}
        pass.onShown()
        assertEquals(null, pass.progress.value)
        assertEquals(null, pass.pause.value)
    }

    @Test
    fun `un arret sur une image deja lue ne compte pas contre une autre`() {
        installAi()
        val files = addPhotos(2)
        fun stoppedOn(code: String) = app.getSharedPreferences("tag_pass", 0).edit().putString("reading", code).commit()
        stoppedOn("media:deja-lue.jpg")
        run()
        assertEquals(2, embedder.photos)
        stoppedOn("media:${files[1]}")
        run()
        assertEquals("un seul arrêt sur elle : elle n'est pas sautée", 0, pass.unreadable.value)
    }

    /** Une lecture au milieu d'une image, arrêtée puis relancée : la deuxième attend encore la première. */
    private fun whileReading(check: suspend CoroutineScope.(release: () -> Unit) -> Unit) = runBlocking {
        installAi()
        addPhotos(1)
        val reached = CountDownLatch(1)
        val free = CountDownLatch(1)
        onPhoto = {
            reached.countDown()
            free.await(10, TimeUnit.SECONDS)
        }
        pass.start()
        assertTrue(reached.await(10, TimeUnit.SECONDS))
        pass.onHidden()
        pass.onShown()
        try {
            check(free::countDown)
        } finally {
            free.countDown()
        }
    }

    @Test
    fun `l'arret d'un import attend la lecture d'avant, meme si une autre l'attend deja`() = whileReading { release ->
        var replaced = false
        var closed = 0
        val import = launch(Dispatchers.Default) {
            pass.halt {
                closed = embedder.closed
                replaced = true
            }
        }
        delay(500)
        assertFalse("la base n'est pas remplacée pendant une lecture", replaced)
        release()
        import.join()
        assertTrue(replaced)
        assertEquals("le modèle était déjà rendu", 1, closed)
    }

    @Test
    fun `annuler attend aussi la lecture d'avant`() = whileReading { release ->
        val undone = pass.undo()
        delay(500)
        assertFalse(undone.isCompleted)
        release()
        undone.join()
        assertNull(runs.last())
    }

    @Test
    fun `une image disparue est comptee, et ne bloque pas les autres`() {
        installAi()
        val files = addPhotos(2)
        app.photos.file(files[0]).delete()
        run()
        assertEquals(1, embedder.photos)
        assertEquals(1, pass.unreadable.value)
        assertEquals(true, runBlocking { runs.last() }?.finished)
    }

    @Test
    fun `un moteur en panne se dit, et rien n'est perdu`() {
        installAi()
        addPhotos(1)
        app.localAi.open = { error("refusé") }
        run()
        assertEquals(TagPass.Pause.FAILED, pass.pause.value)
        app.localAi.open = { embedder }
        run()
        assertEquals(1, embedder.photos)
    }

    @Test
    fun `un ecran qui demande des idees pendant la lecture passe entre deux images`() {
        installAi()
        runBlocking {
            app.localAi.keepOpen()
            assertEquals(5, app.localAi.rank("Balade", emptyList(), emptyList()).first().size)
            assertEquals("le même modèle sert", 0, embedder.closed)
            app.localAi.release()
            assertEquals(1, embedder.closed)
        }
    }
}
