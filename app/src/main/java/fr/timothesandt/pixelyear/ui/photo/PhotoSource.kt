package fr.timothesandt.pixelyear.ui.photo

import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.data.PeriodPhotoEntity
import fr.timothesandt.pixelyear.data.PhotoEntity
import fr.timothesandt.pixelyear.data.StoredPhoto
import fr.timothesandt.pixelyear.photo.CopyFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * Une photo ou une vidéo à l'écran : [stored] si l'app en a sa copie, sinon [key] est son adresse dans le téléphone.
 * [moment] : celui où elle est rangée, quand l'écran montre toute la journée.
 */
data class ShownPhoto(val key: String, val isVideo: Boolean, val stored: StoredPhoto? = null, val moment: MomentRecord? = null) {
    constructor(stored: StoredPhoto) : this(stored.file, stored.duration != null, stored)
}

/** Ce à quoi appartiennent des photos : une journée, une période, ou une période pas encore enregistrée. */
interface PhotoSource {
    val first: LocalDate
    val last: LocalDate
    val isPeriod: Boolean
    val photos: Flow<List<ShownPhoto>>

    /** Ajoute les photos et vidéos à ces [addresses]. Renvoie celles qui n'ont pas pu l'être. */
    suspend fun add(addresses: List<String>): Map<String, CopyFailure>
    suspend fun remove(photos: List<ShownPhoto>)

    /** Les moments où l'on peut ranger une photo d'ici. Vide pour une période. */
    val moments: Flow<List<MomentRecord>> get() = flowOf(emptyList())
    suspend fun putIn(photos: List<ShownPhoto>, moment: Long?) = Unit

    /** La journée ou la période disparaîtrait-elle en perdant toutes ses photos ? */
    suspend fun hasOnlyPhotos(): Boolean
}

class DayPhotoSource(private val app: PixelYearApplication, date: LocalDate) : PhotoSource {
    override val first = date
    override val last = date
    override val isPeriod = false
    override val moments = app.momentsOf(date)
    override val photos = combine(app.database.photoDao().observe(date), moments) { all, moments ->
        all.map { photo: PhotoEntity -> ShownPhoto(photo).copy(moment = moments.find { it.moment.id == photo.momentId }) }
    }
    override suspend fun putIn(photos: List<ShownPhoto>, moment: Long?) = app.putIn(photos, moment)
    override suspend fun add(addresses: List<String>) = app.photos.add(first, addresses)
    override suspend fun remove(photos: List<ShownPhoto>) = app.photos.remove(photos.mapNotNull { it.stored })
    override suspend fun hasOnlyPhotos() = app.database.photoDao().hasOnlyPhotos(first)
}

/** Les photos d'un moment. Ajoutées ou supprimées ici, elles le sont aussi pour sa journée. */
class MomentPhotoSource(private val app: PixelYearApplication, date: LocalDate, val id: Long) : PhotoSource {
    override val first = date
    override val last = date
    override val isPeriod = false
    override val moments = app.momentsOf(date)
    override val photos = app.database.photoDao().observeMoment(id).map { all -> all.map { photo: PhotoEntity -> ShownPhoto(photo) } }
    override suspend fun putIn(photos: List<ShownPhoto>, moment: Long?) = app.putIn(photos, moment)
    override suspend fun add(addresses: List<String>) = app.photos.add(first, addresses, id)
    override suspend fun remove(photos: List<ShownPhoto>) = app.photos.remove(photos.mapNotNull { it.stored })

    /** Jamais : il reste au moins le moment. */
    override suspend fun hasOnlyPhotos() = false
}

private fun PixelYearApplication.momentsOf(date: LocalDate): Flow<List<MomentRecord>> =
    database.journalDao().observeRecord(date).map { record -> record?.moments.orEmpty().sortedWith(compareBy({ it.moment.afterMidnight }, { it.moment.time })) }

private suspend fun PixelYearApplication.putIn(photos: List<ShownPhoto>, moment: Long?) =
    database.photoDao().putIn(photos.mapNotNull { it.stored?.id }, moment)

/** [first] et [last] ne servent qu'à proposer des photos. */
class PeriodPhotoSource(
    private val app: PixelYearApplication,
    private val id: Long,
    override val first: LocalDate,
    override val last: LocalDate,
) : PhotoSource {
    override val isPeriod = true
    override val photos = app.database.periodDao().observePhotos(id).map { all -> all.map { photo: PeriodPhotoEntity -> ShownPhoto(photo) } }
    override suspend fun add(addresses: List<String>) = app.photos.add(id, addresses)
    override suspend fun remove(photos: List<ShownPhoto>) = app.photos.remove(photos.mapNotNull { it.stored })
    override suspend fun hasOnlyPhotos() =
        app.database.periodDao().all().find { it.period.id == id }?.copy(photos = emptyList())?.hasContent == false
}
