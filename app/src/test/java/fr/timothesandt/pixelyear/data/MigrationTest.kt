package fr.timothesandt.pixelyear.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.domain.Place
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/** Part d'une vraie base de chaque ancienne version, créée d'après son schéma versionné. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var database: PixelYearDatabase? = null
    private val day = LocalDate.of(2026, 9, 16)

    @After
    fun close() {
        database?.close()
    }

    private fun createOld(version: Int, fill: SQLiteDatabase.() -> Unit) {
        val schema = JSONObject(File("schemas/${PixelYearDatabase::class.java.name}/$version.json").readText())
            .getJSONObject("database")
        val file = context.getDatabasePath(NAME).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val views = schema.optJSONArray("views")
            for (i in 0 until (views?.length() ?: 0)) {
                val view = checkNotNull(views).getJSONObject(i)
                db.execSQL(view.getString("createSql").replace("\${VIEW_NAME}", view.getString("viewName")))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = version
            db.fill()
        }
    }

    /** Room compare lui-même le résultat au schéma actuel : une migration fausse échoue ici. */
    private fun openCurrent(): PixelYearDatabase =
        Room.databaseBuilder(context, PixelYearDatabase::class.java, NAME)
            .addMigrations(*PixelYearDatabase.migrations(context))
            .build()
            .also { database = it }

    private fun SQLiteDatabase.criteria(vararg names: String) = names.forEachIndexed { index, name ->
        execSQL("INSERT INTO criteria (id, name, position, archived) VALUES (?, ?, ?, 0)", arrayOf<Any>(index + 1, name, index))
    }

    @Test
    fun `version 1 - rien n'est perdu`() = runTest {
        createOld(1) {
            criteria("Travail", "Santé")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Présentation', 1)")
            execSQL("INSERT INTO days VALUES ('2026-09-17', NULL, NULL, 0)")
            execSQL("INSERT INTO criterion_scores VALUES ('2026-09-16', 1, 88)")
            execSQL("INSERT INTO moments VALUES (5, '2026-09-16', '08:40', 35, 'Nuit courte', 2)")
            execSQL("INSERT INTO moments VALUES (9, '2026-09-16', '12:30', 60, NULL, NULL)")
        }
        val database = openCurrent()
        val record = database.journalDao().observeRecord(day).first()!!
        assertEquals(DayEntity(day, 74, "Présentation", manuallyMemorable = true), record.day)
        assertEquals(listOf(CriterionScoreEntity(day, 1, 88)), record.scores)
        assertEquals(
            listOf(
                MomentRecord(
                    MomentEntity(5, day, LocalTime.of(8, 40), null, "Nuit courte"),
                    listOf(MomentScoreEntity(5, 2, 35)),
                ),
                MomentRecord(MomentEntity(9, day, LocalTime.of(12, 30), 60, null)),
            ),
            record.moments.sortedBy { it.moment.id },
        )
        assertEquals(2, database.journalDao().observeAllRecords().first().size)
        assertEquals(listOf("Travail", "Santé", "Sommeil"), names(database))

        // Les numéros continuent après les anciens, et supprimer un moment emporte ses notes.
        assertEquals(10L, database.journalDao().saveMoment(MomentEntity(date = day, time = LocalTime.NOON, globalScore = 1)))
        database.journalDao().deleteMoment(5)
        assertEquals(emptyList<MomentScoreEntity>(), database.backupDao().allMomentScores())
    }

    @Test
    fun `version 1 - Sommeil n'est pas ajoute deux fois, meme archive`() = runTest {
        createOld(1) {
            criteria("Travail", " sommeil")
            execSQL("UPDATE criteria SET archived = 1 WHERE id = 2")
        }
        assertEquals(listOf("Travail", " sommeil"), names(openCurrent()))
    }

    @Test
    fun `version 2 - les categories gardent tout et n'ont pas de rappel`() = runTest {
        createOld(2) {
            criteria("Travail", "Sommeil")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, NULL, 0)")
            execSQL("INSERT INTO moments VALUES (3, '2026-09-16', '12:30', NULL, NULL)")
            execSQL("INSERT INTO moment_scores VALUES (3, 2, 40)")
        }
        val database = openCurrent()
        assertEquals(
            listOf(CriterionEntity(1, "Travail", 0), CriterionEntity(2, "Sommeil", 1)),
            database.criterionDao().observeAll().first(),
        )
        assertEquals(40, database.journalDao().observeRecord(day).first()!!.moments.single().value)
        database.criterionDao().setReminder(2, LocalTime.of(9, 0))
        assertEquals(LocalTime.of(9, 0), database.criterionDao().observeAll().first()[1].reminderTime)
    }

    @Test
    fun `des categories toutes supprimees ne reviennent pas au redemarrage`() = runTest {
        val first = PixelYearDatabase.open(context)
        first.criterionDao().observeAll().first().forEach { first.criterionDao().deleteForever(it.id) }
        first.close()
        database = PixelYearDatabase.open(context)
        assertEquals(emptyList<String>(), names(database!!))
    }

    private suspend fun names(database: PixelYearDatabase) = database.criterionDao().observeAll().first().map { it.name }

    @Test
    fun `version 3 - les notes gardees sont celles de la personne`() = runTest {
        createOld(3) {
            criteria("Travail", "Sommeil")
            execSQL("UPDATE criteria SET reminder_time = '09:00' WHERE id = 2")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO criterion_scores VALUES ('2026-09-16', 2, 40)")
        }
        val database = openCurrent()
        val record = database.journalDao().observeRecord(day).first()!!
        assertEquals(DayEntity(day, 74, "Raison", manuallyMemorable = true), record.day)
        assertEquals(listOf(CriterionScoreEntity(day, 2, 40, automatic = false)), record.scores)
        assertEquals(false, database.journalDao().applyAutomatic(day, 2, 90))
        assertEquals(LocalTime.of(9, 0), database.criterionDao().observeAll().first()[1].reminderTime)
    }

    @Test
    fun `version 4 - tout reste, et les periodes s'ajoutent`() = runTest {
        createOld(4) {
            criteria("Travail")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO criterion_scores VALUES ('2026-09-16', 1, 40, 1)")
            execSQL("INSERT INTO days VALUES ('2026-09-17', NULL, NULL, 0)")
            execSQL("INSERT INTO automatic_refusals VALUES ('2026-09-17', 1)")
        }
        val database = openCurrent()
        val record = database.journalDao().observeRecord(day).first()!!
        assertEquals(DayEntity(day, 74, "Raison", manuallyMemorable = true), record.day)
        assertEquals(listOf(CriterionScoreEntity(day, 1, 40, automatic = true)), record.scores)
        assertEquals(1, database.backupDao().allRefusals().size)
        database.periodDao().save(PeriodEntity(start = day, end = day.plusDays(1), score = 50))
        assertEquals(1, database.periodDao().all().size)
    }

    @Test
    fun `version 5 - les periodes restent, et peuvent noter des categories`() = runTest {
        createOld(5) {
            criteria("Travail")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO periods VALUES (3, '2026-09-10', '2026-09-12', 60, 'Rhume')")
            execSQL("INSERT INTO periods VALUES (4, '2026-09-11', '2026-09-20', NULL, 'Voyage')")
        }
        val database = openCurrent()
        val old = PeriodEntity(3, day.minusDays(6), day.minusDays(4), 60, "Rhume")
        assertEquals(
            listOf(PeriodRecord(old), PeriodRecord(PeriodEntity(4, day.minusDays(5), day.plusDays(4), null, "Voyage"))),
            database.periodDao().all(),
        )
        assertEquals(74, database.journalDao().observeRecord(day).first()!!.day.globalScore)
        database.periodDao().save(old, mapOf(1L to 30))
        assertEquals(listOf(PeriodScoreEntity(3, 1, 30)), database.periodDao().all().first().scores)
        assertEquals("les numéros continuent", 5L, database.periodDao().save(old.copy(id = 0)))
    }

    @Test
    fun `version 6 - les periodes restent, sans etoile`() = runTest {
        createOld(6) {
            criteria("Travail")
            execSQL("INSERT INTO periods VALUES (3, '2026-09-10', '2026-09-12', 60, 'Rhume')")
            execSQL("INSERT INTO period_scores VALUES (3, 1, 40)")
        }
        val periods = openCurrent().periodDao()
        val old = PeriodEntity(3, day.minusDays(6), day.minusDays(4), 60, "Rhume", manuallyMemorable = false)
        assertEquals(listOf(PeriodRecord(old, listOf(PeriodScoreEntity(3, 1, 40)))), periods.all())
        periods.setManuallyMemorable(3, true)
        assertEquals(old.copy(manuallyMemorable = true), periods.find(3))
    }

    @Test
    fun `version 7 - tout reste, et une journee peut n'avoir que des photos`() = runTest {
        createOld(7) {
            criteria("Travail")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO periods VALUES (3, '2026-09-01', '2026-09-05', 60, 'Vacances', 1)")
            execSQL("INSERT INTO period_scores VALUES (3, 1, 40)")
        }
        val database = openCurrent()
        assertEquals(DayEntity(day, 74, "Raison", manuallyMemorable = true), database.journalDao().findDay(day))
        assertEquals("Vacances", database.periodDao().all().single().period.text)
        assertEquals(listOf(PeriodScoreEntity(3, 1, 40)), database.periodDao().all().single().scores)
        val photo = PhotoEntity(1, day.plusDays(1), "00000000-0000-0000-0000-000000000001.jpg")
        database.photoDao().add(photo)
        assertEquals(DayEntity(day.plusDays(1)), database.journalDao().findDay(day.plusDays(1)))
        database.photoDao().remove(photo)
        assertEquals("elle disparaît avec sa dernière photo", null, database.journalDao().findDay(day.plusDays(1)))
    }

    @Test
    fun `version 8 - les photos des journees restent, une periode peut en avoir`() = runTest {
        val name = "00000000-0000-0000-0000-00000000000"
        createOld(8) {
            criteria("Travail")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO photos VALUES (4, '2026-09-16', '${name}1.jpg')")
            execSQL("INSERT INTO periods VALUES (3, '2026-09-10', '2026-09-12', 60, 'Rhume', 1)")
        }
        val database = openCurrent()
        assertEquals(listOf(PhotoEntity(4, day, "${name}1.jpg", toComplete = true)), database.photoDao().all())
        val period = PeriodEntity(3, day.minusDays(6), day.minusDays(4), 60, "Rhume", manuallyMemorable = true)
        assertEquals(PeriodRecord(period), database.periodDao().all().single())
        database.periodDao().saveWithPhotos(period, emptyMap(), listOf(PeriodPhotoEntity(periodId = 0, file = "${name}2.jpg")))
        assertEquals(listOf(PeriodPhotoEntity(1, 3, "${name}2.jpg")), database.periodDao().all().single().photos)
        assertEquals(2, database.photoDao().count())
    }

    @Test
    fun `version 9, celle de la v1 - tout reste, et les videos s'ajoutent`() = runTest {
        val name = "00000000-0000-0000-0000-00000000000"
        createOld(9) {
            criteria("Travail")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO photos VALUES (4, '2026-09-16', '${name}1.jpg')")
            execSQL("INSERT INTO periods VALUES (3, '2026-09-10', '2026-09-12', 60, 'Rhume', 1)")
            execSQL("INSERT INTO period_photos VALUES (7, 3, '${name}2.jpg')")
        }
        val database = openCurrent()
        assertEquals(DayEntity(day, 74, "Raison", manuallyMemorable = true), database.journalDao().findDay(day))
        assertEquals(listOf(PhotoEntity(4, day, "${name}1.jpg", toComplete = true)), database.photoDao().all())
        assertEquals(listOf(PeriodPhotoEntity(7, 3, "${name}2.jpg", toComplete = true)), database.periodDao().all().single().photos)
        database.photoDao().add(PhotoEntity(date = day, file = "${name}3.mp4", duration = 1_500))
        assertEquals(1_500L, database.photoDao().all().last().duration)
    }

    @Test
    fun `version 10 - tout reste, et les tags s'ajoutent`() = runTest {
        val name = "00000000-0000-0000-0000-00000000000"
        createOld(10) {
            criteria("Travail")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO photos VALUES (4, '2026-09-16', '${name}1.mp4', 1500)")
            execSQL("INSERT INTO periods VALUES (3, '2026-09-10', '2026-09-12', 60, 'Rhume', 1)")
            execSQL("INSERT INTO period_photos VALUES (7, 3, '${name}2.jpg', NULL)")
        }
        val database = openCurrent()
        assertEquals(DayEntity(day, 74, "Raison", manuallyMemorable = true), database.journalDao().findDay(day))
        assertEquals(listOf(PhotoEntity(4, day, "${name}1.mp4", 1_500, toComplete = true)), database.photoDao().all())
        val period = database.periodDao().all().single()
        assertEquals("Rhume", period.period.text)
        assertEquals(1, period.photos.size)
        database.tagDao().addToDay(day, "Sport")
        database.periodDao().save(period.period, tags = PeriodTags(listOf("Maladie")))
        assertEquals(listOf("Maladie", "Sport"), database.backupDao().readAll().tags.names())
    }

    @Test
    fun `version 11 - tout reste, et aucun moment ne passe dans la nuit`() = runTest {
        createOld(11) {
            criteria("Travail")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO moments VALUES (5, '2026-09-16', '01:30', 60, 'Insomnie')")
            execSQL("INSERT INTO tags VALUES (2, 'Sport', 'sport')")
            execSQL("INSERT INTO day_tags VALUES ('2026-09-16', 2)")
        }
        val content = openCurrent().backupDao().readAll()
        assertEquals(listOf(MomentEntity(5, day, LocalTime.of(1, 30), 60, "Insomnie", afterMidnight = false)), content.moments)
        assertEquals(listOf(DayTagEntity(day, 2)), content.dayTags)
    }

    @Test
    fun `version 12 - tout reste, et seules les photos deja la sont a completer`() = runTest {
        val name = "00000000-0000-0000-0000-00000000000"
        createOld(12) {
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO photos VALUES (4, '2026-09-16', '${name}1.mp4', 1500)")
            execSQL("INSERT INTO periods VALUES (3, '2026-09-10', '2026-09-12', 60, 'Rhume', 1)")
            execSQL("INSERT INTO period_photos VALUES (7, 3, '${name}2.jpg', NULL)")
        }
        val database = openCurrent()
        assertEquals(listOf(PhotoEntity(4, day, "${name}1.mp4", 1_500, toComplete = true)), database.photoDao().all())
        assertEquals(listOf(true), database.periodDao().all().single().photos.map { it.toComplete })
        database.photoDao().add(PhotoEntity(date = day, file = "${name}3.jpg"))
        assertEquals(listOf(true, false), database.photoDao().all().map { it.toComplete })
    }

    @Test
    fun `version 13 - tout reste, et rien n'a encore ete cherche`() = runTest {
        val name = "00000000-0000-0000-0000-00000000000"
        createOld(13) {
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO photos VALUES (4, '2026-09-16', '${name}1.jpg', NULL, 1)")
            execSQL("INSERT INTO photos VALUES (5, '2026-09-16', '${name}2.jpg', NULL, 0)")
            execSQL("INSERT INTO media_info VALUES ('${name}2.jpg', '{}')")
        }
        val database = openCurrent()
        assertEquals(listOf(true, false), database.photoDao().all().map { it.toComplete })
        assertEquals(listOf<SearchState?>(null), database.mediaSearchDao().observe().first().map { it.state })
        assertEquals("{}", database.mediaInfoDao().fieldsOf("${name}2.jpg"))
    }

    @Test
    fun `version 14 - les introuvables le restent, sans raison connue`() = runTest {
        val name = "00000000-0000-0000-0000-00000000000"
        createOld(14) {
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO photos VALUES (4, '2026-09-16', '${name}1.jpg', NULL, 1)")
            execSQL("INSERT INTO photos VALUES (5, '2026-09-16', '${name}2.jpg', NULL, 1)")
            execSQL("INSERT INTO media_search VALUES ('${name}1.jpg', 'NOT_FOUND', '')")
            execSQL("INSERT INTO media_search VALUES ('${name}2.jpg', 'IGNORED', '')")
        }
        val found = openCurrent().mediaSearchDao().observe().first()
        assertEquals(listOf(SearchState.NOT_FOUND to null, SearchState.IGNORED to null), found.map { it.state to it.reason })
    }

    @Test
    fun `version 15 - tout reste, et rien n'a encore de lieu`() = runTest {
        val name = "00000000-0000-0000-0000-00000000000"
        createOld(15) {
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO moments VALUES (5, '2026-09-16', '12:30', 60, NULL, 0)")
            execSQL("INSERT INTO photos VALUES (4, '2026-09-16', '${name}1.jpg', NULL, 1)")
            execSQL("INSERT INTO media_search VALUES ('${name}1.jpg', 'NOT_FOUND', '', 'NO_SAME_SHAPE')")
        }
        val database = openCurrent()
        val content = database.backupDao().readAll()
        assertEquals(1 to 1, content.days.size to content.moments.size)
        assertEquals(listOf(SearchReason.NO_SAME_SHAPE), database.mediaSearchDao().observe().first().map { it.reason })
        assertEquals(emptyList<Any>(), content.dayPlaces + content.momentPlaces + content.placeNames + content.addresses)
        database.placeDao().set(PlaceTarget(day, 5), Place(45.0, 4.0), PlaceSource.MANUAL)
        assertEquals(1, database.backupDao().readAll().momentPlaces.size)
    }

    @Test
    fun `version 16 - tout reste, et aucun rapport n'existe`() = runTest {
        createOld(16) {
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO day_places VALUES ('2026-09-16', 45.0, 4.0, 12.0, 'AUTOMATIC')")
            execSQL("INSERT INTO place_names VALUES (1, 'Maison', 45.0, 4.0)")
        }
        val content = openCurrent().backupDao().readAll()
        assertEquals(listOf(1, 1, 1, 0), listOf(content.days.size, content.dayPlaces.size, content.placeNames.size, content.reports.size))
    }

    @Test
    fun `version 18 - tout reste, et les tags deja la sont ceux de la personne`() = runTest {
        val name = "00000000-0000-0000-0000-00000000000"
        createOld(18) {
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO moments VALUES (5, '2026-09-16', '12:30', 60, NULL, 0)")
            execSQL("INSERT INTO photos VALUES (4, '2026-09-16', '${name}1.jpg', NULL, 0, 5)")
            execSQL("INSERT INTO periods VALUES (3, '2026-09-10', '2026-09-12', 60, 'Rhume', 1)")
            execSQL("INSERT INTO tags VALUES (2, 'Sport', 'sport')")
            execSQL("INSERT INTO day_tags VALUES ('2026-09-16', 2)")
            execSQL("INSERT INTO period_tags VALUES (3, 2)")
            execSQL("INSERT INTO day_tag_refusals VALUES ('2026-09-16', 'amis', 'ami')")
        }
        val database = openCurrent()
        val content = database.backupDao().readAll()
        assertEquals(listOf(TagEntity(2, "Sport")), content.tags)
        assertEquals(listOf(DayTagEntity(day, 2, fromText = false, run = null)), content.dayTags)
        assertEquals(listOf(PeriodTagEntity(3, 2, fromText = false, run = null)), content.periodTags)
        assertEquals(listOf(DayTagRefusalEntity(day, "amis", "ami")), content.dayTagRefusals)
        assertEquals(listOf(5L), content.photos.map { it.momentId })
        database.tagDao().add(TagTarget.Media("${name}1.jpg"), "Plage")
        database.tagDao().add(TagTarget.Moment(5), "Amis")
        assertEquals(listOf("Amis", "Plage", "Sport"), database.journalDao().observeRecord(day).first()?.tags?.names())
    }

    @Test
    fun `version 17 - photos et moments restent, sans lien, puis une photo se range dans un moment`() = runTest {
        val name = "00000000-0000-0000-0000-00000000000"
        createOld(17) {
            criteria("Travail")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO moments VALUES (5, '2026-09-16', '12:30', 60, 'Midi', 0)")
            execSQL("INSERT INTO moment_scores VALUES (5, 1, 40)")
            execSQL("INSERT INTO photos VALUES (4, '2026-09-16', '${name}1.jpg', NULL, 1)")
            execSQL("INSERT INTO photos VALUES (6, '2026-09-16', '${name}2.mp4', 1500, 0)")
            execSQL("INSERT INTO media_info VALUES ('${name}2.mp4', '{}')")
            execSQL("INSERT INTO year_reports VALUES (2025, 'Une année.', 'APP', '2026-01-01', 0)")
        }
        val database = openCurrent()
        val photos = listOf(PhotoEntity(4, day, "${name}1.jpg", toComplete = true), PhotoEntity(6, day, "${name}2.mp4", 1_500))
        val content = database.backupDao().readAll()
        assertEquals(photos, content.photos)
        assertEquals(listOf(MomentEntity(5, day, LocalTime.of(12, 30), 60, "Midi")), content.moments)
        assertEquals(listOf(1, 1, 1), listOf(content.days.size, content.momentScores.size, content.reports.size))
        assertEquals("{}", database.mediaInfoDao().fieldsOf("${name}2.mp4"))

        database.photoDao().putIn(listOf(6), 5)
        assertEquals(listOf(null, 5L), database.photoDao().all().map { it.momentId })
        database.journalDao().deleteMoment(5)
        assertEquals("la journée les garde", photos, database.photoDao().all())
    }

    @Test
    fun `version 19 - tout reste, et aucun moment n'est memorable, meme un jour memorable`() = runTest {
        createOld(19) {
            criteria("Travail")
            execSQL("INSERT INTO days VALUES ('2026-09-16', 74, 'Raison', 1)")
            execSQL("INSERT INTO moments VALUES (5, '2026-09-16', '12:30', 98, 'Midi', 0)")
            execSQL("INSERT INTO moment_scores VALUES (5, 1, 40)")
        }
        val database = openCurrent()
        val content = database.backupDao().readAll()
        assertEquals(listOf(MomentEntity(5, day, LocalTime.of(12, 30), 98, "Midi")), content.moments)
        assertEquals(listOf(true) to 1, content.days.map { it.manuallyMemorable } to content.momentScores.size)
        database.journalDao().saveMoment(content.moments.single().copy(memorable = true))
        assertEquals(listOf(true), database.backupDao().readAll().moments.map { it.memorable })
    }

    @Test
    fun `version 20 - les recaps d'annee gardent leur texte, et un mois peut s'y ajouter`() = runTest {
        createOld(20) {
            execSQL("INSERT INTO year_reports VALUES (2025, '[texte] Une année.', 'API', '2026-01-01', 1)")
            execSQL("INSERT INTO year_reports VALUES (2026, 'L’autre.', 'PHONE', '2027-01-01', 0)")
        }
        val database = openCurrent()
        val old = listOf(RecapEntity("2025", "[texte] Une année.", ReportAuthor.API, LocalDate.of(2026, 1, 1), edited = true), RecapEntity("2026", "L’autre.", ReportAuthor.PHONE, LocalDate.of(2027, 1, 1)))
        assertEquals(old, database.backupDao().readAll().reports)
        database.reportDao().put(old.last().copy(scope = "2026-12"))
        assertEquals(listOf("2025", "2026", "2026-12"), database.backupDao().readAll().reports.map { it.scope })
    }

    private companion object {
        const val NAME = "migration-test.db"
    }
}
