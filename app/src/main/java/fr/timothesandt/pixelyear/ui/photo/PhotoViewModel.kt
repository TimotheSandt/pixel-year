package fr.timothesandt.pixelyear.ui.photo

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import fr.timothesandt.pixelyear.PixelYearApplication
import fr.timothesandt.pixelyear.domain.LibraryPhoto
import fr.timothesandt.pixelyear.domain.PhotoRules
import fr.timothesandt.pixelyear.domain.PhotoSuggestions
import fr.timothesandt.pixelyear.photo.PhotoAccess
import fr.timothesandt.pixelyear.photo.PhotoStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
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

    /** Nul tant que rien n'est trouvé ; se remplit au fur et à mesure pour une longue période. */
    var suggestions by mutableStateOf<PhotoSuggestions?>(null)
        private set

    /** Adresses cochées, dans l'ordre où elles l'ont été. */
    var chosen by mutableStateOf<List<String>>(emptyList())
        private set

    var adding by mutableStateOf(false)
        private set

    /** Photos qui n'ont pas pu être copiées la dernière fois. */
    var failed by mutableIntStateOf(0)
        private set

    var searching by mutableStateOf(false)
        private set
    private var search: Job? = null

    /** Relit l'accès et cherche les photos à proposer. */
    fun refresh() {
        access = app.photoLibrary.access()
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
            val found = mutableListOf<LibraryPhoto>()
            suspend fun show() {
                val all = found.toList()
                suggestions = withContext(Dispatchers.Default) { PhotoRules.suggest(all, source.first, source.last, zone) }
            }
            for ((from, to) in PhotoRules.windows(source.first, source.last)) {
                val more = try {
                    app.photoLibrary.between(from.atStartOfDay(zone).toInstant(), to.atStartOfDay(zone).toInstant())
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

    fun toggle(address: String) {
        chosen = if (address in chosen) chosen - address else chosen + address
    }

    fun add(addresses: List<String>, onAdded: () -> Unit) {
        if (addresses.isEmpty() || adding) return
        adding = true
        viewModelScope.launch {
            failed = source.add(addresses)
            adding = false
            chosen = emptyList()
            if (failed == 0) onAdded()
        }
    }

    fun remove(photo: ShownPhoto, onRemoved: () -> Unit) {
        viewModelScope.launch {
            source.remove(photo)
            onRemoved()
        }
    }

    suspend fun load(photo: ShownPhoto, side: Int): Bitmap? = app.photos.load(photo, side)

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

/** La copie de l'app, ou l'original si la photo n'est que choisie. */
suspend fun PhotoStore.load(photo: ShownPhoto, side: Int): Bitmap? =
    if (photo.stored != null) load(photo.key, side) else loadOriginal(photo.key, side)
