package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import fr.timothesandt.pixelyear.domain.TagRefusal
import fr.timothesandt.pixelyear.domain.TagRules
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Trouver ou créer un tag par son nom, dans la transaction de qui s'en sert. */
interface TagNames {
    @Query("SELECT id FROM tags WHERE `key` = :key")
    suspend fun findTag(key: String): Long?

    @Insert
    suspend fun insertTag(tag: TagEntity): Long

    /** Le tag de ce nom, créé s'il n'existe pas. */
    suspend fun tagNamed(name: String): Long {
        val clean = TagRules.clean(name)
        return findTag(TagRules.key(clean)) ?: insertTag(TagEntity(name = clean))
    }
}

/** La personne a retiré ou refusé ce tag à cet endroit : aucun passage ne l'y remettra, quoi qu'il y trouve. */
fun removalOf(key: String) = TagRefusal(key, "")

/** Poser et retirer un tag à n'importe quel endroit. Chaque geste est dans la transaction de celui qui s'en sert. */
interface TagPlacing : TagNames {
    /** La personne met [name] à cet endroit. Posé là par un passage, il devient le sien. Une journée peut n'avoir que des tags. */
    suspend fun addTag(target: TagTarget, name: String, fromText: Boolean = false) {
        if (target is TagTarget.Day) insertDayIfMissing(DayEntity(target.date))
        // La photo, le moment ou la période a pu être supprimé entre-temps.
        if (!exists(target)) return
        val tag = tagNamed(name)
        place(target, tag, fromText, run = null)
        forgetRefusal(target, TagRules.key(name))
    }

    /** La personne le retire : il n'y reviendra pas tout seul. [refusals] : ce qui le proposerait à nouveau tout de suite. */
    suspend fun removeTag(target: TagTarget, tagId: Long, refusals: Set<TagRefusal> = emptySet()) {
        val key = keyOf(tagId)
        when (target) {
            is TagTarget.Day -> deleteDayTag(target.date, tagId)
            is TagTarget.Moment -> deleteMomentTag(target.id, tagId)
            is TagTarget.Period -> deletePeriodTag(target.id, tagId)
            is TagTarget.Media -> deleteMediaTag(target.file, tagId)
        }
        refuse(target, refusals + listOfNotNull(key?.let(::removalOf)))
        if (target is TagTarget.Day) deleteIfEmpty(target.date)
    }

    suspend fun refuse(target: TagTarget, refusals: Set<TagRefusal>) {
        if (target !is TagTarget.Day && !exists(target)) return
        refusals.forEach { (key, evidence) ->
            when (target) {
                is TagTarget.Day -> insertDayRefusals(listOf(DayTagRefusalEntity(target.date, key, evidence)))
                is TagTarget.Moment -> insertMomentRefusal(MomentTagRefusalEntity(target.id, key, evidence))
                is TagTarget.Period -> insertPeriodRefusal(PeriodTagRefusalEntity(target.id, key, evidence))
                is TagTarget.Media -> insertMediaRefusal(MediaTagRefusalEntity(target.file, key, evidence))
            }
        }
    }

    suspend fun exists(target: TagTarget): Boolean = when (target) {
        is TagTarget.Day -> dayExists(target.date)
        is TagTarget.Moment -> momentExists(target.id)
        is TagTarget.Period -> periodExists(target.id)
        is TagTarget.Media -> mediaExists(target.file)
    }

    /** Ce qui y est posé, par qui que ce soit. Sans ceux des photos ou des moments pour une journée. */
    suspend fun tagsAt(target: TagTarget): List<PlacedTag> = when (target) {
        is TagTarget.Day -> ofDay(target.date)
        is TagTarget.Moment -> ofMoment(target.id)
        is TagTarget.Period -> ofPeriod(target.id)
        is TagTarget.Media -> ofMedia(target.file)
    }

    /** Ce que la personne n'y veut pas, quelle qu'en soit la raison. */
    suspend fun refusedAt(target: TagTarget): List<String> = when (target) {
        is TagTarget.Day -> refusedForDay(target.date)
        is TagTarget.Moment -> refusedForMoment(target.id)
        is TagTarget.Period -> refusedForPeriod(target.id)
        is TagTarget.Media -> refusedForMedia(target.file)
    }

    // Briques : ne pas les appeler directement.

    suspend fun place(target: TagTarget, tag: Long, fromText: Boolean, run: Long?) = when (target) {
        is TagTarget.Day -> putDayTag(DayTagEntity(target.date, tag, fromText, run))
        is TagTarget.Moment -> putMomentTag(MomentTagEntity(target.id, tag, fromText, run))
        is TagTarget.Period -> putPeriodTag(PeriodTagEntity(target.id, tag, fromText, run))
        is TagTarget.Media -> putMediaTag(MediaTagEntity(target.file, tag, run))
    }

    suspend fun forgetRefusal(target: TagTarget, key: String) = when (target) {
        is TagTarget.Day -> forgetDayRefusal(target.date, key)
        is TagTarget.Moment -> forgetMomentRefusal(target.id, key)
        is TagTarget.Period -> forgetPeriodRefusal(target.id, key)
        is TagTarget.Media -> forgetMediaRefusal(target.file, key)
    }

    @Query("SELECT `key` FROM tags WHERE id = :id")
    suspend fun keyOf(id: Long): String?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayIfMissing(day: DayEntity)

    @Query(DELETE_EMPTY_DAY)
    suspend fun deleteIfEmpty(date: LocalDate)

    @Query("SELECT EXISTS (SELECT 1 FROM days WHERE date = :date)")
    suspend fun dayExists(date: LocalDate): Boolean

    @Query("SELECT EXISTS (SELECT 1 FROM moments WHERE id = :id)")
    suspend fun momentExists(id: Long): Boolean

    @Query("SELECT EXISTS (SELECT 1 FROM periods WHERE id = :id)")
    suspend fun periodExists(id: Long): Boolean

    @Query("SELECT EXISTS (SELECT 1 FROM photos WHERE file = :file) OR EXISTS (SELECT 1 FROM period_photos WHERE file = :file)")
    suspend fun mediaExists(file: String): Boolean

    @Upsert
    suspend fun putDayTag(tag: DayTagEntity)

    @Upsert
    suspend fun putMomentTag(tag: MomentTagEntity)

    @Upsert
    suspend fun putPeriodTag(tag: PeriodTagEntity)

    @Upsert
    suspend fun putMediaTag(tag: MediaTagEntity)

    @Query("DELETE FROM day_tags WHERE date = :date AND tag_id = :tagId")
    suspend fun deleteDayTag(date: LocalDate, tagId: Long)

    @Query("DELETE FROM moment_tags WHERE moment_id = :id AND tag_id = :tagId")
    suspend fun deleteMomentTag(id: Long, tagId: Long)

    @Query("DELETE FROM period_tags WHERE period_id = :id AND tag_id = :tagId")
    suspend fun deletePeriodTag(id: Long, tagId: Long)

    @Query("DELETE FROM media_tags WHERE file = :file AND tag_id = :tagId")
    suspend fun deleteMediaTag(file: String, tagId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayRefusals(refusals: List<DayTagRefusalEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMomentRefusal(refusal: MomentTagRefusalEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPeriodRefusal(refusal: PeriodTagRefusalEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMediaRefusal(refusal: MediaTagRefusalEntity)

    @Query("DELETE FROM day_tag_refusals WHERE date = :date AND `key` = :key AND evidence = ''")
    suspend fun forgetDayRefusal(date: LocalDate, key: String)

    @Query("DELETE FROM moment_tag_refusals WHERE moment_id = :id AND `key` = :key AND evidence = ''")
    suspend fun forgetMomentRefusal(id: Long, key: String)

    @Query("DELETE FROM period_tag_refusals WHERE period_id = :id AND `key` = :key AND evidence = ''")
    suspend fun forgetPeriodRefusal(id: Long, key: String)

    @Query("DELETE FROM media_tag_refusals WHERE file = :file AND `key` = :key AND evidence = ''")
    suspend fun forgetMediaRefusal(file: String, key: String)

    @Query("SELECT DISTINCT `key` FROM day_tag_refusals WHERE date = :date")
    suspend fun refusedForDay(date: LocalDate): List<String>

    @Query("SELECT DISTINCT `key` FROM moment_tag_refusals WHERE moment_id = :id")
    suspend fun refusedForMoment(id: Long): List<String>

    @Query("SELECT DISTINCT `key` FROM period_tag_refusals WHERE period_id = :id")
    suspend fun refusedForPeriod(id: Long): List<String>

    @Query("SELECT DISTINCT `key` FROM media_tag_refusals WHERE file = :file")
    suspend fun refusedForMedia(file: String): List<String>

    @Query("$PLACED day_tags AS placed ON tags.id = tag_id WHERE date = :date ORDER BY `key`")
    suspend fun ofDay(date: LocalDate): List<PlacedTag>

    @Query("$PLACED moment_tags AS placed ON tags.id = tag_id WHERE moment_id = :id ORDER BY `key`")
    suspend fun ofMoment(id: Long): List<PlacedTag>

    @Query("$PLACED period_tags AS placed ON tags.id = tag_id WHERE period_id = :id ORDER BY `key`")
    suspend fun ofPeriod(id: Long): List<PlacedTag>

    @Query("$PLACED_MEDIA WHERE file = :file ORDER BY `key`")
    suspend fun ofMedia(file: String): List<PlacedTag>
}

private const val BY = "placed.run_id AS placed_run, (SELECT with_ai FROM tag_runs WHERE id = placed.run_id) AS placed_by_ai"
internal const val PLACED = "SELECT tags.*, from_text AS placed_from_text, $BY FROM tags JOIN"
internal const val PLACED_MEDIA = "SELECT tags.*, 0 AS placed_from_text, $BY FROM tags JOIN media_tags AS placed ON tags.id = tag_id"

@Dao
interface TagDao : TagPlacing {
    @Query("SELECT * FROM tags ORDER BY `key`")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY `key`")
    suspend fun all(): List<TagEntity>

    /** Ceux de la journée elle-même. */
    @Query("SELECT tags.* FROM tags JOIN day_tags ON tags.id = tag_id WHERE date = :date ORDER BY `key`")
    fun observeDay(date: LocalDate): Flow<List<TagEntity>>

    fun observe(target: TagTarget): Flow<List<PlacedTag>> = when (target) {
        is TagTarget.Day -> observeOfDay(target.date)
        is TagTarget.Moment -> observeOfMoment(target.id)
        is TagTarget.Period -> observeOfPeriod(target.id)
        is TagTarget.Media -> observeOfMedia(target.file)
    }

    fun observeRefusals(target: TagTarget): Flow<List<TagRefusal>> = when (target) {
        is TagTarget.Day -> observeDayRefusals(target.date)
        is TagTarget.Moment -> observeMomentRefusals(target.id)
        is TagTarget.Period -> observePeriodRefusals(target.id)
        is TagTarget.Media -> observeMediaRefusals(target.file)
    }

    /** Ceux que les moments et les photos de la journée lui donnent, et qu'elle n'a pas elle-même. */
    @Query(
        """
        SELECT tags.* FROM tags JOIN tagged_days ON tags.id = tagged_days.tag_id WHERE tagged_days.date = :date
        AND id NOT IN (SELECT tag_id FROM day_tags WHERE date = :date) ORDER BY `key`
        """,
    )
    fun observeFromElsewhere(date: LocalDate): Flow<List<TagEntity>>

    /** LE point d'entrée « quelles photos pour quel tag », journées et périodes. Voir aussi [YearSource.filesTagged]. */
    @Query("SELECT * FROM media_tags ORDER BY file, tag_id")
    fun observeMediaTags(): Flow<List<MediaTagEntity>>

    /** Ceux posés sur les journées elles-mêmes, sans ceux de leurs moments ni de leurs photos. */
    @Query("SELECT * FROM day_tags ORDER BY date, tag_id")
    fun observeDayTags(): Flow<List<DayTagEntity>>

    /** Photos et vidéos de journées qui portent ce tag. */
    @Query("SELECT photos.* FROM photos JOIN media_tags ON media_tags.file = photos.file WHERE tag_id = :tagId ORDER BY date DESC, photos.id")
    fun observePhotos(tagId: Long): Flow<List<PhotoEntity>>

    @Query("SELECT `key`, evidence FROM day_tag_refusals WHERE date = :date")
    fun observeDayRefusals(date: LocalDate): Flow<List<TagRefusal>>

    @Query("SELECT `key`, evidence FROM period_tag_refusals WHERE period_id = :id")
    suspend fun periodRefusals(id: Long): List<TagRefusal>

    @Transaction
    suspend fun create(name: String): Long = tagNamed(name)

    @Transaction
    suspend fun add(target: TagTarget, name: String, fromText: Boolean = false) = addTag(target, name, fromText)

    @Transaction
    suspend fun remove(target: TagTarget, tagId: Long, refusals: Set<TagRefusal> = emptySet()) = removeTag(target, tagId, refusals)

    suspend fun addToDay(date: LocalDate, name: String) = add(TagTarget.Day(date), name)

    suspend fun removeFromDay(date: LocalDate, tagId: Long, refusals: Set<TagRefusal> = emptySet()) = remove(TagTarget.Day(date), tagId, refusals)

    suspend fun refuseForDay(date: LocalDate, refusals: Set<TagRefusal>) = refuse(TagTarget.Day(date), refusals)

    /** Renvoie faux, sans rien changer, si un autre tag porte déjà ce nom. Renommé, un tag créé par un passage est à la personne. */
    @Transaction
    suspend fun rename(id: Long, name: String): Boolean {
        val tag = TagEntity(id, TagRules.clean(name))
        if (findTag(tag.key) !in setOf(null, id)) return false
        keyOf(id)?.let { renameProposals(it, tag.name, tag.key) }
        setName(id, tag.name, tag.key)
        return true
    }

    /**
     * Efface un tag partout, sans retour possible. Une journée ou une période qui n'avait que lui disparaît ;
     * rien d'autre ne change.
     */
    @Transaction
    suspend fun deleteForever(id: Long) {
        val dates = datesOf(id)
        // Recréé plus tard, le tag doit pouvoir être proposé à nouveau.
        deleteDayRefusalsOf(id)
        deleteMomentRefusalsOf(id)
        deletePeriodRefusalsOf(id)
        deleteMediaRefusalsOf(id)
        deleteProposalsOf(id)
        deletePeriodsOnlyTagged(id)
        delete(id)
        dates.forEach { deleteIfEmpty(it) }
    }

    /** Les tags et les refus de photos retirées. Dans la transaction qui les retire : `PhotoStore` le fait. */
    suspend fun deleteOrphanMedia() {
        deleteOrphanMediaTags()
        deleteOrphanMediaRefusals()
        deleteOrphanProposals()
    }

    /** La copie [from] s'appelle maintenant [to] : ses tags la suivent. */
    suspend fun renameMedia(from: String, to: String) {
        renameMediaTags(from, to)
        renameMediaRefusals(from, to)
        renameMediaProposals(from, to)
    }

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Query("$PLACED day_tags AS placed ON tags.id = tag_id WHERE date = :date ORDER BY `key`")
    fun observeOfDay(date: LocalDate): Flow<List<PlacedTag>>

    @Query("$PLACED moment_tags AS placed ON tags.id = tag_id WHERE moment_id = :id ORDER BY `key`")
    fun observeOfMoment(id: Long): Flow<List<PlacedTag>>

    @Query("$PLACED period_tags AS placed ON tags.id = tag_id WHERE period_id = :id ORDER BY `key`")
    fun observeOfPeriod(id: Long): Flow<List<PlacedTag>>

    @Query("$PLACED_MEDIA WHERE file = :file ORDER BY `key`")
    fun observeOfMedia(file: String): Flow<List<PlacedTag>>

    @Query("SELECT `key`, evidence FROM moment_tag_refusals WHERE moment_id = :id")
    fun observeMomentRefusals(id: Long): Flow<List<TagRefusal>>

    @Query("SELECT `key`, evidence FROM period_tag_refusals WHERE period_id = :id")
    fun observePeriodRefusals(id: Long): Flow<List<TagRefusal>>

    @Query("SELECT `key`, evidence FROM media_tag_refusals WHERE file = :file")
    fun observeMediaRefusals(file: String): Flow<List<TagRefusal>>

    @Query("UPDATE tags SET name = :name, `key` = :key, run_id = NULL WHERE id = :id")
    suspend fun setName(id: Long, name: String, key: String)

    @Query("UPDATE tag_proposals SET name = :name, `key` = :key WHERE `key` = :old")
    suspend fun renameProposals(old: String, name: String, key: String)

    @Query("SELECT date FROM day_tags WHERE tag_id = :id")
    suspend fun datesOf(id: Long): List<LocalDate>

    @Query(
        """
        DELETE FROM periods WHERE score IS NULL AND TRIM(COALESCE(text, '')) = ''
        AND id IN (SELECT period_id FROM period_tags WHERE tag_id = :id)
        AND id NOT IN (SELECT period_id FROM period_tags WHERE tag_id != :id)
        AND id NOT IN (SELECT period_id FROM period_scores)
        AND id NOT IN (SELECT period_id FROM period_photos)
        """,
    )
    suspend fun deletePeriodsOnlyTagged(id: Long)

    @Query("DELETE FROM day_tag_refusals WHERE `key` = (SELECT `key` FROM tags WHERE id = :id)")
    suspend fun deleteDayRefusalsOf(id: Long)

    @Query("DELETE FROM moment_tag_refusals WHERE `key` = (SELECT `key` FROM tags WHERE id = :id)")
    suspend fun deleteMomentRefusalsOf(id: Long)

    @Query("DELETE FROM period_tag_refusals WHERE `key` = (SELECT `key` FROM tags WHERE id = :id)")
    suspend fun deletePeriodRefusalsOf(id: Long)

    @Query("DELETE FROM media_tag_refusals WHERE `key` = (SELECT `key` FROM tags WHERE id = :id)")
    suspend fun deleteMediaRefusalsOf(id: Long)

    @Query("DELETE FROM tag_proposals WHERE `key` = (SELECT `key` FROM tags WHERE id = :id)")
    suspend fun deleteProposalsOf(id: Long)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM media_tags WHERE file NOT IN ($MEDIA_FILES)")
    suspend fun deleteOrphanMediaTags()

    @Query("DELETE FROM media_tag_refusals WHERE file NOT IN ($MEDIA_FILES)")
    suspend fun deleteOrphanMediaRefusals()

    @Query("DELETE FROM tag_proposals WHERE file IS NOT NULL AND file NOT IN ($MEDIA_FILES)")
    suspend fun deleteOrphanProposals()

    @Query("UPDATE media_tags SET file = :to WHERE file = :from")
    suspend fun renameMediaTags(from: String, to: String)

    @Query("UPDATE media_tag_refusals SET file = :to WHERE file = :from")
    suspend fun renameMediaRefusals(from: String, to: String)

    @Query("UPDATE tag_proposals SET file = :to WHERE file = :from")
    suspend fun renameMediaProposals(from: String, to: String)
}

private const val MEDIA_FILES = "SELECT file FROM photos UNION ALL SELECT file FROM period_photos"
