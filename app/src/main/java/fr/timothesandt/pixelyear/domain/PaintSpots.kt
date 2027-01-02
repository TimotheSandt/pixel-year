package fr.timothesandt.pixelyear.domain

import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Une tache à peindre, à [x] et [y] dp du coin de l'image. [usual] : son rayon vu d'une région, qui règle ses détails, et
 * [radius] celui d'ici. [seed] fixe sa forme : toujours la même pour un endroit, à tous les zooms. [weight] : ce que sa
 * couleur pèse dans un mélange. Deux taches ne se mélangent que dans le même [group] ; sinon la carte se voit entre elles.
 */
class PaintSpot(val x: Double, val y: Double, val usual: Double, val radius: Double, val score: Int?, val seed: Int, val weight: Double = 1.0, val group: Int = 0)

/**
 * Les endroits en taches de peinture : plus il y a de jours, plus c'est grand, et deux taches voisines se mélangent. Tout
 * le dessin se règle par les constantes d'ici. Calcul pur, à faire hors du fil de l'interface.
 */
object PaintSpots {
    // Taille, en dp.
    private const val MOST_RADIUS = 44.0
    private const val ONE_DAY = 10.5
    private const val GROWTH = 0.27

    // Un souvenir mémorable prend plus de place : beaucoup pour une petite tache, un peu pour une grande.
    private const val LEAST_BONUS = 1.15
    private const val MORE_BONUS = 0.45

    /** Le zoom où l'on voit une région, et où les rayons sont ceux d'ici. */
    const val USUAL_ZOOM = 5.6

    // De plus près, les taches grandissent, mais moins vite que les distances : elles se séparent donc quand même.
    private const val ZOOM_GROWTH = 0.42
    private const val MOST_GROWTH = 1.7
    private const val MOST_NEAR = 56.0

    // De plus loin, tout se rapproche d'une même taille, petite : la plus petite reste visible, les autres se tassent.
    private const val FAR_FROM = 1.74
    private const val FAR_ZOOMS = 4.04
    private const val FAR_RADIUS = 10.0
    private const val FAR_SPREAD = 0.25

    // Qui se mélange : ce qui est vraiment proche, en mètres, ou ce qu'on ne distinguerait pas à l'écran, en dp.
    private const val SAME_AREA = 28_000.0
    private const val SAME_SPOT = 9.0
    private const val WEIGHT_GROWTH = 0.6

    // Le trou entre deux taches qui ne se mélangent pas, en dp de chaque côté, et à partir de quand le voisin compte.
    private const val GAP = 4.5
    private const val FAR_GAP = 3.0
    private const val NEIGHBOUR_FROM = 0.30f
    private const val NEIGHBOUR_FULL = 0.38f
    private const val ROUNDED = 3.0f

    /** Ce que le doigt touche au moins, même autour d'une petite tache, en dp. */
    const val TOUCH = 48.0

    // Champ d'une tache, et où il s'arrête.
    private const val FALL = 0.75
    private const val FAR = 2.1

    /** Jusqu'où une tache peint, en part de son rayon. */
    const val REACH = FAR
    private const val EDGE_OUT = 0.46f
    private const val EDGE_IN = 0.53f

    // Contour irrégulier : deux bruits, leur taille en part du rayon, pour que la forme ne change pas quand la tache
    // grandit, et leur force. Une petite tache ondule moins.
    private const val WIDE = 0.95
    private const val FINE = 0.38
    private const val WIDE_FORCE = 0.27
    private const val FINE_FORCE = 0.13
    private const val FULL_FORCE_RADIUS = 24.0

    // Couleur.
    private const val COLOR_SPREAD = 1.1
    private const val OPACITY = 0.93f
    private const val EDGE_DARKER = 0.17f
    private const val EDGE_WIDTH = 0.2f
    private const val BLUR = 0.045f

    /** Assez loin, en dp, pour qu'un voisin trop faible ne retire rien. */
    private const val FREE = 30f
    private const val GRAIN = 0.035f
    private const val NEUTRAL = 0xFF9A93A8.toInt()

    // Ombre.
    private const val SHADOW_DOWN = 1.6
    private const val SHADOW_FROM = 0.28f
    private const val SHADOW = 0.3f

    // Éclaboussures.
    private const val DROPS = 1
    private const val RADIUS_PER_DROP = 5.5
    private const val MOST_DROPS = 9
    private const val SMALLEST_DROP = 1.1
    private const val LARGEST_DROP = 2.8

    /** Rayon d'une tache vue d'une région, en dp. */
    fun radius(days: Int, memorable: Boolean): Double {
        // Au-delà du plus grand rayon, le bonus ne baisse plus : sinon plus de jours ferait une tache plus petite.
        val count = min(max(days, 1).toDouble(), (MOST_RADIUS / ONE_DAY).pow(1 / GROWTH))
        return ONE_DAY * count.pow(GROWTH) * if (memorable) LEAST_BONUS + MORE_BONUS / sqrt(count) else 1.0
    }

    /** Ce que pèse la couleur d'un endroit de [days] jours : un jour isolé ne change pas celle de toute une ville. */
    fun weight(days: Int): Double = max(days, 1).toDouble().pow(WEIGHT_GROWTH)

    /** À quel point [zoom] est loin : 0 tout près, 1 quand on voit un continent. */
    private fun far(zoom: Double): Double = ((FAR_FROM - (zoom - USUAL_ZOOM)) / FAR_ZOOMS).coerceIn(0.0, 1.0)

    /** Le rayon au [zoom] d'une tache qui en a un de [usual] dp vue d'une région. Sans saut, et sans jamais changer l'ordre des tailles. */
    fun radiusAt(usual: Double, zoom: Double): Double {
        val near = min(MOST_NEAR, usual * min(MOST_GROWTH, 2.0.pow(ZOOM_GROWTH * max(0.0, zoom - USUAL_ZOOM))))
        val far = far(zoom)
        return near * (1 - far) + far * (FAR_RADIUS + FAR_SPREAD * (usual - ONE_DAY))
    }

    /** Demi-largeur du trou entre deux taches, en dp. */
    fun gapAt(zoom: Double): Double = GAP + (FAR_GAP - GAP) * far(zoom)

    /** Des zooms entre lesquels [radiusAt] est presque une droite : de quoi la redire à la carte. */
    val zoomSteps: List<Double> = listOf(FAR_FROM - FAR_ZOOMS, -1.5, -0.75, 0.0, 0.45, 0.9, 1.35, FAR_FROM, log2(MOST_GROWTH) / ZOOM_GROWTH).map { USUAL_ZOOM + it }

    /**
     * Le groupe de chacun de ces endroits, au [zoom] : deux quelconques d'un même groupe sont vraiment proches, sans chaîne
     * d'un voisin à l'autre. [places] : chaque endroit et ses jours. Le même partage quel que soit leur ordre.
     */
    fun groups(places: List<Pair<Place, Int>>, zoom: Double): IntArray {
        val onScreen = SAME_SPOT * EQUATOR / MapRules.worldSize(zoom)
        val members = mutableListOf<MutableList<Place>>()
        val groups = IntArray(places.size)
        val order = places.indices.sortedWith(compareBy({ -places[it].second }, { places[it].first.latitude }, { places[it].first.longitude }))
        for (i in order) {
            val place = places[i].first
            val limit = max(SAME_AREA, onScreen * cos(Math.toRadians(place.latitude)))
            // Un degré de latitude suffit à écarter presque tout sans calculer.
            val degrees = limit / METRES_PER_DEGREE
            var best = -1
            var nearest = Double.MAX_VALUE
            members.forEachIndexed { group, inside ->
                if (abs(inside[0].latitude - place.latitude) > degrees) return@forEachIndexed
                val away = PlaceRules.distance(inside[0], place)
                if (away < nearest && inside.all { PlaceRules.distance(it, place) <= limit }) {
                    best = group
                    nearest = away
                }
            }
            if (best < 0) {
                best = members.size
                members += mutableListOf<Place>()
            }
            members[best] += place
            groups[i] = best
        }
        return groups
    }

    private const val EQUATOR = 40_075_017.0
    private const val METRES_PER_DEGREE = 111_000.0

    /** Entre ces parts du rayon, le contour ondule ; il y vient et s'y perd sur [SOFT]. */
    private const val CORE = 0.45
    private const val RIM = 1.75
    private const val SOFT = 0.25

    /** Lignes d'une bande. */
    private const val STRIP = 96

    // Calculés une fois, selon le carré de la distance. Les couleurs s'éteignent tout à fait au bord, sans marche visible.
    private const val TABLE = 2048
    private val falls = FloatArray(TABLE) { exp(-FALL * square(it)).toFloat() }
    private val spreads = FloatArray(TABLE) { (exp(-FALL * square(it) / (COLOR_SPREAD * COLOR_SPREAD)) * (1 - square(it) / (FAR * FAR))).toFloat() }

    /** Côté d'une forme gardée, en cases, et combien on en garde : 13 Mo au plus. */
    private const val SHAPE = 128
    private const val MOST_SHAPES = 400
    private const val FORCES = 4

    private fun square(entry: Int): Double = (entry + 0.5) / TABLE * FAR * FAR

    private val colors = IntArray(101) { MoodGradient.colorOf(it) }

    /** Ce qu'un groupe peint, dans sa partie d'une bande. */
    private class Field(size: Int) {
        val cubes = FloatArray(size)
        val weights = FloatArray(size)
        val scores = FloatArray(size)
        val unknown = FloatArray(size)

        /** Rayon des taches d'ici, pondéré comme les couleurs, et le poids qui va avec. */
        val radii = FloatArray(size)
        val shares = FloatArray(size)
    }

    private class Area(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left + 1
        val isEmpty get() = right < left || bottom < top
    }

    /** Une bande de l'image, de [top] à [bottom] exclu : en chaque point le groupe le plus fort, et la force du suivant. */
    private class Sheet(val width: Int, val top: Int, val bottom: Int) {
        private val height = bottom - top
        val cubes = FloatArray(width * height)
        val radii = FloatArray(width * height)
        val next = FloatArray(width * height)
        val nextRadii = FloatArray(width * height)
        val scores = FloatArray(width * height)
        val grey = FloatArray(width * height)
    }

    /**
     * La forme d'une tache, calculée une fois pour toutes ses tailles : dans chaque case, où lire [falls] et [spreads].
     * C'est ce qui rend le zoom fluide : le bruit ne se recalcule pas.
     */
    private class Shape(val entries: ShortArray)

    private val shapes = object : LinkedHashMap<Int, Shape>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Int, Shape>) = size > MOST_SHAPES
    }

    private fun shapeOf(seed: Int, radius: Double): Shape {
        // La force dépend de la taille, par paliers pour ne pas recalculer à chaque image.
        val force = (min(1.0, radius / FULL_FORCE_RADIUS) * FORCES).roundToInt()
        val key = seed * 31 + force
        synchronized(shapes) { shapes[key] }?.let { return it }
        val entries = ShortArray(SHAPE * SHAPE)
        for (row in 0 until SHAPE) for (column in 0 until SHAPE) {
            val x = ((column + 0.5) / SHAPE * 2 - 1) * FAR
            val y = ((row + 0.5) / SHAPE * 2 - 1) * FAR
            val even = sqrt(x * x + y * y)
            // Le contour seul ondule : ni le cœur ni les lointains ne se voient changer.
            val bend = if (seed == 0 || even < CORE || even > RIM) 0.0 else {
                val near = min(1.0, min(even - CORE, RIM - even) / SOFT)
                near * force / FORCES * (WIDE_FORCE * noise(x / WIDE, y / WIDE, seed) + FINE_FORCE * noise(x / FINE, y / FINE, seed + 1))
            }
            val part = even * (1 + bend)
            entries[row * SHAPE + column] = min(TABLE - 1.0, part * part / (FAR * FAR) * TABLE).toInt().toShort()
        }
        return Shape(entries).also { synchronized(shapes) { shapes[key] = it } }
    }

    /**
     * L'image en ARGB, couleurs non multipliées par leur opacité. [scale] : ses pixels par dp. [gap] : demi-largeur du trou
     * entre deux groupes, en dp. [originX] et [originY] : sa place dans le monde en pixels, pour que le grain ne glisse pas
     * quand la carte bouge.
     */
    fun paint(spots: List<PaintSpot>, width: Int, height: Int, scale: Double, gap: Double = GAP, originX: Int = 0, originY: Int = 0): IntArray {
        // Une même image quel que soit l'ordre des lieux.
        val groups = spots.groupBy { it.group }.values.map { group -> group.sortedWith(compareBy({ it.x }, { it.y }, { it.seed })) }.sortedWith(compareBy({ it.first().x }, { it.first().y }))
            .map { group -> group.flatMap { blobs(it, spots, scale) } }
        val down = (SHADOW_DOWN * scale).roundToInt()
        val pixels = IntArray(width * height)
        // Par bandes : plusieurs à la fois, et la mémoire reste petite. L'ombre vient d'un peu plus haut que chaque bande.
        val strips = (height + STRIP - 1) / STRIP
        IntStream.range(0, strips).parallel().forEach { strip ->
            val first = strip * STRIP
            val sheet = Sheet(width, max(0, first - down), min(height, first + STRIP))
            groups.forEach { group -> areaOf(group, sheet)?.let { area ->
                val field = Field(area.width * (area.bottom - area.top + 1))
                group.forEach { add(field, area, it) }
                lay(field, area, sheet)
            } }
            color(sheet, first, down, gap.toFloat(), originX, originY, pixels)
        }
        return pixels
    }

    /** Une tache ou une de ses gouttes, en pixels de l'image, sauf [size], son rayon en dp. */
    private class Blob(val x: Double, val y: Double, val radius: Double, val shape: Shape, val score: Int?, val mass: Float, val size: Float)

    private fun blobs(spot: PaintSpot, all: List<PaintSpot>, scale: Double): List<Blob> = buildList {
        fun put(x: Double, y: Double, radius: Double, shape: Shape) = add(Blob(x * scale, y * scale, radius * scale, shape, spot.score, spot.weight.toFloat(), radius.toFloat()))
        put(spot.x, spot.y, spot.radius, shapeOf(spot.seed, spot.usual))
        val around = all.filter { it !== spot && hypot(it.x - spot.x, it.y - spot.y) < (it.radius + spot.radius) * 2 }
        // Une goutte tombée dans une autre tache y ferait un rond étranger.
        drops(spot) { x, y, small -> if (around.none { hypot(it.x - x, it.y - y) < it.radius * 1.3 + small }) put(x, y, small, shapeOf(0, small)) }
    }

    private fun areaOf(group: List<Blob>, sheet: Sheet): Area? = Area(
        max(0, floor(group.minOf { it.x - it.radius * FAR }).toInt()), max(sheet.top, floor(group.minOf { it.y - it.radius * FAR }).toInt()),
        min(sheet.width - 1, group.maxOf { it.x + it.radius * FAR }.toInt()), min(sheet.bottom - 1, group.maxOf { it.y + it.radius * FAR }.toInt()),
    ).takeUnless { it.isEmpty }

    /** Pose ce groupe sur la bande. */
    private fun lay(field: Field, area: Area, sheet: Sheet) {
        for (row in area.top..area.bottom) {
            var from = (row - area.top) * area.width
            var at = (row - sheet.top) * sheet.width + area.left
            repeat(area.width) {
                val own = field.cubes[from]
                if (own > 0) {
                    val radius = field.radii[from] / field.shares[from]
                    if (own > sheet.cubes[at]) {
                        sheet.next[at] = sheet.cubes[at]
                        sheet.nextRadii[at] = sheet.radii[at]
                        sheet.cubes[at] = own
                        sheet.radii[at] = radius
                        val known = field.weights[from]
                        sheet.scores[at] = if (known > 0) field.scores[from] / known else 0f
                        sheet.grey[at] = field.unknown[from] / (known + field.unknown[from]).coerceAtLeast(1e-9f)
                    } else if (own > sheet.next[at]) {
                        sheet.next[at] = own
                        sheet.nextRadii[at] = radius
                    }
                }
                from++
                at++
            }
        }
    }

    private inline fun drops(spot: PaintSpot, draw: (Double, Double, Double) -> Unit) {
        val size = sqrt(spot.usual / ONE_DAY) * spot.radius / spot.usual
        for (i in 0 until (DROPS + (spot.usual / RADIUS_PER_DROP).toInt()).coerceAtMost(MOST_DROPS)) {
            val angle = 2 * PI * random(spot.seed, i, 1)
            val away = spot.radius * (1.3 + 0.42 * random(spot.seed, i, 2))
            val small = size * (SMALLEST_DROP + (LARGEST_DROP - SMALLEST_DROP) * random(spot.seed, i, 3).let { it * it })
            draw(spot.x + away * cos(angle), spot.y + away * sin(angle), small)
        }
    }

    private fun add(field: Field, area: Area, blob: Blob) {
        val far = blob.radius * FAR
        val (left, right) = max(area.left, floor(blob.x - far).toInt()) to min(area.right, (blob.x + far).toInt())
        val (top, bottom) = max(area.top, floor(blob.y - far).toInt()) to min(area.bottom, (blob.y + far).toInt())
        val step = (SHAPE / (2 * far)).toFloat()
        val value = (blob.score ?: 0).toFloat()
        // La forme est plus grossière que l'image : sans ce fondu entre ses cases, le bord serait en escalier.
        val line = FloatArray(SHAPE)
        for (row in top..bottom) {
            val high = ((row + 0.5 - blob.y + far) * step - 0.5).toFloat().coerceIn(0f, SHAPE - 1.001f)
            val upper = high.toInt()
            val lower = high - upper
            val from = upper * SHAPE
            for (i in 0 until SHAPE) line[i] = blob.shape.entries[from + i] * (1 - lower) + blob.shape.entries[from + SHAPE + i] * lower
            var place = ((left + 0.5 - blob.x + far) * step - 0.5).toFloat()
            var at = (row - area.top) * area.width + left - area.left
            for (column in left..right) {
                val cell = place.coerceIn(0f, SHAPE - 1.001f)
                val before = cell.toInt()
                val entry = (line[before] + (line[before + 1] - line[before]) * (cell - before)).toInt()
                place += step
                if (entry < TABLE - 1) {
                    val fall = falls[entry]
                    val cube = fall * fall * fall
                    val weight = spreads[entry] * blob.mass
                    field.cubes[at] += cube
                    // Le rayon qui compte est celui de la tache la plus forte ici.
                    field.radii[at] += cube * blob.size
                    field.shares[at] += cube
                    if (blob.score == null) field.unknown[at] += weight else {
                        field.weights[at] += weight
                        field.scores[at] += weight * value
                    }
                }
                at++
            }
        }
    }

    /** La distance au centre, en part du rayon, que dit un champ. */
    private fun partOf(cube: Float): Float = if (cube >= 1) 0f else sqrt(-ln(cube) / (3 * FALL.toFloat()))

    private val edgePart = sqrt(-ln((EDGE_OUT + EDGE_IN) / 2) / FALL.toFloat())

    /** Colore les lignes de la bande à partir de [first], dans l'image entière [pixels]. */
    private fun color(sheet: Sheet, first: Int, down: Int, gap: Float, originX: Int, originY: Int, pixels: IntArray) {
        val width = sheet.width
        for (row in first until sheet.bottom) for (column in 0 until width) {
            val at = (row - sheet.top) * width + column
            val above = if (row >= down) sheet.cubes[at - down * width] else 0f
            val own = sheet.cubes[at]
            if (own < LEAST && above < LEAST) continue
            var inside = -100f
            var open = 0f
            val radius = sheet.radii[at]
            if (own >= LEAST) {
                val part = partOf(own)
                inside = (edgePart - part) * radius
                val other = sheet.next[at]
                if (other > LEAST) {
                    val strength = step(NEIGHBOUR_FROM, NEIGHBOUR_FULL, cbrt(other))
                    if (strength > 0) {
                        // Ce qui reste jusqu'à la frontière, où les deux champs se valent, moins la moitié du trou.
                        val border = (partOf(other) - part) / (1 / radius + 1 / sheet.nextRadii[at]) - gap
                        open = if (border < 0) strength else 0f
                        inside = soft(inside, border + FREE * (1 - strength))
                    }
                }
            }
            val blur = BLUR * radius + 0.3f
            val paint = step(-blur, blur, inside) * OPACITY
            val shadow = step(SHADOW_FROM, EDGE_IN, cbrt(above)) * SHADOW * (1 - paint) * (1 - open)
            val alpha = paint + shadow
            if (alpha <= 0.004f) continue
            var red = 0f
            var green = 0f
            var blue = 0f
            if (paint > 0) {
                val grey = sheet.grey[at]
                val mood = if (grey < 1) between(sheet.scores[at]) else NEUTRAL
                val light = (1 - EDGE_DARKER * (1 - step(0f, EDGE_WIDTH * radius, inside))) * (1 + GRAIN * (2 * random(originX + column, originY + row, 7).toFloat() - 1))
                fun channel(shift: Int) = ((mood shr shift and 0xFF) * (1 - grey) + (NEUTRAL shr shift and 0xFF) * grey) * light * paint / alpha
                red = channel(16)
                green = channel(8)
                blue = channel(0)
            }
            fun byte(part: Float) = (part + 0.5f).toInt().coerceIn(0, 255)
            pixels[row * width + column] = byte(alpha * 255) shl 24 or (byte(red) shl 16) or (byte(green) shl 8) or byte(blue)
        }
    }

    /** La plus petite des deux distances, arrondie là où elles se valent : c'est ce qui arrondit les coins du trou. */
    private fun soft(a: Float, b: Float): Float {
        val mix = max(ROUNDED - abs(a - b), 0f) / ROUNDED
        return min(a, b) - mix * mix * ROUNDED / 4
    }

    /** Une moyenne de notes, et non de couleurs : entre le rouge et le vert il y a du jaune, pas du marron. */
    private fun between(score: Float): Int {
        val low = score.toInt().coerceIn(0, 99)
        val part = score - low
        fun channel(shift: Int): Int {
            val from = colors[low] shr shift and 0xFF
            return (from + ((colors[low + 1] shr shift and 0xFF) - from) * part + 0.5f).toInt() shl shift
        }
        return channel(16) or channel(8) or channel(0)
    }

    private fun step(from: Float, to: Float, value: Float): Float {
        val part = ((value - from) / (to - from)).coerceIn(0f, 1f)
        return part * part * (3 - 2 * part)
    }

    /** Un bruit doux, entre -1 et 1. */
    private fun noise(x: Double, y: Double, seed: Int): Double {
        val left = floor(x).toInt()
        val top = floor(y).toInt()
        val right = (x - left).let { it * it * (3 - 2 * it) }
        val down = (y - top).let { it * it * (3 - 2 * it) }
        val above = random(left, top, seed) * (1 - right) + random(left + 1, top, seed) * right
        val below = random(left, top + 1, seed) * (1 - right) + random(left + 1, top + 1, seed) * right
        return 2 * (above * (1 - down) + below * down) - 1
    }

    /** Toujours le même nombre, entre 0 et 1, pour les mêmes entiers. */
    private fun random(a: Int, b: Int, c: Int): Double {
        var hash = a * 374_761_393 + b * 668_265_263 + c * 1_274_126_177
        hash = (hash xor (hash ushr 13)) * 1_103_515_245
        return ((hash xor (hash ushr 16)) and 0x7FFFFFFF) / 2147483648.0
    }

    /** En dessous, même l'ombre est invisible. */
    private const val LEAST = 0.02f

    /** Le rang de la tache touchée : la plus proche dont le centre est à moins de [TOUCH] / 2, ou qui couvre le doigt. */
    fun touched(spots: List<PaintSpot>, x: Double, y: Double): Int? = spots.indices.map { it to hypot(spots[it].x - x, spots[it].y - y) }
        .filter { (i, away) -> away <= max(TOUCH / 2, spots[i].radius) }.minByOrNull { (i, away) -> away / spots[i].radius }?.first
}
