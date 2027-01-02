package fr.timothesandt.pixelyear.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import fr.timothesandt.pixelyear.domain.TagFound
import fr.timothesandt.pixelyear.domain.TagRefusal
import fr.timothesandt.pixelyear.domain.TagRules
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.flow.Flow

/** Un passage de « Créer tous les tags ». Gardé après coup : c'est par lui qu'on sait ce qu'il a posé, et qu'on peut l'annuler. */
@Entity(tableName = "tag_runs")
data class TagRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val started: LocalDateTime,
    /** L'IA du téléphone a lu les textes et les photos ; sinon, les mots-clés ont lu les textes. */
    @ColumnInfo(name = "with_ai") val withAi: Boolean,
    val finished: Boolean = false,
)

/** Ce qu'un passage en cours a déjà lu ([TagTarget.code]) : il reprend là. Vidé à la fin. */
@Entity(
    tableName = "tag_run_done",
    primaryKeys = ["run_id", "target"],
    foreignKeys = [ForeignKey(TagRunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class TagRunDoneEntity(@ColumnInfo(name = "run_id") val run: Long, val target: String)

/** Un tag qu'un passage n'a pas posé lui-même : la personne décide. Un seul des quatre endroits est rempli. */
@Entity(
    tableName = "tag_proposals",
    foreignKeys = [
        ForeignKey(TagRunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(DayEntity::class, ["date"], ["date"], onDelete = ForeignKey.CASCADE),
        ForeignKey(MomentEntity::class, ["id"], ["moment_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(PeriodEntity::class, ["id"], ["period_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("run_id"), Index("date"), Index("moment_id"), Index("period_id"), Index("key")],
)
data class TagProposalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "run_id") val run: Long,
    val name: String,
    val key: String = TagRules.key(name),
    /** Assez sûr pour être posé, mais le tag n'existe pas encore : voir [TagRunDao.settle]. */
    val sure: Boolean,
    /** Les mots qui l'ont fait trouver, un par ligne : refusés avec lui. Vide s'il vient de l'IA. */
    val evidence: String = "",
    val date: LocalDate? = null,
    @ColumnInfo(name = "moment_id") val momentId: Long? = null,
    @ColumnInfo(name = "period_id") val periodId: Long? = null,
    val file: String? = null,
) {
    val target: TagTarget
        get() = when {
            date != null -> TagTarget.Day(date)
            momentId != null -> TagTarget.Moment(momentId)
            periodId != null -> TagTarget.Period(periodId)
            else -> TagTarget.Media(checkNotNull(file))
        }

    companion object {
        fun of(run: Long, target: TagTarget, found: TagFound) = TagProposalEntity(
            run = run, name = TagRules.clean(found.name), sure = found.sure, evidence = found.evidence.joinToString("\n"),
            date = (target as? TagTarget.Day)?.date,
            momentId = (target as? TagTarget.Moment)?.id,
            periodId = (target as? TagTarget.Period)?.id,
            file = (target as? TagTarget.Media)?.file,
        )
    }
}

/** Une proposition et de quoi la juger : le texte de l'endroit, ou sa photo. */
data class ShownProposal(
    val id: Long,
    val name: String,
    val key: String,
    val file: String?,
    val text: String?,
    /** Jour de la journée, du moment ou de la photo ; premier jour d'une période. */
    val day: LocalDate?,
)

data class TagRunCounts(val added: Int, val created: Int)

@Dao
interface TagRunDao : TagPlacing {
    /** Le plus récent, en cours ou fini ; liste vide s'il n'y en a jamais eu. */
    @Query("SELECT * FROM tag_runs ORDER BY id DESC LIMIT 1")
    fun observeRuns(): Flow<List<TagRunEntity>>

    @Query("SELECT * FROM tag_runs ORDER BY id DESC LIMIT 1")
    suspend fun last(): TagRunEntity?

    @Insert
    suspend fun insertRun(run: TagRunEntity): Long

    @Query("SELECT target FROM tag_run_done WHERE run_id = :run")
    suspend fun done(run: Long): List<String>

    /** Ce que le passage a posé et qui y est encore, et les tags qu'il a créés. */
    @Query(
        """
        SELECT (SELECT COUNT(*) FROM day_tags WHERE run_id = :run) + (SELECT COUNT(*) FROM moment_tags WHERE run_id = :run)
        + (SELECT COUNT(*) FROM period_tags WHERE run_id = :run) + (SELECT COUNT(*) FROM media_tags WHERE run_id = :run) AS added,
        (SELECT COUNT(*) FROM tags WHERE run_id = :run) AS created
        """,
    )
    fun observeCounts(run: Long): Flow<TagRunCounts>

    /**
     * Range ce que [target] a donné, et retient qu'il est lu, d'un seul coup : coupé au milieu, il sera relu en entier.
     * Un tag sûr que la personne a déjà est posé. Les autres attendent. Rien de ce qu'elle a mis ou retiré ici ne change.
     */
    @Transaction
    suspend fun record(run: Long, target: TagTarget, found: List<TagFound>) {
        markDone(TagRunDoneEntity(run, target.code))
        // Supprimé pendant la lecture.
        if (!exists(target)) return
        val closed = tagsAt(target).map { it.tag.key }.toSet() + refusedAt(target)
        found.distinctBy { TagRules.key(it.name) }.filter { TagRules.key(it.name) !in closed }.forEach { tag ->
            val known = findTag(TagRules.key(tag.name))
            if (tag.sure && known != null) {
                place(target, known, fromText = target !is TagTarget.Media, run = run)
            } else if (!isProposed(TagRules.key(tag.name), target)) {
                insertProposal(TagProposalEntity.of(run, target, tag))
            }
        }
    }

    private suspend fun isProposed(key: String, target: TagTarget): Boolean = proposalsOf(key).any { it.target == target }

    /**
     * Fin de la lecture. Un tag nouveau n'est créé que s'il est sûr à [fewest] endroits au moins, et seulement les [most] plus
     * fréquents : la personne n'en voulait pas des dizaines. Le reste lui est proposé.
     */
    @Transaction
    suspend fun settle(run: Long, fewest: Int = FEWEST, most: Int = MOST) {
        proposals().filter { it.run == run && it.sure }.groupBy { it.key }.values
            .filter { it.size >= fewest }.sortedByDescending { it.size }.take(most)
            .forEach { same ->
                val tag = findTag(same.first().key) ?: insertTag(TagEntity(name = same.first().name, run = run))
                same.forEach {
                    // Entre la lecture et ici, la personne a pu le mettre ou le refuser elle-même.
                    val closed = it.key in refusedAt(it.target) || tagsAt(it.target).any { placed -> placed.tag.id == tag }
                    if (!closed) place(it.target, tag, fromText = it.target !is TagTarget.Media, run = run)
                    deleteProposal(it.id)
                }
            }
        finish(run)
        forgetDone(run)
    }

    /** La personne accepte [ids] et refuse [refused], toutes du même tag : ces tags sont alors les siens. */
    @Transaction
    suspend fun decide(ids: Collection<Long>, refused: Collection<Long>) {
        val all = proposals().associateBy { it.id }
        ids.mapNotNull(all::get).forEach { proposal ->
            addTag(proposal.target, proposal.name, fromText = proposal.target !is TagTarget.Media)
            deleteProposal(proposal.id)
        }
        refused.mapNotNull(all::get).forEach { proposal ->
            refuse(proposal.target, proposal.evidence.lines().map { TagRefusal(proposal.key, it) }.toSet() + removalOf(proposal.key))
            deleteProposal(proposal.id)
        }
    }

    /**
     * Annule tout le passage [run], fini ou non : les tags qu'il a posés, ceux qu'il a créés et que rien d'autre ne porte,
     * et ce qu'il propose. Ce que la personne a mis, accepté ou retiré reste.
     */
    @Transaction
    suspend fun undo(run: Long) {
        val days = daysPlacedBy(run)
        val periods = periodsPlacedBy(run)
        undoDays(run)
        undoMoments(run)
        undoPeriods(run)
        undoMedia(run)
        deleteUnusedTagsOf(run)
        keepTagsOf(run)
        deleteRun(run)
        // Un texte effacé depuis : l'endroit ne tenait plus que par ce tag.
        days.forEach { deleteIfEmpty(it) }
        periods.forEach { deletePeriodIfEmpty(it) }
    }

    @Query(
        """
        SELECT tag_proposals.id, tag_proposals.name, tag_proposals.`key`, tag_proposals.file,
        COALESCE(days.reason, moments.reason, periods.text) AS text,
        COALESCE(tag_proposals.date, moments.date, periods.start, photos.date, own.start) AS day
        FROM tag_proposals
        LEFT JOIN days ON days.date = tag_proposals.date
        LEFT JOIN moments ON moments.id = tag_proposals.moment_id
        LEFT JOIN periods ON periods.id = tag_proposals.period_id
        LEFT JOIN photos ON photos.file = tag_proposals.file
        LEFT JOIN period_photos ON period_photos.file = tag_proposals.file
        LEFT JOIN periods AS own ON own.id = period_photos.period_id
        ORDER BY day DESC, tag_proposals.id
        """,
    )
    fun observeProposals(): Flow<List<ShownProposal>>

    @Query("SELECT * FROM tag_proposals")
    suspend fun proposals(): List<TagProposalEntity>

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Query("SELECT * FROM tag_proposals WHERE `key` = :key")
    suspend fun proposalsOf(key: String): List<TagProposalEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markDone(done: TagRunDoneEntity)

    @Insert
    suspend fun insertProposal(proposal: TagProposalEntity)

    @Query("DELETE FROM tag_proposals WHERE id = :id")
    suspend fun deleteProposal(id: Long)

    @Query("UPDATE tag_runs SET finished = 1 WHERE id = :run")
    suspend fun finish(run: Long)

    @Query("DELETE FROM tag_run_done WHERE run_id = :run")
    suspend fun forgetDone(run: Long)

    /** Ceux qui servent encore sont maintenant à la personne. */
    @Query("UPDATE tags SET run_id = NULL WHERE run_id = :run")
    suspend fun keepTagsOf(run: Long)

    /** Emporte ses propositions et ce qu'il avait lu. */
    @Query("DELETE FROM tag_runs WHERE id = :run")
    suspend fun deleteRun(run: Long)

    @Query("SELECT date FROM day_tags WHERE run_id = :run")
    suspend fun daysPlacedBy(run: Long): List<LocalDate>

    @Query("SELECT period_id FROM period_tags WHERE run_id = :run")
    suspend fun periodsPlacedBy(run: Long): List<Long>

    @Query("DELETE FROM day_tags WHERE run_id = :run")
    suspend fun undoDays(run: Long)

    @Query("DELETE FROM moment_tags WHERE run_id = :run")
    suspend fun undoMoments(run: Long)

    @Query("DELETE FROM period_tags WHERE run_id = :run")
    suspend fun undoPeriods(run: Long)

    @Query("DELETE FROM media_tags WHERE run_id = :run")
    suspend fun undoMedia(run: Long)

    @Query(
        """
        DELETE FROM tags WHERE run_id = :run AND id NOT IN (
            SELECT tag_id FROM day_tags UNION SELECT tag_id FROM moment_tags UNION SELECT tag_id FROM period_tags UNION SELECT tag_id FROM media_tags
        )
        """,
    )
    suspend fun deleteUnusedTagsOf(run: Long)

    @Query(DELETE_EMPTY_PERIOD)
    suspend fun deletePeriodIfEmpty(id: Long)

    companion object {
        const val FEWEST = 3
        const val MOST = 15
    }
}
