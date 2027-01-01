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
import fr.timothesandt.pixelyear.data.DeletionImpact
import fr.timothesandt.pixelyear.data.MomentEntity
import fr.timothesandt.pixelyear.data.PeriodEntity
import fr.timothesandt.pixelyear.data.StoredPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowStatFs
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

    @Before
    fun setUp() {
        app.videoReader = FakeVideos
        // Robolectric annonce sinon un téléphone plein.
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 500_000, 500_000)
    }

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
    fun `la copie est droite, reduite, avec son lieu et sa date, et l'original intact`() {
        val original = image("grande.jpg", width = 3000, height = 1500) {
            it.setAttribute(ExifInterface.TAG_ORIENTATION, "${ExifInterface.ORIENTATION_ROTATE_90}")
            it.setLatLong(48.85, 2.35)
            it.setAltitude(35.0)
            it.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:09:16 14:30:00")
            it.setAttribute(ExifInterface.TAG_MODEL, "Téléphone")
            it.setAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER, "123")
        }
        val before = original.readBytes()
        assertEquals(emptyMap<String, CopyFailure>(), add(original))
        assertTrue(before.contentEquals(original.readBytes()))

        val copy = app.photos.file(photos().single())
        val exif = ExifInterface(copy)
        assertArrayEquals(doubleArrayOf(48.85, 2.35), exif.latLong, 0.0001)
        assertEquals(35.0, exif.getAltitude(0.0), 0.1)
        assertEquals("2026:09:16 14:30:00", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("déjà droite", 0, exif.rotationDegrees)
        assertNull(exif.getAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER))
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
        assertEquals(List(2) { CopyFailure.UNREADABLE }, add(image("a.jpg"), broken, File(app.cacheDir, "absente.jpg")).values.toList())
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
        runBlocking { app.photos.export(photos = true, videos = true) { backup, fileOf, _ -> BackupArchive.write(backup, out, fileOf, app.photos::infoOf) } }
    }.toByteArray()

    private fun read(bytes: ByteArray): Pair<Backup, File> {
        val staging = app.photos.newStaging()
        return BackupArchive.read(bytes.inputStream(), staging, app.photos::isMedia) to staging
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
        runBlocking { app.photos.export(photos = false, videos = false) { backup, _, _ -> text = BackupFile.write(backup) } }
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
            listOf("photos/../../evil.jpg", "../evil.jpg", "/evil.jpg", "photos/sous/evil.jpg", "photos/evil.jpg", "infos/../evil.jpg", "infos/evil.jpg.json").forEach {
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
        assertEquals(backup.content.photos.flatMap { listOf(it.file, "${it.file}.json") }.toSet(), staging.list().orEmpty().toSet())
        assertFalse(app.filesDir.parentFile!!.walkTopDown().any { it.name.startsWith("evil.jpg") })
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
            BackupArchive.read(archive.inputStream(), app.photos.newStaging(), app.photos::isMedia, hasRoom = { false })
        }
    }

    @Test
    fun `les photos d'une journee sont observees dans l'ordre d'ajout`() {
        add(image("a.jpg"), image("b.jpg"))
        val observed = runBlocking { app.database.photoDao().observe(day).first() }
        assertEquals(photos(), observed)
    }

    private val periods get() = app.database.periodDao()
    private fun period(start: Int = 1, score: Int? = 60, text: String? = "Voyage", id: Long = 0) =
        PeriodEntity(id, LocalDate.of(2026, 9, start), LocalDate.of(2026, 9, start + 3), score, text)
    private fun save(period: PeriodEntity, vararg files: File, scores: Map<Long, Int> = emptyMap()) =
        runBlocking { app.photos.savePeriod(period, scores, files.map(::address)) }
    private fun records() = runBlocking { periods.all() }
    private fun known() = runBlocking { app.database.photoDao().files() }.toSet()

    @Test
    fun `une periode s'enregistre avec ses photos, qui la suivent jusqu'a sa suppression`() {
        assertEquals(emptyMap<String, CopyFailure>(), save(period(), image("a.jpg"), image("b.jpg")))
        val record = records().single()
        assertEquals(2, record.photos.size)
        assertEquals(record.photos.map { it.file }.toSet(), files())
        assertNull("pas sur ses jours", runBlocking { journal.findDay(record.period.start) })
        runBlocking { periods.setDays(record.period.id, day, day.plusDays(1)) }
        save(record.period.copy(score = 20))
        assertEquals(2, records().single().photos.size)
        add(image("c.jpg"))
        assertEquals(3, runBlocking { app.database.photoDao().count() })

        runBlocking { app.photos.removePeriod(record.period.id) }
        assertTrue(records().isEmpty())
        assertEquals("celle de la journée reste", photos().map { it.file }.toSet(), files())
    }

    @Test
    fun `le nettoyage au lancement garde les photos des periodes`() {
        save(period(), image("a.jpg"))
        add(image("b.jpg"))
        val before = files()
        File(folder, "00000000-0000-0000-0000-000000000009.jpg").writeText("orphelin")
        runBlocking { app.photos.sweep().join() }
        assertEquals(before, files())
        assertEquals(known(), files())
    }

    @Test
    fun `une photo choisie qui ne se lit plus - rien n'est enregistre, et on sait laquelle`() {
        val gone = File(app.cacheDir, "partie.jpg")
        assertEquals(mapOf(address(gone) to CopyFailure.UNREADABLE), save(period(), image("a.jpg"), gone))
        assertTrue(records().isEmpty() && files().isEmpty())
        // Refusée par la base : aucune copie ne reste non plus.
        app.database.openHelper.writableDatabase.execSQL("CREATE TRIGGER refus BEFORE INSERT ON period_photos BEGIN SELECT RAISE(ABORT, 'non'); END")
        assertTrue(runCatching { save(period(), image("b.jpg")) }.isFailure)
        assertTrue(records().isEmpty() && files().isEmpty())
    }

    @Test
    fun `supprimer une categorie garde une periode qui a des photos, jusqu'a la derniere`() {
        val criteria = app.database.criterionDao()
        val work = runBlocking { criteria.add("Voyages") }
        save(period(1, null, null), image("a.jpg"), scores = mapOf(work to 40))
        save(period(5, null, null), scores = mapOf(work to 40))
        val impact = DeletionImpact.of(emptyList(), work, records())
        assertEquals(2 to 1, impact.periods to impact.emptiedPeriods)
        runBlocking { criteria.deleteForever(work) }
        val kept = records().single()
        assertEquals(1, kept.period.start.dayOfMonth)
        // Elle se modifie, s'exporte et s'importe encore.
        save(kept.period.copy(manuallyMemorable = true))
        val (backup, staging) = read(export())
        runBlocking { app.photos.replaceAll(backup, staging) }
        val back = records().single()
        assertTrue(back.period.manuallyMemorable && back.photos.size == 1)
        assertEquals(known(), files())

        runBlocking { app.photos.remove(back.photos.single()) }
        assertTrue("plus rien à garder", records().isEmpty() && files().isEmpty())
    }

    @Test
    fun `retirer la derniere photo garde une periode notee`() {
        save(period(), image("a.jpg"))
        runBlocking { app.photos.remove(records().single().photos.single()) }
        assertEquals(60, records().single().period.score)
        assertTrue(files().isEmpty())
    }

    @Test
    fun `aller-retour des photos de journees et de periodes, chacune a sa place`() {
        add(image("a.jpg", width = 100))
        save(period(1), image("b.jpg", width = 300), image("c.jpg", width = 200))
        save(period(8, 70, null))
        fun widths(names: List<String>) = names.map { PhotoFiles.read(File(folder, it), 5000).width }
        val (backup, staging) = read(export())
        assertEquals(3, backup.content.photoFiles.size)
        runBlocking { app.photos.replaceAll(backup, staging) }
        assertEquals(listOf(100), widths(photos().map { it.file }))
        assertEquals(listOf(listOf(300, 200), emptyList()), records().map { record -> widths(record.photos.sortedBy { it.id }.map { it.file }) })
        assertEquals(known(), files())
    }

    private fun moment(hour: Int, date: LocalDate = day) =
        runBlocking { journal.saveMoment(MomentEntity(date = date, time = LocalTime.of(hour, 0), globalScore = 60, reason = "$hour h")) }
    private fun addTo(moment: Long, vararg files: File, date: LocalDate = day) =
        runBlocking { app.photos.add(date, files.map(::address), moment) }

    /** La largeur de chaque photo, et le texte du moment où elle est rangée. */
    private fun placesByWidth() = runBlocking { app.database.backupDao().readAll() }.run {
        photos.associate { photo -> photo.file.let { if (photo.duration != null) 0 else PhotoFiles.read(File(folder, it), 5000).width } to moments.find { it.id == photo.momentId }?.reason }
    }

    @Test
    fun `aller-retour des photos et videos de moments, chacune dans le sien`() {
        moment(9, day.minusDays(1))
        val evening = moment(20)
        val noon = moment(12)
        addTo(evening, image("a.jpg", width = 100), video())
        addTo(noon, image("b.jpg", width = 200))
        add(image("c.jpg", width = 300))
        val before = placesByWidth()
        assertEquals(mapOf(100 to "20 h", 0 to "20 h", 200 to "12 h", 300 to null), before)
        val (backup, staging) = read(export())
        runBlocking { app.photos.replaceAll(backup, staging) }
        assertEquals(before, placesByWidth())
        assertEquals(known(), files())

        // Sans les vidéos, le moment ne doit pas nommer celle qui manque.
        var text = ""
        runBlocking { app.photos.export(photos = true, videos = false) { kept, _, _ -> text = BackupFile.write(kept) } }
        assertEquals(3, BackupFile.read(text).content.photos.size)
    }

    @Test
    fun `un moment supprime pendant la copie laisse ses photos a la journee`() {
        val moment = moment(12)
        app.videoReader = object : VideoReader by FakeVideos {
            override fun duration(file: File): Long? = FakeVideos.duration(file).also { runBlocking { journal.deleteMoment(moment) } }
        }
        assertEquals(emptyMap<String, CopyFailure>(), addTo(moment, video(), image("a.jpg")))
        assertEquals(listOf<Long?>(null, null), photos().map { it.momentId })
        assertEquals("le moment d'un autre jour", emptyMap<String, CopyFailure>(), addTo(moment(9, day.plusDays(1)), image("b.jpg")))
        assertEquals(listOf(day to null), photos().drop(2).map { it.date to it.momentId })
    }

    @Test
    fun `retirer une photo d'un moment la retire de la journee, pas le moment`() {
        val moment = moment(12)
        addTo(moment, image("a.jpg"))
        runBlocking { app.photos.remove(photos().single()) }
        assertTrue(photos().isEmpty() && files().isEmpty())
        assertEquals(1, runBlocking { journal.observeRecord(day).first() }!!.moments.size)
    }

    @Test
    fun `export sans photos - une periode qui n'avait qu'elles n'y est pas, et le fichier se lit`() {
        val work = runBlocking { app.database.criterionDao().add("Voyages") }
        save(period(1, null, null), image("a.jpg"), scores = mapOf(work to 40))
        save(period(8), image("b.jpg"))
        runBlocking { app.database.criterionDao().deleteForever(work) }
        assertEquals(2, records().size)
        var text = ""
        runBlocking { app.photos.export(photos = false, videos = false) { backup, _, _ -> text = BackupFile.write(backup) } }
        val content = BackupFile.read(text).content
        assertEquals(listOf("Voyage"), content.periods.map { it.text })
        assertTrue(content.photoFiles.isEmpty())
    }

    @Test
    fun `une photo sans lieu n'en gagne pas, et l'export puis l'import gardent celui des autres`() {
        add(image("sans.jpg"))
        assertNull(ExifInterface(app.photos.file(photos().single())).latLong)
        // Ce qu'Android donne quand il cache le lieu.
        add(
            image("cache.jpg") {
                listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE).forEach { tag -> it.setAttribute(tag, "0/1,0/1,0/1") }
                listOf(ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE_REF).forEach { tag -> it.setAttribute(tag, "") }
            },
        )
        assertNull(ExifInterface(app.photos.file(photos().last())).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        add(image("avec.jpg") { it.setLatLong(-33.86, 151.21) }, video())
        fun contents() = photos().map { app.photos.file(it).readBytes().toList() }
        val before = contents()
        val (backup, staging) = read(export())
        runBlocking { app.photos.replaceAll(backup, staging) }
        assertEquals(before, contents())
        val places = photos().filter { it.duration == null }.map { ExifInterface(app.photos.file(it)).latLong?.toList() }
        assertEquals(listOf(null, null, listOf(-33.86, 151.21)), places.map { place -> place?.map { Math.round(it * 100) / 100.0 } })
    }

    private fun video(name: String = "v.mp4", bytes: ByteArray = FakeVideos.mp4()) = File(app.cacheDir, name).apply { writeBytes(bytes) }
    private fun File.text() = readText(Charsets.ISO_8859_1)

    @Test
    fun `une video est copiee octet pour octet, lieu compris, quel que soit son format`() {
        val original = video()
        val webm = video("w.webm", FakeVideos.webm())
        assertEquals(emptyMap<String, CopyFailure>(), add(original, webm, image("a.jpg")))
        val stored = photos().filter { it.duration != null }
        assertEquals(List(2) { FakeVideos.LENGTH }, stored.map { it.duration })
        assertEquals(listOf(original, webm).map { it.readBytes().toList() }, stored.map { app.photos.file(it).readBytes().toList() })
        assertTrue(app.photos.file(stored.first()).text().contains(FakeVideos.PLACE))
        assertEquals("ni fichier provisoire", photos().map { it.file }.toSet(), files())
        assertEquals(2 to original.length() + webm.length(), runBlocking { app.photos.kept(videos = true) })
    }

    @Test
    fun `une fausse video est refusee, sans reste`() {
        val fake = video("faux.mp4", FakeVideos.mp4().toString(Charsets.ISO_8859_1).replace("IMAGES", "rien!!").toByteArray(Charsets.ISO_8859_1))
        assertEquals(mapOf(address(fake) to CopyFailure.UNREADABLE), add(fake))
        assertTrue(photos().isEmpty() && files().isEmpty())
    }

    @Test
    fun `annuler une copie ne garde rien de ce qu'elle ajoutait`() {
        // La première est déjà copiée quand la lecture de la deuxième déclenche l'annulation.
        var read = 0
        app.videoReader = object : VideoReader by FakeVideos {
            override fun duration(file: File): Long? = FakeVideos.duration(file).also { if (++read == 2) app.photos.cancelCopy() }
        }
        assertTrue(runCatching { add(video("1.mp4"), video("2.mp4"), video("3.mp4")) }.exceptionOrNull() is CancellationException)
        assertEquals(2, read)
        assertTrue(photos().isEmpty() && files().isEmpty())
        assertNull(app.photos.copying.value)
        app.videoReader = FakeVideos
        assertEquals("et la suivante marche", 0, add(video()).size)
    }

    @Test
    fun `une periode supprimee pendant la copie - l'echec est rendu, sans reste`() {
        assertEquals(listOf(CopyFailure.UNREADABLE), runBlocking { app.photos.add(99L, listOf(address(image("a.jpg")))) }.values.toList())
        assertTrue(files().isEmpty())
    }

    @Test
    fun `la seule note d'une periode disparait pendant la copie - ses videos suffisent, sans elles rien n'est enregistre`() {
        fun saveWhileDeleting(vararg files: File): Map<String, CopyFailure> {
            val category = runBlocking { app.database.criterionDao().add("Loisirs") }
            app.videoReader = object : VideoReader by FakeVideos {
                override fun duration(file: File): Long? = FakeVideos.duration(file).also { runBlocking { app.database.criterionDao().deleteForever(category) } }
            }
            if (files.isEmpty()) runBlocking { app.database.criterionDao().deleteForever(category) }
            return save(period(score = null, text = null), *files, scores = mapOf(category to 40))
        }
        assertEquals(0, saveWhileDeleting(video()).size)
        assertEquals(1, records().single().photos.size)
        assertTrue(runCatching { saveWhileDeleting() }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(1, records().size)
    }

    @Test
    fun `periode et categorie supprimees pendant une longue copie - la saisie est gardee quand meme`() {
        val category = runBlocking { app.database.criterionDao().add("Loisirs") }
        save(period())
        val old = records().single().period
        app.videoReader = object : VideoReader by FakeVideos {
            override fun duration(file: File): Long? = FakeVideos.duration(file).also {
                runBlocking {
                    periods.delete(old.id)
                    app.database.criterionDao().deleteForever(category)
                }
            }
        }
        assertEquals(0, save(old.copy(text = "Corrigé"), video(), scores = mapOf(category to 40)).size)
        val saved = records().single()
        assertEquals("Corrigé", saved.period.text)
        assertEquals(1, saved.photos.size)
        assertEquals(0, saved.scores.size)
    }

    @Test
    fun `annuler arrete la copie en cours, pas celle qui attend derriere`() {
        val second = address(image("b.jpg"))
        var waiting: Deferred<Map<String, CopyFailure>>? = null
        app.videoReader = object : VideoReader by FakeVideos {
            override fun duration(file: File): Long? = FakeVideos.duration(file).also {
                // Demandée pendant la première : elle attend son tour.
                waiting = CoroutineScope(Dispatchers.Unconfined).async { app.photos.add(day, listOf(second)) }
                app.photos.cancelCopy()
            }
        }
        assertTrue(runCatching { add(video("1.mp4")) }.exceptionOrNull() is CancellationException)
        assertEquals(emptyMap<String, CopyFailure>(), runBlocking { checkNotNull(waiting).await() })
        assertEquals(listOf(null), photos().map { it.duration })
        assertEquals(1, files().size)
    }

    @Test
    fun `retirer plusieurs - toutes ou aucune, et une journee qui n'avait qu'elles disparait`() {
        add(image("a.jpg"), image("b.jpg"), video())
        val (a, b, film) = photos()
        runBlocking {
            assertTrue(app.database.photoDao().hasOnlyPhotos(day))
            app.photos.load(film.file, 50)
            assertEquals(app.photos.file(a).length() + app.photos.file(film).length(), app.photos.sizeOf(listOf(a, film)))
            app.photos.remove(listOf(a, film))
        }
        assertEquals(listOf(b), photos())
        assertEquals(setOf(b.file), files())
        assertEquals("l'image fixe aussi", 0, File(app.cacheDir, "posters").list().orEmpty().size)
        runBlocking { app.photos.remove(listOf(b)) }
        assertNull(runBlocking { journal.findDay(day) })
    }

    @Test
    fun `retirer plusieurs - refuse par la base, rien ne part`() {
        add(image("a.jpg"), image("b.jpg"))
        app.database.openHelper.writableDatabase.execSQL("CREATE TRIGGER refus BEFORE DELETE ON photos WHEN OLD.id = 2 BEGIN SELECT RAISE(ABORT, 'non'); END")
        assertTrue(runCatching { runBlocking { app.photos.remove(photos()) } }.isFailure)
        assertEquals(2, photos().size)
        assertEquals(2, files().size)
        runBlocking { journal.saveDay(day, 50, null) }
        assertFalse("une journée notée reste", runBlocking { app.database.photoDao().hasOnlyPhotos(day) })
    }

    private fun infoOf(photo: StoredPhoto) = runBlocking { app.database.mediaInfoDao().find(photo.file) }
    private fun describe(photo: StoredPhoto) = runBlocking { app.photos.describe(photo) }

    private fun rich(name: String) = image(name, width = 3000, height = 1500) {
        it.setLatLong(48.85, 2.35)
        mapOf(
            ExifInterface.TAG_MODEL to "Pixel 8", ExifInterface.TAG_F_NUMBER to "1.8", ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY to "50",
            ExifInterface.TAG_DATETIME_ORIGINAL to "2026:09:16 14:30:00", ExifInterface.TAG_USER_COMMENT to "Lac", ExifInterface.TAG_ORIENTATION to "6",
        ).forEach { (tag, value) -> it.setAttribute(tag, value) }
    }

    @Test
    fun `les informations de l'original sont gardees, et la copie n'est jamais prise pour lui`() {
        add(rich("riche.jpg"), video())
        val (photo, film) = photos()
        assertEquals(listOf(false, false), photos().map { it.toComplete })
        val described = describe(photo)
        assertTrue(described.complete)
        assertEquals("debout", 1500 to 3000, described.info.dimensions)
        assertEquals(1024 to 2048, described.copy)
        assertEquals("f/1,8 · ISO 50", described.info.exposure)
        assertEquals("Pixel 8", described.info.camera)
        assertEquals("Lac", described.info.fields["UserComment"])
        assertEquals(48.85, described.info.place!!.latitude, 0.001)
        assertEquals(1080 to 1920, describe(film).info.dimensions)
        assertNull(describe(film).copy)
        runBlocking { app.photos.remove(photo) }
        assertNull("parties avec elle", infoOf(photo))
        assertNotNull(infoOf(film))
    }

    @Test
    fun `export puis import gardent les informations, et l'etat de chacune`() {
        add(rich("a.jpg"), image("b.jpg"))
        val before = photos().map { infoOf(it) }
        app.database.openHelper.writableDatabase.execSQL("UPDATE photos SET to_complete = 1 WHERE id = 2")
        val (backup, staging) = read(export())
        runBlocking { app.photos.replaceAll(backup, staging) }
        assertEquals(before, photos().map { infoOf(it) })
        assertEquals(listOf(false, true), photos().map { it.toComplete })
        runBlocking { app.photos.removePeriod(1) }
        assertEquals(2, photos().mapNotNull { infoOf(it) }.size)
    }

    @Test
    fun `informations abimees ou trop grosses dans une archive`() {
        add(rich("a.jpg"))
        val archive = export()
        val broken = rewrite(archive) { name, bytes -> name to if (name.startsWith("infos/")) "pas du JSON".toByteArray() else bytes }
        val (backup, staging) = read(broken)
        runBlocking { app.photos.replaceAll(backup, staging) }
        assertNull("la photo reste, sans elles", infoOf(photos().single()))
        val huge = rewrite(archive) { name, bytes -> name to if (name.startsWith("infos/")) ByteArray(300_000) else bytes }
        assertThrows(BackupException.Invalid::class.java) { read(huge) }
    }

    @Test
    fun `photo d'avant - on dit ce que la copie a garde, sans donner sa taille pour celle de l'original`() {
        add(rich("a.jpg"))
        app.database.openHelper.writableDatabase.execSQL("DELETE FROM media_info")
        val described = describe(photos().single())
        assertFalse(described.complete)
        assertNull(described.info.dimensions)
        assertEquals(1024 to 2048, described.copy)
        assertEquals(2026, described.info.takenAt?.first?.year)
        assertNull(described.info.camera)
    }

    @Test
    fun `trop gros pour la place libre - rien n'est copie`() {
        ShadowStatFs.registerStats(app.filesDir.path, 1_000_000, 1, 1)
        try {
            assertEquals(setOf(CopyFailure.NO_ROOM), add(video(), image("a.jpg")).values.toSet())
            assertTrue(photos().isEmpty() && files().isEmpty())
        } finally {
            ShadowStatFs.reset()
        }
    }

    @Test
    fun `l'image fixe d'une video est refaite si besoin et part avec elle`() {
        add(video())
        val stored = photos().single()
        val posters = File(app.cacheDir, "posters")
        assertEquals(32, runBlocking { app.photos.load(stored.file, 200) }!!.width)
        assertEquals(listOf("${stored.file}.jpg"), posters.list()!!.toList())
        posters.deleteRecursively()
        assertTrue(runBlocking { app.photos.load(stored.file, 200) } != null)
        runBlocking { app.photos.remove(stored) }
        assertTrue(files().isEmpty() && posters.list()!!.isEmpty())
    }

    @Test
    fun `export des photos et des videos a part, et retour complet`() {
        add(image("a.jpg"), video())
        save(period(1, null, "Voyage"), video("p.mp4", FakeVideos.mp4(5_000)))
        fun export(photos: Boolean, videos: Boolean): Pair<Backup, File> {
            val out = ByteArrayOutputStream()
            runBlocking { app.photos.export(photos, videos) { backup, fileOf, _ -> BackupArchive.write(backup, out, fileOf, app.photos::infoOf) } }
            return read(out.toByteArray())
        }
        fun Backup.names() = content.photoFiles.map { it.substringAfterLast('.') }.sorted()
        assertEquals(listOf("jpg"), export(photos = true, videos = false).first.names())
        assertEquals(listOf("mp4", "mp4"), export(photos = false, videos = true).first.names())
        val sizes = known().map { app.photos.file(it).length() }.sorted()
        val (backup, staging) = export(photos = true, videos = true)
        runBlocking { app.photos.replaceAll(backup, staging) }
        assertEquals(sizes, known().map { app.photos.file(it).length() }.sorted())
        assertEquals(FakeVideos.LENGTH, records().single().photos.single().duration)
        assertEquals(known(), files())
    }

    @Test
    fun `une video abimee dans l'archive refuse tout l'import`() {
        add(video())
        val broken = rewrite(export()) { name, bytes -> name to if (name.endsWith(".mp4")) ByteArray(50) else bytes }
        assertThrows(BackupException.Invalid::class.java) { read(broken) }
        val misplaced = rewrite(export()) { name, bytes -> name.replace("videos/", "photos/") to bytes }
        assertThrows(BackupException.Invalid::class.java) { read(misplaced) }
        assertEquals(1, photos().size)
    }
}
