package fr.timothesandt.pixelyear.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.timothesandt.pixelyear.domain.MemorableThresholds
import fr.timothesandt.pixelyear.domain.TagFound
import fr.timothesandt.pixelyear.domain.TagRefusal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

/** Les tags des moments et des photos, et ce que les passages posent, proposent et annulent. */
@RunWith(AndroidJUnit4::class)
class TagPlacesTest {
    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), PixelYearDatabase::class.java).build()
    private val tags = database.tagDao()
    private val runs = database.tagRunDao()
    private val periods = database.periodDao()
    private val journal = database.journalDao()
    private val photos = database.photoDao()
    private val day = LocalDate.of(2026, 9, 16)

    @After
    fun close() = database.close()

    private fun name(number: Int) = "00000000-0000-0000-0000-0000000000%02d.jpg".format(number)
    private fun media(number: Int) = TagTarget.Media(name(number))
    private suspend fun id(name: String) = tags.all().first { it.name == name }.id
    private suspend fun at(target: TagTarget) = tags.tagsAt(target).map { it.tag.name to it.run }
    private suspend fun ofDay(date: LocalDate) = journal.observeRecord(date).first()?.tags?.names().orEmpty()
    private suspend fun moment(date: LocalDate = day, reason: String? = null) = journal.saveMoment(MomentEntity(date = date, time = LocalTime.NOON, globalScore = 60, reason = reason))
    private suspend fun run() = runs.insertRun(TagRunEntity(started = day.atTime(20, 0), withAi = true))
    private suspend fun source() = YearSource(
        2026, journal.observeAllRecords().first(), MemorableThresholds(), 2026, emptyList(), periods.all(), day.plusDays(30), tags.observeMediaTags().first(),
    )

    @Test
    fun `plusieurs tags par photo, moment et journee, et tous comptent une fois pour la journee sans y etre recopies`() = runTest {
        val moment = TagTarget.Moment(moment())
        photos.add(listOf(PhotoEntity(date = day, file = name(1)), PhotoEntity(date = day.plusDays(1), file = name(2))))
        listOf("Plage", "Amis").forEach { tags.add(media(1), it) }
        listOf("Amis", "Sport").forEach { tags.add(moment, it) }
        tags.add(TagTarget.Day(day), "Été")
        tags.add(media(2), "Plage")
        assertEquals(listOf("Amis", "Été", "Plage", "Sport"), ofDay(day))
        assertEquals("rien de recopié", listOf("Été"), tags.observeDay(day).first().names())
        assertEquals(listOf("Amis", "Plage", "Sport"), tags.observeFromElsewhere(day).first().names())
        assertEquals(listOf("Amis", "Sport"), journal.observeRecord(day).first()?.moments?.single()?.tags?.names())

        val source = source()
        assertEquals(setOf(day, day.plusDays(1)), source.daysTagged(id("Plage")))
        assertEquals(setOf(day), source.daysTagged(id("Sport")))
        assertEquals(setOf(name(1), name(2)), source.filesTagged(id("Plage")))
        assertEquals(emptySet<String>(), source.filesTagged(id("Sport")))
        assertEquals(listOf("Amis", "Été", "Plage", "Sport"), source.tags.names())
        assertEquals(listOf(name(2), name(1)), tags.observePhotos(id("Plage")).first().map { it.file })
    }

    @Test
    fun `la photo d'une periode la fait retrouver, sans compter pour tous ses jours`() = runTest {
        val period = periods.save(PeriodEntity(start = day, end = day.plusDays(9), text = "Bretagne"))
        periods.insertPhotos(listOf(PeriodPhotoEntity(periodId = period, file = name(1))))
        tags.add(media(1), "Plage")
        val plage = id("Plage")
        assertEquals(emptySet<LocalDate>(), source().daysTagged(plage))
        assertEquals(setOf(name(1)), source().filesTagged(plage))
        val dated = source().copy(periodPhotoDays = mapOf(name(1) to day.plusDays(2)))
        assertEquals("le jour de la prise de vue, s'il est connu", setOf(day.plusDays(2)), dated.daysTagged(plage))
        assertEquals(listOf("Plage"), dated.tags.names())
        assertEquals("prise hors de la période", emptySet<LocalDate>(), dated.copy(periodPhotoDays = mapOf(name(1) to day.minusDays(1))).daysTagged(plage))
        assertEquals(listOf(period), tagged(emptyList(), periods.all(), plage).map { (it as TaggedPeriod).record.period.id })
        assertEquals(TagImpact(days = 0, periods = 1, emptiedPeriods = 0), TagImpact.of(emptyList(), periods.all(), plage))
        tags.add(TagTarget.Period(period), "Plage")
        assertEquals(10, source().daysTagged(plage).size)
    }

    @Test
    fun `supprimer une photo, un moment, une periode ou un tag ne laisse aucun orphelin`() = runTest {
        val moment = moment()
        val period = periods.save(PeriodEntity(start = day, end = day.plusDays(2), text = "Ski"))
        photos.add(PhotoEntity(date = day, file = name(1), momentId = moment))
        val all = listOf(media(1), TagTarget.Moment(moment), TagTarget.Period(period))
        val run = run()
        all.forEach {
            tags.add(it, "Neige")
            tags.refuse(it, setOf(TagRefusal("sport", "ski")))
            runs.record(run, it, listOf(TagFound("Montagne", sure = false)))
        }
        assertEquals(3, runs.proposals().size)
        suspend fun rest() = database.backupDao().readAll().run {
            listOf(momentTags.size, mediaTags.size, periodTags.size, momentTagRefusals.size, mediaTagRefusals.size, periodTagRefusals.size, runs.proposals().size)
        }
        assertEquals(listOf(1, 1, 1, 1, 1, 1, 3), rest())
        journal.deleteMoment(moment)
        assertEquals("la photo reste, avec ses tags", listOf(0, 1, 1, 0, 1, 1, 2), rest())
        photos.remove(photos.all())
        tags.deleteOrphanMedia()
        assertEquals(listOf(0, 0, 1, 0, 0, 1, 1), rest())
        periods.delete(period)
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 0), rest())
        assertEquals("le tag existe toujours", listOf("Neige"), tags.all().names())
    }

    @Test
    fun `supprimer un tag le retire des photos et des moments, et oublie ses refus et ses propositions`() = runTest {
        val moment = TagTarget.Moment(moment())
        photos.add(PhotoEntity(date = day, file = name(1)))
        tags.add(moment, "Sport")
        tags.add(media(1), "Sport")
        tags.remove(moment, id("Sport"))
        runs.record(run(), TagTarget.Day(day), listOf(TagFound("Sport", sure = false)))
        tags.deleteForever(id("Sport"))
        assertEquals(emptyList<TagProposalEntity>(), runs.proposals())
        assertEquals(emptyList<Any>(), at(media(1)) + tags.refusedAt(moment))
    }

    @Test
    fun `une copie qui change de nom garde ses tags`() = runTest {
        photos.add(PhotoEntity(date = day, file = name(1)))
        tags.add(media(1), "Plage")
        tags.remove(media(1), tags.create("Ville"))
        database.mediaSearchDao().renameDay(name(1), name(2))
        tags.renameMedia(name(1), name(2))
        tags.deleteOrphanMedia()
        assertEquals(listOf("Plage" to null), at(media(2)))
        assertEquals(listOf("ville"), tags.refusedAt(media(2)))
    }

    @Test
    fun `un passage ne touche ni aux tags de la personne, ni a ceux qu'elle a retires ou refuses`() = runTest {
        photos.add(PhotoEntity(date = day, file = name(1)))
        tags.add(media(1), "Plage")
        tags.remove(media(1), tags.create("Ville"))
        tags.refuse(media(1), setOf(TagRefusal("amis", "ami")))
        listOf("Ville", "Amis", "Neige").forEach { tags.create(it) }
        val run = run()
        runs.record(run, media(1), listOf("Plage", "Ville", "Amis", "Neige").map { TagFound(it, sure = true) } + TagFound("Mer", sure = false))
        assertEquals(listOf("Neige" to run, "Plage" to null), at(media(1)))
        assertEquals("rien de refusé n'est même proposé", listOf("Mer"), runs.proposals().map { it.name })
        assertEquals(listOf(media(1).code), runs.done(run))

        // Retiré à la main, un tag du passage ne revient pas au suivant, même sûr.
        tags.remove(media(1), id("Neige"))
        val next = run()
        runs.record(next, media(1), listOf(TagFound("Neige", sure = true)))
        assertEquals(listOf("Plage" to null), at(media(1)))
        // Remis à la main, il est à elle.
        tags.add(media(1), "Neige")
        assertEquals(listOf("Neige" to null, "Plage" to null), at(media(1)))
    }

    @Test
    fun `annuler un passage retire exactement ce qu'il a pose`() = runTest {
        journal.saveDay(day, 70, "Foot")
        val moment = TagTarget.Moment(moment(reason = "Foot"))
        val period = TagTarget.Period(periods.save(PeriodEntity(start = day, end = day.plusDays(2), text = "Foot")))
        photos.add(PhotoEntity(date = day, file = name(1)))
        val places = listOf(TagTarget.Day(day), moment, period, media(1))
        tags.add(TagTarget.Day(day), "Été")
        tags.create("Sport")
        val first = run()
        places.take(1).forEach { runs.record(first, it, listOf(TagFound("Sport", sure = true))) }
        runs.settle(first)
        val second = run()
        places.forEach { runs.record(second, it, listOf(TagFound("Sport", sure = true), TagFound("Ballon", sure = true), TagFound("Mer", sure = false))) }
        runs.settle(second)
        assertEquals(TagRunCounts(added = 3 + 4, created = 1), runs.observeCounts(second).first())
        // La personne accepte une proposition et garde un tag posé par le passage : les deux sont à elle.
        runs.decide(runs.proposals().filter { it.target == media(1) }.map { it.id }, emptyList())
        tags.add(media(1), "Sport")

        runs.undo(second)
        assertEquals(listOf("Été" to null, "Sport" to first), at(TagTarget.Day(day)))
        assertEquals(emptyList<Any>(), at(moment) + at(period))
        assertEquals(listOf("Mer" to null, "Sport" to null), at(media(1)))
        assertEquals("le tag créé par le passage part, les autres restent", listOf("Été", "Mer", "Sport"), tags.all().names())
        assertEquals(emptyList<TagProposalEntity>(), runs.proposals())
        assertEquals(first, runs.last()?.id)
        assertEquals(70, journal.findDay(day)?.globalScore)
    }

    @Test
    fun `annuler ne laisse pas de journee vide, ni ne retire un tag renomme`() = runTest {
        journal.saveDay(day, null, "Foot")
        val run = run()
        (0L..2L).forEach { offset ->
            journal.saveDay(day.plusDays(offset), null, "Foot")
            runs.record(run, TagTarget.Day(day.plusDays(offset)), listOf(TagFound("Sport", sure = true)))
        }
        runs.settle(run)
        journal.saveDay(day, null, null)
        tags.rename(id("Sport"), "Course")
        runs.undo(run)
        assertNull("il ne lui restait que ce tag", journal.findDay(day))
        assertEquals(listOf("Course"), tags.all().names())
    }

    @Test
    fun `un tag cree par un passage annule, mais encore utile, s'exporte et se relit`() = runTest {
        val run = run()
        (0L..2L).forEach { offset ->
            journal.saveDay(day.plusDays(offset), 50, "Texte")
            runs.record(run, TagTarget.Day(day.plusDays(offset)), listOf(TagFound("Neige", sure = true)))
        }
        runs.settle(run)
        tags.add(TagTarget.Day(day.plusDays(9)), "Neige")
        runs.undo(run)
        assertEquals(listOf<Long?>(null), tags.all().map { it.run })
        val content = database.backupDao().readAll()
        val backup = Backup(content, AppSettings())
        assertEquals(content.tags, BackupFile.read(BackupFile.write(backup)).content.tags)
    }

    @Test
    fun `un tag nouveau n'est cree que s'il sert assez, sinon il est propose`() = runTest {
        val run = run()
        (0L..3L).forEach { offset ->
            journal.saveDay(day.plusDays(offset), 50, "Texte")
            runs.record(run, TagTarget.Day(day.plusDays(offset)), listOfNotNull(TagFound("Neige", sure = true), TagFound("Mer", sure = true).takeIf { offset < 2 }))
        }
        assertEquals("rien avant la fin", emptyList<String>(), tags.all().names())
        // Refusé ailleurs pendant la lecture : il n'y va pas.
        tags.refuse(TagTarget.Day(day), setOf(removalOf("neige")))
        runs.settle(run)
        assertEquals(listOf("Neige"), tags.all().names())
        assertEquals(listOf(emptyList(), listOf("Neige" to run)), listOf(at(TagTarget.Day(day)), at(TagTarget.Day(day.plusDays(1)))))
        assertEquals(listOf("Mer", "Mer"), runs.proposals().map { it.name })
        assertEquals(true, runs.last()?.finished)
        assertEquals(emptyList<String>(), runs.done(run))

        val (kept, refused) = runs.proposals().map { it.id }
        runs.decide(listOf(kept), listOf(refused))
        assertEquals(1, source().daysTagged(id("Mer")).size)
        assertEquals(emptyList<TagProposalEntity>(), runs.proposals())
        runs.record(run(), TagTarget.Day(day.plusDays(1)), listOf(TagFound("Mer", sure = true)))
        assertEquals("refusé, il ne revient pas", listOf("Neige" to run), at(TagTarget.Day(day.plusDays(1))))
    }

    @Test
    fun `une periode enregistree garde par qui ses tags ont ete poses`() = runTest {
        val id = periods.save(PeriodEntity(start = day, end = day.plusDays(2), text = "Ski"), tags = PeriodTags(listOf("Amis")))
        tags.create("Neige")
        val run = run()
        runs.record(run, TagTarget.Period(id), listOf(TagFound("Neige", sure = true)))
        // Le passage est arrivé pendant la saisie : elle ne connaît pas encore « Neige ».
        periods.save(periods.find(id)!!, tags = PeriodTags(listOf("Voyage")))
        assertEquals(listOf("Neige" to run, "Voyage" to null), at(TagTarget.Period(id)))
        periods.save(periods.find(id)!!, tags = PeriodTags(listOf("Voyage"), setOf(removalOf("neige"))))
        assertEquals(listOf("Voyage" to null), at(TagTarget.Period(id)))
    }
}
