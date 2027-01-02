package fr.timothesandt.pixelyear.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PlaceRules
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Une note à placer : la journée [date], ou son moment [momentId]. */
data class PlaceTarget(val date: LocalDate, val momentId: Long? = null)

/** Ce qu'une note avait comme lieu avant une action groupée. [before] nul : rien. */
data class PlaceBefore(val target: PlaceTarget, val before: NotedPlace?)

/** De quoi annuler une action groupée : les lieux et les noms d'avant, et le lieu [to] où tout est allé. */
data class PlaceChange(val notes: List<PlaceBefore>, val names: List<PlaceNameEntity>?, val to: Place)

data class PlacedDay(val date: LocalDate, val latitude: Double, val longitude: Double)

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

    /**
     * Met toutes les notes de [targets] au même endroit, d'un bloc. Celles qui n'existent plus sont laissées. [from] :
     * l'ancien endroit, si tout le quitte ; son nom suit, sauf si le nouveau en a déjà un. [keepName] : il y reste aussi,
     * parce que des photos y restent.
     */
    @Transaction
    suspend fun moveAll(targets: List<PlaceTarget>, to: Place, from: Place? = null, keepName: Boolean = false): PlaceChange {
        val here = targets.distinct().filter { if (it.momentId != null) momentExists(it.momentId) else dayExists(it.date) }
        val before = here.map { PlaceBefore(it, findOf(it)) }
        here.forEach { set(it, Place(to.latitude, to.longitude), PlaceSource.MANUAL) }
        val names = names()
        fun nameAt(place: Place) = PlaceRules.nameAt(names, place, null) { Place(it.latitude, it.longitude) }
        val old = from?.let(::nameAt)
        val new = nameAt(to)
        if (old != null && old.id != new?.id) {
            when {
                keepName && new == null -> putName(old.copy(id = 0, latitude = to.latitude, longitude = to.longitude))
                keepName -> Unit
                new == null -> putName(old.copy(latitude = to.latitude, longitude = to.longitude))
                else -> deleteName(old.id)
            }
        } else if (old != null && !keepName) {
            putName(old.copy(latitude = to.latitude, longitude = to.longitude))
        }
        return PlaceChange(before, names.takeIf { old != null }, Place(to.latitude, to.longitude))
    }

    /** Rend à chaque note le lieu d'avant [change], sauf si la personne y a touché depuis. */
    @Transaction
    suspend fun undo(change: PlaceChange) {
        change.notes.forEach { (target, before) ->
            val now = findOf(target)
            if (now?.place != change.to || now.source != PlaceSource.MANUAL) return@forEach
            when {
                before == null && target.momentId != null -> deleteMoment(target.momentId)
                before == null -> deleteDay(target.date)
                before is MomentPlaceEntity -> putMoment(before)
                before is DayPlaceEntity -> putDay(before)
            }
        }
        change.names?.let { names ->
            deleteNames()
            names.forEach { putName(it) }
        }
    }

    /** Tous les lieux des journées et des moments, du plus récent au plus ancien. */
    @Query(
        """
        SELECT date, latitude, longitude FROM day_places WHERE latitude IS NOT NULL
        UNION ALL SELECT moments.date, latitude, longitude FROM moment_places JOIN moments ON moments.id = moment_id WHERE latitude IS NOT NULL
        ORDER BY date DESC
        """,
    )
    suspend fun noted(): List<PlacedDay>

    /** Lieux des photos et vidéos de la journée, dans l'ordre. */
    @Query("SELECT media_places.* FROM media_places JOIN photos ON photos.file = media_places.file WHERE date = :date ORDER BY photos.id")
    fun observeMedia(date: LocalDate): Flow<List<MediaPlaceEntity>>

    /** Lieux de toutes les photos et vidéos, des journées comme des périodes. */
    @Query("SELECT * FROM media_places")
    fun observeAllMedia(): Flow<List<MediaPlaceEntity>>

    /** Le dernier lieu connu d'une journée, pour ouvrir une carte près de là où vit la personne. */
    @Query("SELECT * FROM day_places WHERE latitude IS NOT NULL ORDER BY date DESC LIMIT 1")
    suspend fun findLastDay(): DayPlaceEntity?

    @Query("SELECT * FROM day_places WHERE date = :date")
    suspend fun findDay(date: LocalDate): DayPlaceEntity?

    @Query("SELECT * FROM moment_places WHERE moment_id = :id")
    suspend fun findMoment(id: Long): MomentPlaceEntity?

    /** Où étaient les journées de [from] à [to] : là où elles ont été notées, et là où leurs photos ont été prises. */
    @Query(
        """
        SELECT date, latitude, longitude FROM day_places WHERE latitude IS NOT NULL AND date BETWEEN :from AND :to
        UNION SELECT date, media_places.latitude, media_places.longitude FROM media_places JOIN photos ON photos.file = media_places.file
        WHERE date BETWEEN :from AND :to
        """,
    )
    suspend fun between(from: LocalDate, to: LocalDate): List<PlacedDay>

    @Query("SELECT * FROM place_names ORDER BY id")
    fun observeNames(): Flow<List<PlaceNameEntity>>

    @Query("SELECT * FROM place_names ORDER BY id")
    suspend fun names(): List<PlaceNameEntity>

    @Query("SELECT * FROM addresses WHERE spot = :spot")
    fun observeAddress(spot: String): Flow<AddressEntity?>

    @Query("SELECT * FROM addresses WHERE spot = :spot")
    suspend fun findAddress(spot: String): AddressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAddress(address: AddressEntity)

    /** Nomme l'endroit, ou change le nom qui vaut déjà pour lui, partout où il sert. Vide, le nom disparaît. */
    @Transaction
    suspend fun rename(place: Place, accuracy: Double?, name: String) {
        val current = PlaceRules.nameAt(names(), place, accuracy) { Place(it.latitude, it.longitude) }
        val text = name.trim().take(PlaceRules.LONGEST_NAME)
        when {
            text.isEmpty() -> current?.let { deleteName(it.id) }
            current != null -> putName(current.copy(name = text))
            else -> putName(PlaceNameEntity(name = text, latitude = place.latitude, longitude = place.longitude))
        }
    }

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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putName(name: PlaceNameEntity)

    @Query("DELETE FROM day_places WHERE date = :date")
    suspend fun deleteDay(date: LocalDate)

    @Query("DELETE FROM moment_places WHERE moment_id = :id")
    suspend fun deleteMoment(id: Long)

    @Query("DELETE FROM place_names")
    suspend fun deleteNames()

    @Query("DELETE FROM place_names WHERE id = :id")
    suspend fun deleteName(id: Long)
}
