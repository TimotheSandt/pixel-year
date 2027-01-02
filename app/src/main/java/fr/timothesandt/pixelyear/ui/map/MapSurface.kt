package fr.timothesandt.pixelyear.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.Side
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.place.Region

/** Ce que la carte regarde. Gardé quand l'écran tourne, se ferme ou passe dessous : la vue native, elle, est détruite. */
@Stable
class MapCamera(initial: MapView, placed: Boolean = false) {
    var view by mutableStateOf(initial)
        private set

    /** Change à chaque déplacement demandé par l'app, pour que la carte le suive. */
    var moves by mutableIntStateOf(0)
        private set

    /** A-t-on déjà choisi quoi regarder ? */
    var placed by mutableStateOf(placed)
        private set

    /** La carte glisse encore : ce qu'elle montre n'est pas [view]. */
    var moving by mutableStateOf(false)

    fun move(to: MapView) {
        view = to
        placed = true
        moves++
    }

    /** La personne a déplacé la carte. */
    fun onMoved(to: MapView) {
        view = to
        placed = true
    }

    companion object {
        val Saver: Saver<MapCamera, Any> = listSaver(
            save = { listOf(it.view.center.latitude, it.view.center.longitude, it.view.zoom, if (it.placed) 1.0 else 0.0) },
            restore = { (latitude, longitude, zoom, placed) -> MapCamera(MapView(Place(latitude, longitude), zoom), placed > 0) },
        )
    }
}

@Composable
fun rememberMapCamera(initial: MapView): MapCamera = rememberSaveable(saver = MapCamera.Saver) { MapCamera(initial) }

/**
 * Un endroit à peindre : une tache de [usual] dp de rayon au zoom habituel, de la couleur de [score], neutre s'il n'y en a
 * pas. [name] s'écrit du côté [side] ; nul, il n'y a pas la place.
 */
data class MapSpot(val key: String, val place: Place, val days: Int, val name: String, val side: Side?, val score: Int?, val usual: Double, val open: Boolean)

/** Une image à [right] et [down] dp d'un lieu, comptés jusqu'à son centre. */
data class MapImage(val image: ImageBitmap, val right: Double, val down: Double)

/** Une étiquette déjà dessinée et la pointe qui la relie à [place]. Attachées au sol, elles suivent la carte sans glisser. */
data class MapQuote(val key: String, val place: Place, val label: MapImage, val pointer: MapImage)

/** Ce que la carte montre par-dessus son fond. [held] : un lieu désigné d'un appui long ou par la recherche. */
data class MapPicture(val spots: List<MapSpot> = emptyList(), val quotes: List<MapQuote> = emptyList(), val held: Place? = null)

/** Ce que la personne fait de la carte. [onSpot] reçoit la clé de la tache touchée, ou nul à côté. [onHold] : un appui long. */
class MapTouch(val onSpot: (String?) -> Unit = {}, val onQuote: (String) -> Unit = {}, val onHold: (Place) -> Unit = {})

/** La carte elle-même. Tout le reste des écrans ne connaît qu'elle, et marche sans code natif. */
interface MapSurface {
    @Composable
    fun Show(camera: MapCamera, picture: MapPicture, towns: List<Town>, regions: List<Region>, touch: MapTouch, modifier: Modifier)
}
