package fr.timothesandt.pixelyear.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.domain.DayEnd
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.ReminderSettings
import fr.timothesandt.pixelyear.domain.TagFound
import fr.timothesandt.pixelyear.domain.TagRefusal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val opened = mutableListOf<PixelYearDatabase>()
    private val settings = AppSettings(ReminderSettings(LocalTime.of(20, 15), followUp = false), MemorableThresholds(85, 5), DayEnd(4))

    private fun database() = Room.inMemoryDatabaseBuilder(context, PixelYearDatabase::class.java)
        .addCallback(PixelYearDatabase.defaultCriteria(context))
        .build()
        .also(opened::add)

    @After
    fun close() = opened.forEach { it.close() }

    private suspend fun PixelYearDatabase.fill() {
        val (work, health) = criterionDao().observeActive().first().map { it.id }
        val first = LocalDate.of(2026, 9, 16)
        journalDao().saveDay(first, 74, "Guillemets « \" », accents é, emoji 🎉\net retour", mapOf(work to 88))
        journalDao().setManuallyMemorable(first, true)
        journalDao().saveMoment(MomentEntity(date = first, time = LocalTime.of(8, 40)), mapOf(health to 35, work to 50))
        journalDao().saveMoment(MomentEntity(date = first, time = LocalTime.of(12, 0), globalScore = 60, reason = "Midi", memorable = true))
        journalDao().saveMoment(MomentEntity(date = first.plusDays(3), time = LocalTime.of(1, 0), globalScore = 80, reason = "Nuit", afterMidnight = true))
        journalDao().applyAutomatic(first.plusDays(1), work, 65)
        journalDao().saveDay(first.plusDays(1), null, null, mapOf(health to null))
        journalDao().setManuallyMemorable(LocalDate.of(2028, 2, 29), true)
        // Dans l'ordre des dates : l'import les renumérote ainsi.
        periodDao().save(PeriodEntity(start = first.minusDays(400), end = first, text = "Études"))
        periodDao().save(PeriodEntity(start = first.minusDays(9), end = first.minusDays(3), score = 70, text = "Vacances", manuallyMemorable = true), mapOf(work to 20, health to 90))
        periodDao().save(PeriodEntity(start = first.minusDays(5), end = first.minusDays(1)), mapOf(work to 45))
        tagDao().addToDay(first, "Été")
        tagDao().addToDay(first, "Sport")
        tagDao().refuseForDay(first, setOf(TagRefusal("amis", "ami"), TagRefusal("amis", "copain")))
        tagDao().create("Jamais utilisé")
        photoDao().add(listOf(PhotoEntity(date = first, file = PHOTO, momentId = 2), PhotoEntity(date = first, file = PHOTO.replace('1', '2'))))
        tagDao().add(TagTarget.Media(PHOTO), "Plage")
        tagDao().add(TagTarget.Moment(1), "Sport", fromText = true)
        tagDao().remove(TagTarget.Moment(1), tagDao().create("Voyage"), setOf(TagRefusal("voyage", "valise")))
        tagDao().remove(TagTarget.Media(PHOTO), tagDao().create("Été"))
        val run = tagRunDao().insertRun(TagRunEntity(started = first.atTime(21, 0), withAi = true))
        tagRunDao().record(run, TagTarget.Media(PHOTO), listOf(TagFound("Sport", sure = true), TagFound("Été", sure = true)))
        tagRunDao().record(run, TagTarget.Day(first), listOf(TagFound("Plage", sure = true)))
        tagRunDao().settle(run)
        periodDao().save(
            PeriodEntity(start = first.minusDays(2), end = first),
            tags = PeriodTags(listOf("Sport", "Voyage"), setOf(TagRefusal("nature", "plage"))),
        )
        criterionDao().archive(health)
        criterionDao().add("Loisirs")
        criterionDao().setReminder(work, LocalTime.of(9, 0))
        placeDao().set(PlaceTarget(first), Place(45.764, 4.8357), PlaceSource.AUTOMATIC, 12.5)
        placeDao().set(PlaceTarget(first, 1), Place(-33.0, -71.0), PlaceSource.MANUAL)
        placeDao().remove(PlaceTarget(first.plusDays(1)))
        placeDao().rename(Place(45.764, 4.8357), null, "Maison")
        reportDao().put(RecapEntity("2026", "Tu as « ri ».\n\nBeaucoup 🎉", ReportAuthor.APP, first, edited = true))
        placeDao().putAddress(AddressEntity("45.7640,4.8357", "1 place Bellecour, 69002 Lyon", AddressSource.PHONE, first))
    }

    @Test
    fun `aller-retour complet vers un autre telephone`() = runTest {
        val source = database().apply { fill() }
        val exported = source.backupDao().readAll()
        val read = BackupFile.read(BackupFile.write(Backup(exported, settings)))
        assertEquals(settings, read.settings)

        val target = database()
        target.journalDao().saveDay(LocalDate.of(2020, 1, 1), 10, "Ancienne donnée")
        target.backupDao().replaceAll(read.content)
        assertEquals(exported, target.backupDao().readAll())
        assertEquals(1, target.backupDao().readAll().days.count { it.globalScore != null })
    }

    @Test
    fun `export puis import apres une suppression`() = runTest {
        val source = database().apply { fill() }
        source.criterionDao().observeAll().first().forEach { source.criterionDao().deleteForever(it.id) }
        val exported = source.backupDao().readAll()
        assertEquals("seul le moment avec une note globale reste", listOf("Midi", "Nuit"), exported.moments.map { it.reason })
        val target = database()
        target.backupDao().replaceAll(BackupFile.read(BackupFile.write(Backup(exported, settings))).content)
        assertEquals(exported.days, target.backupDao().readAll().days)
        assertEquals(emptyList<CriterionEntity>(), target.backupDao().readAll().criteria)
    }

    @Test
    fun `un import refuse par la base ne change rien`() = runTest {
        val database = database().apply { fill() }
        val before = database.backupDao().readAll()
        val orphan = before.copy(
            moments = listOf(MomentEntity(date = LocalDate.of(2030, 1, 1), time = LocalTime.NOON, globalScore = 1)),
        )
        assertTrue(runCatching { database.backupDao().replaceAll(orphan) }.isFailure)
        assertEquals(before, database.backupDao().readAll())
    }

    private val valid = """
        {"format":"pixel-year","version":3,
         "settings":{"reminderTime":"21:30","reminderFollowUp":true,"memorableHigh":90,"memorableLow":10},
         "criteria":[{"id":1,"name":"Travail","position":0,"archived":false}],
         "days":[{"date":"2026-09-16","score":74,"memorable":false,
                  "criteria":[{"criterion":1,"score":88}],
                  "moments":[{"time":"08:40","criteria":[{"criterion":1,"score":35}]}]}]}
    """.trimIndent()

    @Test
    fun `tags - absents d'un ancien export, et refuses s'ils sont incoherents`() {
        assertEquals(emptyList<TagEntity>(), BackupFile.read(valid).content.tags)
        fun read(tags: String, onDay: String) = BackupFile.read(
            valid.replaceFirst("\"days\":", "\"tags\":[$tags],\"days\":").replaceFirst("\"memorable\":false", "\"memorable\":false,\"tags\":[$onDay]"),
        ).content
        val sport = """{"id":4,"name":"Sport"}"""
        assertEquals(listOf(4L), read(sport, """{"tag":4}""").dayTags.map { it.tagId })
        listOf(
            sport to """{"tag":5}""",
            sport to """{"tag":4},{"tag":4}""",
            """$sport,{"id":5,"name":"SPORT"}""" to "",
            """$sport,{"id":4,"name":"Amis"}""" to "",
            """{"id":0,"name":"Amis"}""" to "",
            """{"id":1,"name":"  "}""" to "",
        ).forEach { (tags, onDay) -> assertThrows("$tags $onDay", BackupException.Invalid::class.java) { read(tags, onDay) } }
    }

    @Test
    fun `lieux - absents d'un ancien export, et refuses s'ils n'ont pas de sens`() {
        assertEquals(emptyList<Any>(), BackupFile.read(valid).content.run { dayPlaces + placeNames + addresses })
        fun read(place: String, root: String = "") = BackupFile.read(
            valid.replaceFirst("\"days\":", "$root\"days\":").replaceFirst("\"memorable\":false", "\"memorable\":false$place"),
        ).content
        assertEquals(PlaceSource.REMOVED, read(""","place":{"source":"REMOVED"}""").dayPlaces.single().source)
        val address = """{"spot":"45.7640,4.8357","text":"Ici","source":"PHONE","foundOn":"2026-09-16"}"""
        assertEquals("Ici", read("", "\"addresses\":[$address],").addresses.single().text)
        listOf(
            ""","place":{"source":"MANUAL"}""" to "",
            ""","place":{"source":"MANUAL","latitude":95,"longitude":4}""" to "",
            ""","place":{"source":"MANUAL","latitude":"45","longitude":4}""" to "",
            ""","place":{"source":"REMOVED","latitude":45,"longitude":4}""" to "",
            ""","place":{"source":"AUTRE","latitude":45,"longitude":4}""" to "",
            "" to """"placeNames":[{"name":" ","latitude":45,"longitude":4}],""",
            "" to """"addresses":[$address,$address],""",
            "" to """"addresses":[${address.replace("45.7640,4.8357", "ailleurs")}],""",
        ).forEach { (place, root) -> assertThrows("$place $root", BackupException.Invalid::class.java) { read(place, root) } }
    }

    @Test
    fun `rapports - absents d'un ancien export, et refuses s'ils n'ont pas de sens`() {
        assertEquals(emptyList<RecapEntity>(), BackupFile.read(valid).content.reports)
        fun read(reports: String) = BackupFile.read(valid.replaceFirst("\"days\":", "\"reports\":[$reports],\"days\":")).content.reports
        val good = """{"year":2026,"text":"Une année.","author":"PHONE","writtenOn":"2027-01-01","edited":false}"""
        assertEquals(ReportAuthor.PHONE, read(good).single().author)
        assertEquals("une année, avant la version 19", "2026", read(good).single().scope)
        val scoped = valid.replace("\"version\":3", "\"version\":19")
        fun readNow(scope: String) = BackupFile.read(scoped.replaceFirst("\"days\":", "\"reports\":[${good.replace("\"year\":2026", "\"scope\":\"$scope\"")}],\"days\":")).content.reports.single().scope
        assertEquals(listOf("2026", "2026-02", "tout"), listOf("2026", "2026-02", "tout").map(::readNow))
        listOf("2026-13", "26", "", "année").forEach { assertThrows(it, BackupException.Invalid::class.java) { readNow(it) } }
        listOf("$good,$good", good.replace("PHONE", "MOI"), good.replace("Une année.", "  "), good.replace("2027-01-01", "hier"), good.replace("false", "0"), good.replace("Une année.", "a".repeat(20_001)))
            .forEach { assertThrows(it.take(120), BackupException.Invalid::class.java) { read(it) } }
    }

    @Test
    fun `moments memorables - absents d'un ancien export, et lus d'un recent`() {
        fun read(version: Int, extra: String) = BackupFile.read(valid.replace("\"version\":3", "\"version\":$version").replace("\"time\":\"08:40\"", "\"time\":\"08:40\"$extra")).content.moments.map { it.memorable }
        assertEquals(listOf(false), read(17, ""))
        assertEquals(listOf(true), read(18, ",\"memorable\":true"))
        assertThrows(BackupException.Invalid::class.java) { read(18, ",\"memorable\":\"oui\"") }
    }

    @Test
    fun `ancien export - la journee finit a minuit, et aucun moment n'est de nuit`() {
        val read = BackupFile.read(valid)
        assertEquals(DayEnd(), read.settings.dayEnd)
        assertEquals(listOf(false), read.content.moments.map { it.afterMidnight })
        listOf("7", "-1", "\"4\"").forEach { hour ->
            assertThrows(hour, BackupException.Invalid::class.java) { BackupFile.read(valid.replace("\"memorableLow\":10", "\"memorableLow\":10,\"dayEndHour\":$hour")) }
        }
    }

    @Test
    fun `les photos d'un ancien export sont a completer, celles d'un recent seulement si c'est dit`() {
        fun names(n: Int) = "00000000-0000-0000-0000-00000000000$n.jpg"
        fun read(version: Int, extra: String = "") = BackupFile.read(
            valid.replace("\"version\":3", "\"version\":$version$extra").replaceFirst("\"memorable\":false", "\"memorable\":false,\"photos\":[\"${names(1)}\",\"${names(2)}\"]"),
        ).content.photos.map { it.toComplete }
        assertEquals(listOf(true, true), read(12))
        assertEquals(listOf(false, false), read(13))
        assertEquals(listOf(false, true), read(13, ",\"mediaToComplete\":[\"${names(2)}\"]"))
    }

    @Test
    fun `photos d'un moment - sans lien dans un ancien export, et refusees si elles sont incoherentes`() {
        fun name(n: Int) = "\"00000000-0000-0000-0000-00000000000$n.jpg\""
        fun read(version: Int, first: String?, second: String = "[]") = BackupFile.read(
            valid.replace("\"version\":3", "\"version\":$version")
                .replaceFirst("\"memorable\":false", "\"memorable\":false,\"photos\":[${name(1)},${name(2)}]")
                .replaceFirst("{\"time\":\"08:40\",", "{\"time\":\"20:00\",\"score\":5,\"criteria\":[],\"media\":$second},{\"time\":\"08:40\",${first?.let { "\"media\":$it," }.orEmpty()}"),
        ).content.photos.map { it.momentId }
        assertEquals(listOf<Long?>(null, null), read(15, null))
        assertEquals(listOf(2L, null), read(16, "[${name(1)}]"))
        assertEquals(listOf(2L, 1L), read(16, "[${name(1)}]", "[${name(2)}]"))
        listOf(
            "[${name(3)}]" to "[]",
            "[${name(1)}]" to "[${name(1)}]",
            "[${name(1)},${name(1)}]" to "[]",
            "[\"../evil.jpg\"]" to "[]",
            "[3]" to "[]",
            name(1) to "[]",
        ).forEach { (first, second) -> assertThrows("$first $second", BackupException.Invalid::class.java) { read(16, first, second) } }
    }

    private fun withPeriods(periods: String) = valid.replaceFirst("\"days\":", "\"periods\":[$periods],\"days\":")

    @Test
    fun `les periodes se lisent, et manquent sans mal dans un ancien export`() {
        assertEquals(emptyList<PeriodEntity>(), BackupFile.read(valid).content.periods)
        val read = BackupFile.read(withPeriods("""{"start":"2026-01-01","end":"2026-01-02","text":"Fête"}""")).content.periods
        assertEquals(listOf(PeriodEntity(1, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2), null, "Fête")), read)
        val overlapping = BackupFile.read(
            withPeriods(
                """{"start":"2026-01-01","end":"2026-01-02","score":5},
                   {"start":"2026-01-02","end":"2026-01-03","criteria":[{"criterion":1,"score":6}]}""",
            ),
        ).content
        assertEquals(2, overlapping.periods.size)
        assertEquals(listOf(PeriodScoreEntity(2, 1, 6)), overlapping.periodScores)
    }

    @Test
    fun `les fichiers invalides sont refuses en entier`() {
        assertEquals(1, BackupFile.read(valid).content.days.size)
        val broken = mapOf(
            "vide" to "",
            "pas du JSON" to "bonjour",
            "tronqué" to valid.dropLast(40),
            "autre format" to valid.replace("pixel-year", "autre"),
            "note trop haute" to valid.replace("\"score\":74", "\"score\":101"),
            "note négative" to valid.replace("\"score\":88", "\"score\":-1"),
            "note décimale" to valid.replace("\"score\":74", "\"score\":7.4"),
            "note en texte" to valid.replace("\"score\":35", "\"score\":\"35\""),
            "date impossible" to valid.replace("2026-09-16", "2026-02-30"),
            "heure impossible" to valid.replace("08:40", "25:00"),
            "critère inconnu" to valid.replace("\"criterion\":1,\"score\":88", "\"criterion\":2,\"score\":88"),
            "cible inconnue" to valid.replace("\"criterion\":1,\"score\":35", "\"criterion\":9,\"score\":35"),
            "moment sans note" to valid.replace("{\"criterion\":1,\"score\":35}", ""),
            "critère sans nom" to valid.replace("\"Travail\"", "\" \""),
            "identifiant nul" to valid.replace("\"id\":1", "\"id\":0"),
            "seuils inversés" to valid.replace("\"memorableHigh\":90", "\"memorableHigh\":5"),
            "heure de rappel impossible" to valid.replace("\"archived\":false", "\"archived\":false,\"reminderTime\":\"9h\""),
            "automatique illisible" to valid.replace("\"score\":88", "\"score\":88,\"automatic\":1"),
            "effacement inconnu" to valid.replace("\"memorable\":false", "\"memorable\":false,\"erased\":[{\"criterion\":9}]"),
            "période d'un jour" to withPeriods("""{"start":"2026-01-01","end":"2026-01-01","score":50}"""),
            "période vide" to withPeriods("""{"start":"2026-01-01","end":"2026-01-02"}"""),
            "période, étoile illisible" to withPeriods("""{"start":"2026-01-01","end":"2026-01-02","score":5,"memorable":1}"""),
            "période, photo ailleurs" to
                withPeriods("""{"start":"2026-01-01","end":"2026-01-02","score":5,"photos":["../evil.jpg"]}"""),
            "même photo deux fois" to
                withPeriods(
                    """{"start":"2026-01-01","end":"2026-01-02","score":5,"photos":["00000000-0000-0000-0000-000000000001.jpg"]},
                       {"start":"2026-01-01","end":"2026-01-02","score":5,"photos":["00000000-0000-0000-0000-000000000001.jpg"]}""",
                ),
            "période, critère inconnu" to
                withPeriods("""{"start":"2026-01-01","end":"2026-01-02","criteria":[{"criterion":9,"score":5}]}"""),
            "période, critère en double" to
                withPeriods("""{"start":"2026-01-01","end":"2026-01-02","criteria":[{"criterion":1,"score":5},{"criterion":1,"score":6}]}"""),
            "photo ailleurs" to valid.replace("\"memorable\":false", "\"memorable\":false,\"photos\":[\"../evil.jpg\"]"),
            "vidéo sans durée" to
                valid.replace("\"memorable\":false", "\"memorable\":false,\"videos\":[{\"file\":\"00000000-0000-0000-0000-000000000001.mp4\"}]"),
            "vidéo ailleurs" to
                valid.replace("\"memorable\":false", "\"memorable\":false,\"videos\":[{\"file\":\"../evil.mp4\",\"duration\":5}]"),
            "vidéo parmi les photos" to
                valid.replace("\"memorable\":false", "\"memorable\":false,\"photos\":[\"00000000-0000-0000-0000-000000000001.mp4\"]"),
            "tag d'une photo absente" to
                valid.replace("\"version\":3", "\"version\":17,\"tags\":[{\"id\":1,\"name\":\"Sport\"}],\"mediaTags\":[{\"file\":\"$PHOTO\",\"tag\":1}]"),
            "tag posé par un passage inconnu" to
                valid.replace("\"version\":3", "\"version\":17,\"tags\":[{\"id\":1,\"name\":\"Sport\"}]")
                    .replace("\"memorable\":false", "\"memorable\":false,\"tags\":[{\"tag\":1,\"run\":4}]"),
            "photo sans nom" to valid.replace("\"memorable\":false", "\"memorable\":false,\"photos\":[3]"),
            "champ manquant" to valid.replace("\"memorable\":false,", ""),
            "version nulle" to valid.replace("\"version\":3", "\"version\":0"),
        )
        broken.forEach { (name, text) ->
            assertThrows(name, BackupException.Invalid::class.java) { BackupFile.read(text) }
        }
    }

    @Test
    fun `les doublons sont refuses`() {
        fun duplicate(change: (JSONObject) -> Unit) = JSONObject(valid).also(change).toString()
        val broken = listOf(
            duplicate { it.getJSONArray("days").run { put(getJSONObject(0)) } },
            duplicate { it.getJSONArray("criteria").run { put(getJSONObject(0)) } },
            duplicate { root -> root.getJSONArray("days").getJSONObject(0).getJSONArray("criteria").run { put(getJSONObject(0)) } },
        )
        broken.forEach { assertThrows(BackupException.Invalid::class.java) { BackupFile.read(it) } }
    }

    @Test
    fun `un export de la version 1 se lit toujours`() {
        val old = valid.replace("\"version\":3", "\"version\":1").replace(
            "{\"time\":\"08:40\",\"criteria\":[{\"criterion\":1,\"score\":35}]}",
            "{\"time\":\"08:40\",\"score\":35,\"criterion\":1},{\"time\":\"12:00\",\"score\":60,\"reason\":\"Midi\"}",
        )
        val content = BackupFile.read(old).content
        assertEquals(listOf(null, 60), content.moments.map { it.globalScore })
        assertEquals(listOf(MomentScoreEntity(content.moments[0].id, 1, 35)), content.momentScores)
        assertEquals("Midi", content.moments[1].reason)
    }

    @Test
    fun `un export de la version 2 se lit toujours`() {
        assertEquals(BackupFile.read(valid).content, BackupFile.read(valid.replace("\"version\":3", "\"version\":2")).content)
    }

    @Test
    fun `un export de la version 3 se lit toujours, avec des notes choisies`() {
        val content = BackupFile.read(valid).content
        assertEquals(listOf(false), content.criterionScores.map { it.automatic })
        assertEquals(emptyList<AutomaticRefusalEntity>(), content.refusals)
    }

    @Test
    fun `une version plus recente est reconnue comme telle`() {
        assertThrows(BackupException.TooRecent::class.java) {
            BackupFile.read(valid.replace("\"version\":3", "\"version\":${BackupFile.VERSION + 1}"))
        }
    }

    @Test
    fun `les reglages survivent a la fermeture de l'app`() {
        SettingsStore(context).save(settings)
        assertEquals(settings, SettingsStore(context).settings.value)
    }

    private companion object {
        const val PHOTO = "00000000-0000-0000-0000-000000000011.jpg"
    }
}
