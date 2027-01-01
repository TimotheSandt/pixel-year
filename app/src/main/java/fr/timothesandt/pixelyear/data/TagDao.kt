package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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

@Dao
interface TagDao : TagNames {
    @Query("SELECT * FROM tags ORDER BY `key`")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT tags.* FROM tags JOIN day_tags ON tags.id = tag_id WHERE date = :date ORDER BY `key`")
    fun observeDay(date: LocalDate): Flow<List<TagEntity>>

    @Query("SELECT `key`, evidence FROM day_tag_refusals WHERE date = :date")
    fun observeDayRefusals(date: LocalDate): Flow<List<TagRefusal>>

    @Query("SELECT `key`, evidence FROM period_tag_refusals WHERE period_id = :id")
    suspend fun periodRefusals(id: Long): List<TagRefusal>

    @Transaction
    suspend fun create(name: String): Long = tagNamed(name)

    /** Une journée peut n'avoir que des tags : elle existe alors sans note. */
    @Transaction
    suspend fun addToDay(date: LocalDate, name: String) {
        insertDayIfMissing(DayEntity(date))
        insertDayTag(DayTagEntity(date, tagNamed(name)))
    }

    /** [refusals] : ce qui le proposerait à nouveau tout de suite. */
    @Transaction
    suspend fun removeFromDay(date: LocalDate, tagId: Long, refusals: Set<TagRefusal> = emptySet()) {
        deleteDayTag(date, tagId)
        insertDayRefusals(refusals.map { DayTagRefusalEntity(date, it.key, it.evidence) })
        deleteIfEmpty(date)
    }

    suspend fun refuseForDay(date: LocalDate, refusals: Set<TagRefusal>) {
        insertDayRefusals(refusals.map { DayTagRefusalEntity(date, it.key, it.evidence) })
    }

    /** Renvoie faux, sans rien changer, si un autre tag porte déjà ce nom. */
    @Transaction
    suspend fun rename(id: Long, name: String): Boolean {
        val tag = TagEntity(id, TagRules.clean(name))
        if (findTag(tag.key) !in setOf(null, id)) return false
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
        deletePeriodRefusalsOf(id)
        deletePeriodsOnlyTagged(id)
        delete(id)
        dates.forEach { deleteIfEmpty(it) }
    }

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayIfMissing(day: DayEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayTag(tag: DayTagEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayRefusals(refusals: List<DayTagRefusalEntity>)

    @Query("DELETE FROM day_tags WHERE date = :date AND tag_id = :tagId")
    suspend fun deleteDayTag(date: LocalDate, tagId: Long)

    @Query(DELETE_EMPTY_DAY)
    suspend fun deleteIfEmpty(date: LocalDate)

    @Query("UPDATE tags SET name = :name, `key` = :key WHERE id = :id")
    suspend fun setName(id: Long, name: String, key: String)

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

    @Query("DELETE FROM period_tag_refusals WHERE `key` = (SELECT `key` FROM tags WHERE id = :id)")
    suspend fun deletePeriodRefusalsOf(id: Long)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun delete(id: Long)
}
