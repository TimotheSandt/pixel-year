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
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.Place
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
 * Un point à dessiner. Couleurs en ARGB. [count] : ses journées, vide s'il n'y en a pas plus d'une. [score] : sa note ou
 * sa moyenne, écrite à côté d'assez près ; vide si rien n'est noté. [radius] en dp, sans le contour.
 */
data class Marker(val key: String, val place: Place, val count: String, val score: String, val radius: Double, val color: Int, val ink: Int, val edge: Int, val open: Boolean)

/** La carte elle-même. Tout le reste des écrans ne connaît qu'elle, et marche sans code natif. */
interface MapSurface {
    /** [onTap] reçoit la clé du point touché, ou nul à côté. [onHold] : le lieu d'un appui long, s'il sert. */
    @Composable
    fun Show(camera: MapCamera, markers: List<Marker>, towns: List<Town>, regions: List<Region>, onTap: (String?) -> Unit, onHold: ((Place) -> Unit)?, modifier: Modifier)
}
