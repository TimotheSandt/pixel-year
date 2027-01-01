package fr.timothesandt.pixelyear.ui.map

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.util.DisplayMetrics
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.gson.JsonObject
import fr.timothesandt.pixelyear.domain.MapRules
import fr.timothesandt.pixelyear.domain.MapView
import fr.timothesandt.pixelyear.domain.Place
import fr.timothesandt.pixelyear.domain.PointSize
import fr.timothesandt.pixelyear.domain.Town
import fr.timothesandt.pixelyear.place.Region
import java.util.Locale
import kotlin.math.roundToInt
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView as NativeMapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/** La vraie carte, dessinée par MapLibre à partir de fichiers du téléphone. */
object MapLibreSurface : MapSurface {
    @Composable
    override fun Show(camera: MapCamera, markers: List<Marker>, towns: List<Town>, regions: List<Region>, onTap: (String?) -> Unit, onHold: ((Place) -> Unit)?, modifier: Modifier) {
        val context = LocalContext.current
        val dark = isSystemInDarkTheme()
        val view = remember { create(context, camera.view, seaColor(dark)) }
        FollowLifecycle(view)
        var map by remember { mutableStateOf<MapLibreMap?>(null) }
        var style by remember { mutableStateOf<Style?>(null) }
        // Tant qu'un déplacement demandé n'est pas parti, la position de la vue est encore l'ancienne.
        val followed = remember { intArrayOf(camera.moves) }
        val tapped by rememberUpdatedState(onTap)
        val held by rememberUpdatedState(onHold)
        // Au-delà, les noms se cacheraient les uns les autres.
        val textScale = LocalDensity.current.fontScale.toDouble().coerceIn(1.0, MapRules.MOST_SIZE)
        val reach = with(LocalDensity.current) { PointSize.TOUCH.dp.toPx() / 2 }
        DisposableEffect(view) {
            var gone = false
            view.getMapAsync { ready ->
                if (gone) return@getMapAsync
                ready.addOnCameraMoveStartedListener { camera.moving = true }
                ready.addOnCameraIdleListener {
                    camera.moving = false
                    if (followed[0] == camera.moves) ready.cameraPosition.toView()?.let(camera::onMoved)
                }
                ready.addOnMapClickListener { at ->
                    val point = ready.projection.toScreenLocation(at)
                    val around = RectF(point.x - reach, point.y - reach, point.x + reach, point.y + reach)
                    val nearest = ready.queryRenderedFeatures(around, POINTS).minByOrNull { feature ->
                        val center = feature.geometry() as Point
                        val drawn = ready.projection.toScreenLocation(LatLng(center.latitude(), center.longitude()))
                        (drawn.x - point.x) * (drawn.x - point.x) + (drawn.y - point.y) * (drawn.y - point.y)
                    }
                    tapped(nearest?.getStringProperty(KEY))
                    true
                }
                ready.addOnMapLongClickListener { at ->
                    val use = held ?: return@addOnMapLongClickListener false
                    at.wrap().let { use(Place(it.latitude, it.longitude)) }
                    true
                }
                map = ready
            }
            onDispose {
                gone = true
                camera.moving = false
            }
        }
        LaunchedEffect(map, dark, regions, textScale) {
            style = null
            map?.setStyle(Style.Builder().fromJson(mapStyle(dark, regions, textScale))) { style = it }
        }
        LaunchedEffect(style, markers) {
            val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
            markers.distinctBy { it.icon }.forEach { if (ready.getImage(it.icon) == null) ready.addImage(it.icon, draw(it, context.resources.displayMetrics)) }
            ready.source(MARKERS)?.setGeoJson(markers.toFeatures())
        }
        LaunchedEffect(style, towns) { style?.source(TOWNS)?.setGeoJson(towns.toTownFeatures()) }
        LaunchedEffect(map, camera.moves) {
            val ready = map
            // La première position est déjà dans les options de la vue.
            if (ready != null && followed[0] != camera.moves) {
                followed[0] = camera.moves
                ready.animateCamera(CameraUpdateFactory.newLatLngZoom(camera.view.center.toLatLng(), camera.view.zoom), MOVE)
            }
        }
        AndroidView({ view }, modifier)
    }

    private fun create(context: Context, start: MapView, sea: Int): NativeMapView {
        MapLibre.getInstance(context)
        // L'app n'a aucune permission de réseau : sans ceci, la bibliothèque demande l'état du réseau et s'arrête net.
        MapLibre.setConnected(false)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .camera(CameraPosition.Builder().target(start.center.toLatLng()).zoom(start.zoom).build())
            // Une vue comme les autres, qui suit les transitions et passe bien sous les panneaux.
            .textureMode(true)
            // En attendant le fond : sinon un écran beige, même en sombre.
            .foregroundLoadColor(sea)
            .logoEnabled(false)
            // Ses liens vers Internet sont remplacés par les mentions de l'écran.
            .attributionEnabled(false)
            .compassEnabled(false)
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
            .maxZoomPreference(MOST_ZOOM)
        return NativeMapView(context, options).apply {
            onCreate(null)
            // Illisible au lecteur d'écran : la liste dit la même chose.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            // La sienne est en anglais.
            contentDescription = null
        }
    }

    /** Fait vivre la vue avec l'écran, et la détruit avec lui. Sans cela, elle garderait sa mémoire et ses fils. */
    @Composable
    private fun FollowLifecycle(view: NativeMapView) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(view, lifecycle) {
            var (started, resumed) = false to false
            fun pause() {
                if (resumed) view.onPause()
                resumed = false
            }
            fun stop() {
                pause()
                if (started) view.onStop()
                started = false
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> if (!started) {
                        view.onStart()
                        started = true
                    }
                    Lifecycle.Event.ON_RESUME -> if (!resumed) {
                        view.onResume()
                        resumed = true
                    }
                    Lifecycle.Event.ON_PAUSE -> pause()
                    Lifecycle.Event.ON_STOP -> stop()
                    else -> Unit
                }
            }
            val memory = object : ComponentCallbacks2 {
                override fun onConfigurationChanged(newConfig: Configuration) = Unit

                @Deprecated("Remplacé par onTrimMemory", ReplaceWith("onTrimMemory(level)"))
                override fun onLowMemory() = view.onLowMemory()
                override fun onTrimMemory(level: Int) {
                    if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) view.onLowMemory()
                }
            }
            lifecycle.addObserver(observer)
            view.context.registerComponentCallbacks(memory)
            onDispose {
                lifecycle.removeObserver(observer)
                view.context.unregisterComponentCallbacks(memory)
                stop()
                view.onDestroy()
            }
        }
    }

    private fun Style.source(id: String): GeoJsonSource? = if (isFullyLoaded) getSourceAs(id) else null
    private fun Place.toLatLng() = LatLng(latitude, longitude)
    private fun CameraPosition.toView(): MapView? = target?.wrap()?.let { MapView(Place(it.latitude, it.longitude), zoom) }

    private fun List<Marker>.toFeatures() = FeatureCollection.fromFeatures(
        map { marker ->
            val properties = JsonObject().apply {
                addProperty(KEY, marker.key)
                addProperty("days", marker.days)
                addProperty("icon", marker.icon)
                if (marker.name.isNotEmpty()) addProperty("name", marker.name)
                addProperty("score", marker.score)
                addProperty("side", marker.side)
            }
            Feature.fromGeometry(Point.fromLngLat(marker.place.longitude, marker.place.latitude), properties)
        },
    )

    private fun List<Town>.toTownFeatures() = FeatureCollection.fromFeatures(
        map { town ->
            val properties = JsonObject().apply {
                addProperty("name", town.name)
                addProperty("people", town.people)
            }
            Feature.fromGeometry(Point.fromLngLat(town.place.longitude, town.place.latitude), properties)
        },
    )

    private val Marker.icon: String get() = "%08x-%08x-%.1f-%b".format(Locale.ROOT, color, edge, side, open)

    /** Un pixel de l'année, avec son bord, plus épais si l'endroit est ouvert. */
    private fun draw(marker: Marker, screen: DisplayMetrics): Bitmap {
        val edge = (if (marker.open) PointSize.EDGE * 2 else PointSize.EDGE) * screen.density
        val side = marker.side * screen.density
        val whole = (side + 2 * edge).roundToInt()
        return createBitmap(whole, whole).applyCanvas {
            val corner = (side * CORNER).toFloat()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = marker.edge
            drawRoundRect(0f, 0f, whole.toFloat(), whole.toFloat(), corner + edge.toFloat(), corner + edge.toFloat(), paint)
            paint.color = marker.color
            drawRoundRect(edge.toFloat(), edge.toFloat(), (edge + side).toFloat(), (edge + side).toFloat(), corner, corner, paint)
        }.apply { density = screen.densityDpi }
    }

    /** Arrondi des coins, en part du côté : celui des pixels de l'année. */
    private const val CORNER = 0.25
    private const val KEY = "key"
    private const val MOVE = 500
    private const val MOST_ZOOM = 18.0
}
