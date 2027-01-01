package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import fr.timothesandt.pixelyear.domain.Place
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Une note à placer : la journée [date], ou son moment [momentId]. */
data class PlaceTarget(val date: LocalDate, val momentId: Long? = null)

@Dao
interface PlaceDao {
    /** Pose ou remplace le lieu choisi par la personne. Une journée peut n'avoir que lui. */
    @Transaction
    suspend fun set(target: PlaceTarget, place: Place, source: PlaceSource, accuracy: Double? = null) {
        if (target.momentId != null) {
            putMoment(MomentPlaceEntity(target.momentId, place.latitude, place.longitude, accuracy, source))
        } else {
            insertDayIfMissing(DayEntity(target.date))
            putDay(DayPlaceEntity(target.date, place.latitude, place.longitude, accuracy, source))
        }
    }

    /**
     * Pose un lieu mesuré tout seul, s'il n'y en a aucun et que la note existe encore. Jamais à la place d'un autre :
     * ni choisi, ni retiré, ni déjà mesuré quand la note a été donnée.
     */
    @Transaction
    suspend fun setAutomatic(target: PlaceTarget, place: Place, accuracy: Double?): Boolean {
        val exists = if (target.momentId != null) momentExists(target.momentId) else dayExists(target.date)
        if (!exists || findOf(target) != null) return false
        set(target, place, PlaceSource.AUTOMATIC, accuracy)
        return true
    }

    /** Le retire, et s'en souvient : une mesure encore en route ne doit pas le remettre. */
    suspend fun remove(target: PlaceTarget) = if (target.momentId != null) {
        putMoment(MomentPlaceEntity(target.momentId, null, null, null, PlaceSource.REMOVED))
    } else {
        putDay(DayPlaceEntity(target.date, null, null, null, PlaceSource.REMOVED))
    }

    private suspend fun findOf(target: PlaceTarget): NotedPlace? =
        if (target.momentId != null) findMoment(target.momentId) else findDay(target.date)

    /** Lieux des photos et vidéos de la journée, dans l'ordre. */
    @Query("SELECT media_places.* FROM media_places JOIN photos ON photos.file = media_places.file WHERE date = :date ORDER BY photos.id")
    fun observeMedia(date: LocalDate): Flow<List<MediaPlaceEntity>>

    @Query("SELECT * FROM day_places WHERE date = :date")
    suspend fun findDay(date: LocalDate): DayPlaceEntity?

    @Query("SELECT * FROM moment_places WHERE moment_id = :id")
    suspend fun findMoment(id: Long): MomentPlaceEntity?

    // Briques des transactions ci-dessus : ne pas les appeler directement.

    @Query("SELECT EXISTS (SELECT 1 FROM days WHERE date = :date)")
    suspend fun dayExists(date: LocalDate): Boolean

    @Query("SELECT EXISTS (SELECT 1 FROM moments WHERE id = :id)")
    suspend fun momentExists(id: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDayIfMissing(day: DayEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDay(place: DayPlaceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMoment(place: MomentPlaceEntity)
}
