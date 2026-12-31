package fr.timothesandt.pixelyear.photo

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.Backup
import fr.timothesandt.pixelyear.data.BackupArchive
import fr.timothesandt.pixelyear.data.BackupException
import fr.timothesandt.pixelyear.data.BackupFile
import fr.timothesandt.pixelyear.data.DayEntity
import fr.timothesandt.pixelyear.data.MomentEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoStoreTest {
    private val app = ApplicationProvider.getApplicationContext<PixelYearApplication>()
    private val day = LocalDate.of(2026, 9, 16)
    private val folder = File(app.filesDir, "photos")
    private val journal get() = app.database.journalDao()

    @After
    fun close() = app.database.close()

    /** Une image de test : moitié gauche rouge, moitié droite bleue. */
    private fun image(name: String, width: Int = 400, height: Int = 200, change: (ExifInterface) -> Unit = {}): File {
        val bitmap = createBitmap(width, height)
        bitmap.eraseColor(Color.RED)
        for (x in width / 2 until width) for (y in 0 until height) bitmap.setPixel(x, y, Color.BLUE)
        val file = File(app.cacheDir, name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file).apply(change).saveAttributes()
        return file
    }

    private fun address(file: File) = "file://${file.path}"
    private fun add(vararg files: File, date: LocalDate = day) = runBlocking { app.photos.add(date, files.map(::address)) }
    private fun photos() = runBlocking { app.database.photoDao().all() }
    private fun files() = folder.list().orEmpty().toSet()
    private fun leftovers() = app.filesDir.list().orEmpty().filter { it.startsWith("import-") }

    @Test
    fun `la copie est droite, reduite, sans position, et l'original intact`() {
        val original = image("grande.jpg", width = 3000, height = 1500) {
            it.setAttribute(ExifInterface.TAG_ORIENTATION, "${ExifInterface.ORIENTATION_ROTATE_90}")
            it.setLatLong(48.85, 2.35)
            it.setAttribute(ExifInterface.TAG_MODEL, "Téléphone")
        }
        val before = original.readBytes()
        assertEquals(0, add(original))
        assertTrue(before.contentEquals(original.readBytes()))

        val copy = app.photos.file(photos().single())
        val exif = ExifInterface(copy)
        assertNull(exif.latLong)
        assertNull(exif.getAttribute(ExifInterface.TAG_MODEL))
        val bitmap = PhotoFiles.read(copy, 10_000)
        assertEquals("debout", 1024 to 2048, bitmap.width to bitmap.height)
        // Tournée d'un quart de tour à droite, la gauche passe en haut.
        assertTrue(Color.red(bitmap.getPixel(512, 200)) > 200)
        assertTrue(Color.blue(bitmap.getPixel(512, 1800)) > 200)
    }

    @Test
    fun `un jour peut n'avoir que des photos, et disparait avec la derniere`() {
        add(image("a.jpg"), image("b.jpg"))
        assertEquals(DayEntity(day), runBlocking { journal.findDay(day) })
        assertEquals(2, files().size)
        runBlocking { app.photos.remove(photos().first()) }
        assertEquals(photos().map { it.file }.toSet(), files())
        runBlocking { app.photos.remove(photos().first()) }
        assertNull(runBlocking { journal.findDay(day) })
        assertTrue(files().isEmpty())
    }

    @Test
    fun `retirer la derniere photo garde une journee notee`() {
        runBlocking { journal.saveDay(day, 74, null) }
        add(image("a.jpg"))
        runBlocking { app.photos.remove(photos().single()) }
        assertEquals(74, runBlocking { journal.findDay(day) }!!.globalScore)
    }

    @Test
    fun `annuler la note du widget ne perd pas les photos`() {
        runBlocking { app.widgets.quickRate(day, 70).join() }
        add(image("a.jpg"))
        runBlocking { app.widgets.undoQuickRate(day).join() }
        assertEquals(1, photos().size)
        assertNull(runBlocking { journal.findDay(day) }!!.globalScore)
    }

    @Test
    fun `une image illisible est comptee, les autres passent, sans fichier orphelin`() {
        val broken = File(app.cacheDir, "x.jpg").apply { writeText("pas une image") }
        assertEquals(2, add(image("a.jpg"), broken, File(app.cacheDir, "absente.jpg")))
        assertEquals(photos().map { it.file }.toSet(), files())
        assertEquals(1, files().size)
    }

    @Test
    fun `les restes d'un arret sont effaces au lancement suivant`() {
        add(image("a.jpg"))
        File(folder, "00000000-0000-0000-0000-000000000009.jpg").writeText("orphelin")
        app.photos.newStaging()
        runBlocking { app.photos.sweep().join() }
        assertEquals(photos().map { it.file }.toSet(), files())
        assertTrue(leftovers().isEmpty())
        // Après une rotation, un import peut attendre : il n'est pas effacé.
        app.photos.newStaging()
        runBlocking { app.photos.sweep().join() }
        assertEquals(1, leftovers().size)
    }

    private fun export(): ByteArray = ByteArrayOutputStream().also { out ->
        runBlocking { app.photos.export(withPhotos = true) { backup, fileOf -> BackupArchive.write(backup, out, fileOf) } }
    }.toByteArray()

    private fun read(bytes: ByteArray): Pair<Backup, File> {
        val staging = app.photos.newStaging()
        return BackupArchive.read(bytes.inputStream(), staging, PhotoFiles::isImage) to staging
    }

    @Test
    fun `aller-retour avec les photos, qui remplace tout sans orphelin`() {
        runBlocking { journal.saveDay(day, 74, "Fête") }
        add(image("a.jpg"), image("b.jpg", width = 300), date = day)
        val contents = photos().map { app.photos.file(it).readBytes().toList() }
        val archive = export()

        runBlocking { journal.saveDay(day, 10, "Changé") }
        add(image("c.jpg"), date = day.plusDays(1))
        val (backup, staging) = read(archive)
        assertEquals("rien n'a encore changé", 3, photos().size)
        runBlocking { app.photos.replaceAll(backup, staging) }
        assertEquals(74, runBlocking { journal.findDay(day) }!!.globalScore)
        assertEquals(contents, photos().map { app.photos.file(it).readBytes().toList() })
        assertEquals(photos().map { it.file }.toSet(), files())
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun `sans photos, l'export est le fichier habituel et l'import retire celles de l'app`() {
        add(image("a.jpg"))
        var text = ""
        runBlocking { app.photos.export(withPhotos = false) { backup, _ -> text = BackupFile.write(backup) } }
        val (backup, staging) = read(text.toByteArray())
        runBlocking { app.photos.replaceAll(backup, staging) }
        assertTrue(photos().isEmpty() && files().isEmpty())
    }

    /** Refait [archive] en changeant ses entrées. */
    private fun rewrite(archive: ByteArray, change: (String, ByteArray) -> Pair<String, ByteArray>?): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            java.util.zip.ZipInputStream(archive.inputStream()).use { source ->
                generateSequence { source.nextEntry }.forEach { entry ->
                    change(entry.name, source.readBytes())?.let { (name, bytes) ->
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(bytes)
                        zip.closeEntry()
                    }
                }
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `une archive abimee est refusee et n'efface rien`() {
        add(image("a.jpg"))
        val archive = export()
        val broken = mapOf(
            "coupée" to archive.copyOf(archive.size / 2),
            "photo absente" to rewrite(archive) { name, bytes -> (name to bytes).takeIf { name.endsWith(".json") } },
            "photo qui n'en est pas une" to
                rewrite(archive) { name, bytes -> name to if (name.endsWith(".jpg")) "texte".toByteArray() else bytes },
            "sans données" to rewrite(archive) { name, bytes -> (name to bytes).takeIf { name.endsWith(".jpg") } },
        )
        broken.forEach { (name, bytes) -> assertThrows(name, BackupException.Invalid::class.java) { read(bytes) } }
        assertEquals(1, photos().size)
        assertEquals(1, files().size)
    }

    @Test
    fun `un nom piege dans l'archive n'ecrit jamais ailleurs`() {
        add(image("a.jpg"))
        val evil = "evil".toByteArray()
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            listOf("photos/../../evil.jpg", "../evil.jpg", "/evil.jpg", "photos/sous/evil.jpg", "photos/evil.jpg").forEach {
                zip.putNextEntry(ZipEntry(it))
                zip.write(evil)
                zip.closeEntry()
            }
            rewrite(export()) { name, bytes ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
                null
            }
        }
        val (backup, staging) = read(out.toByteArray())
        assertEquals(backup.content.photos.map { it.file }, staging.list().orEmpty().toList())
        assertFalse(app.filesDir.parentFile!!.walkTopDown().any { it.name == "evil.jpg" })
    }

    @Test
    fun `si la base refuse l'import, tout est rendu`() {
        add(image("a.jpg"))
        val before = files()
        val (backup, staging) = read(export())
        val orphan = MomentEntity(date = LocalDate.of(2030, 1, 1), time = LocalTime.NOON, globalScore = 1)
        val refused = backup.copy(content = backup.content.copy(moments = listOf(orphan)))
        assertTrue(runCatching { runBlocking { app.photos.replaceAll(refused, staging) } }.isFailure)
        assertEquals(before, files())
        assertEquals(1, photos().size)
    }

    @Test
    fun `plus de place - refuse avant de remplir le telephone`() {
        add(image("a.jpg"))
        val archive = export()
        assertThrows(BackupException.NoSpace::class.java) {
            BackupArchive.read(archive.inputStream(), app.photos.newStaging(), PhotoFiles::isImage, hasRoom = { false })
        }
    }

    @Test
    fun `les photos d'une journee sont observees dans l'ordre d'ajout`() {
        add(image("a.jpg"), image("b.jpg"))
        val observed = runBlocking { app.database.photoDao().observe(day).first() }
        assertEquals(photos(), observed)
    }
}
