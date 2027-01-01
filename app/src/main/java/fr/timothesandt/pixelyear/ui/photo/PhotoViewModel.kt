package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.data.MomentRecord
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.domain.PhotoRules
import fr.timothesandt.pixelyear.domain.PhotoSuggestions
import fr.timothesandt.pixelyear.photo.CopyFailure
import fr.timothesandt.pixelyear.photo.MediaDescription
import fr.timothesandt.pixelyear.photo.MediaSize
import fr.timothesandt.pixelyear.photo.PhotoAccess
import fr.timothesandt.pixelyear.photo.PhotoStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/** Les photos de [source], et celles qu'on peut lui ajouter. */
class PhotoViewModel(val source: PhotoSource, private val app: PixelYearApplication) : ViewModel() {
    /** Nul tant que la base n'a pas répondu. */
    val photos: StateFlow<List<ShownPhoto>?> =
        source.photos.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    var access by mutableStateOf(PhotoAccess.DENIED)
        private set

    /** Les photos ou les vidéos manquent, alors que les autres sont visibles : les proposer demande un accord de plus. */
    var missing by mutableStateOf<Missing?>(null)
        private set

    enum class Missing { PHOTOS, VIDEOS }

    /** Place libre, relue avant chaque choix. */
    var room by mutableLongStateOf(Long.MAX_VALUE)
        private set

    /** Choisies avec le sélecteur d'Android, en attendant que la personne ait vu leur taille. */
    var picked by mutableStateOf<Picked?>(null)
        private set

    data class Picked(val addresses: List<String>, val size: MediaSize)

    /** Android cache le lieu : les copies ne l'auront pas. */
    var placesHidden by mutableStateOf(false)
        private set

    /** Nul tant que rien n'est trouvé ; se remplit au fur et à mesure pour une longue période. */
    var suggestions by mutableStateOf<PhotoSuggestions?>(null)
        private set

    /** Adresses cochées, dans l'ordre où elles l'ont été. */
    var chosen by mutableStateOf<List<String>>(emptyList())
        private set

    var adding by mutableStateOf(false)
        private set

    /** Ce qui n'a pas pu être copié la dernière fois. */
    var failures by mutableStateOf<Collection<CopyFailure>>(emptyList())
        private set

    var searching by mutableStateOf(false)
        private set
    private var search: Job? = null

    /** Relit l'accès et cherche les photos à proposer. */
    fun refresh() {
        val photos = app.photoLibrary.access()
        val videos = app.photoLibrary.videoAccess()
        access = minOf(photos, videos)
        missing = when {
            photos == PhotoAccess.FULL && videos == PhotoAccess.DENIED -> Missing.VIDEOS
            videos == PhotoAccess.FULL && photos == PhotoAccess.DENIED -> Missing.PHOTOS
            else -> null
        }
        placesHidden = access != PhotoAccess.DENIED && !app.photoLibrary.showsPlaces()
        room = app.photos.room()
        search?.cancel()
        searching = access != PhotoAccess.DENIED
        if (!searching) {
            suggestions = null
            return
        }
        // Déjà affichées : les remplacer d'un coup, pour ne pas perdre l'endroit où l'on regardait.
        val progressive = suggestions == null
        search = viewModelScope.launch {
            val zone = ZoneId.systemDefault()
            val end = app.settings.settings.value.dayEnd
            val found = mutableListOf<LibraryPhoto>()
            suspend fun show() {
                val all = found.toList()
                suggestions = withContext(Dispatchers.Default) { PhotoRules.suggest(all, source.first, source.last, zone, end) }
            }
            for ((from, to) in PhotoRules.windows(source.first, source.last)) {
                val more = try {
                    app.photoLibrary.between(end.startOf(from, zone).toInstant(), end.startOf(to, zone).toInstant())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Accès retiré pendant la recherche.
                    emptyList()
                }
                found += more
                if (progressive && more.isNotEmpty()) show()
            }
            show()
            searching = false
            // Une photo qui n'est plus visible ne doit pas rester cochée en secret.
            val visible = found.map { it.address }.toSet()
            chosen = chosen.filter { it in visible }
        }
    }

    /** Toutes les propositions, dans l'ordre de l'écran. */
    val order: List<String> get() = suggested.map { it.address }
    private val suggested: List<LibraryPhoto> get() = suggestions?.let { it.during.values.flatten() + it.nextDays }.orEmpty()

    /** Ce que prendra tout ce qui est coché. */
    val chosenSize: MediaSize
        get() {
            val ticked = chosen.toSet()
            val (videos, photos) = suggested.filter { it.address in ticked }.partition { it.duration != null }
            return MediaSize(videos.size, photos.size, (videos + photos).sumOf { it.copySize })
        }

    fun toggle(address: String) = choose(if (address in chosen) chosen - address else chosen + address)

    fun choose(addresses: List<String>) {
        chosen = addresses
    }

    /** Des photos venues du sélecteur d'Android. Avec une vidéo, la taille se dit avant. */
    fun pick(addresses: List<String>, onAdded: () -> Unit) {
        if (addresses.isEmpty()) return
        viewModelScope.launch {
            room = app.photos.room()
            val size = app.photos.measure(addresses)
            if (size.videos > 0) picked = Picked(addresses, size) else add(addresses, onAdded)
        }
    }

    fun forgetPicked() {
        picked = null
    }

    fun add(addresses: List<String>, onAdded: () -> Unit) {
        if (addresses.isEmpty() || adding) return
        adding = true
        picked = null
        viewModelScope.launch {
            try {
                val refused = source.add(addresses)
                chosen = emptyList()
                failures = refused.values.toList()
                if (refused.isEmpty()) onAdded()
            } catch (e: CancellationException) {
                // Copie annulée par la personne, et non cet écran qui se ferme.
                if (!isActive) throw e
            } finally {
                adding = false
                room = app.photos.room()
            }
        }
    }

    fun remove(photos: List<ShownPhoto>, onRemoved: () -> Unit) {
        viewModelScope.launch {
            source.remove(photos)
            onRemoved()
        }
    }

    val moments: StateFlow<List<MomentRecord>> = source.moments.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun putIn(photos: List<ShownPhoto>, moment: Long?) {
        viewModelScope.launch { source.putIn(photos, moment) }
    }

    suspend fun sizeOf(photos: List<ShownPhoto>): Long = app.photos.sizeOf(photos.mapNotNull { it.stored })

    suspend fun describe(photo: ShownPhoto): MediaDescription =
        photo.stored?.let { app.photos.describe(it) } ?: app.photos.describe(photo.key)

    suspend fun load(photo: ShownPhoto, side: Int): Bitmap? = app.photos.load(photo, side)

    fun addressOf(photo: ShownPhoto): Uri = if (photo.stored != null) app.photos.file(photo.key).toUri() else photo.key.toUri()

    suspend fun thumbnail(address: String, side: Int): Bitmap? = app.photoLibrary.thumbnail(address, side)
}

/** [key] distingue les sources d'un même écran. */
@Composable
fun photoViewModel(key: String, source: (PixelYearApplication) -> PhotoSource): PhotoViewModel {
    val app = LocalContext.current.applicationContext as PixelYearApplication
    return viewModel(key = "photos-$key", factory = viewModelFactory { initializer { PhotoViewModel(source(app), app) } })
}

@Composable
fun dayPhotoViewModel(date: LocalDate): PhotoViewModel = photoViewModel("$date") { DayPhotoSource(it, date) }

@Composable
fun momentPhotoViewModel(date: LocalDate, id: Long): PhotoViewModel = photoViewModel("moment-$id") { MomentPhotoSource(it, date, id) }

/** La copie de l'app, ou l'original si la photo n'est que choisie. */
suspend fun PhotoStore.load(photo: ShownPhoto, side: Int): Bitmap? =
    if (photo.stored != null) load(photo.key, side) else loadOriginal(photo.key, side)
