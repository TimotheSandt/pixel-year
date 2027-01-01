package fr.timothesandt.pixelyear.domain

import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Une tache à peindre, à [x] et [y] dp du coin de l'image. [usual] : son rayon vu d'une région, qui règle
 * ses détails, et [radius] celui d'ici. [seed] fixe sa forme : toujours la même pour un endroit, à tous les zooms.
 */
class PaintSpot(val x: Double, val y: Double, val usual: Double, val radius: Double, val score: Int?, val seed: Int)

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

    // De plus loin, tout se rapproche d'une même taille, pour que la plus petite reste visible.
    private const val FAR_ZOOMS = 2.3
    private const val FAR_RADIUS = 14.0
    private const val FAR_SPREAD = 0.42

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
    private const val EDGE_WIDTH = 0.16f
    private const val GRAIN = 0.035f
    private const val NEUTRAL = 0xFF9A93A8.toInt()

    // Ombre.
    private const val SHADOW_DOWN = 1.6
    private const val SHADOW_FROM = 0.28f
    private const val SHADOW = 0.3f

    // Éclaboussures.
    private const val DROPS = 3
    private const val RADIUS_PER_DROP = 4.5
    private const val MOST_DROPS = 12
    private const val SMALLEST_DROP = 1.1
    private const val LARGEST_DROP = 2.8

    /** Rayon d'une tache au zoom habituel, en dp. */
    fun radius(days: Int, memorable: Boolean): Double {
        val count = max(days, 1).toDouble()
        return min(MOST_RADIUS, ONE_DAY * count.pow(GROWTH)) * if (memorable) LEAST_BONUS + MORE_BONUS / sqrt(count) else 1.0
    }

    /** Le rayon au [zoom] d'une tache qui en a un de [usual] dp vue d'une région. Sans saut, et sans jamais changer l'ordre des tailles. */
    fun radiusAt(usual: Double, zoom: Double): Double {
        val nearer = zoom - USUAL_ZOOM
        if (nearer >= 0) return min(max(MOST_NEAR, usual), usual * min(MOST_GROWTH, 2.0.pow(ZOOM_GROWTH * nearer)))
        val far = min(1.0, -nearer / FAR_ZOOMS)
        return usual * (1 - far) + far * (FAR_RADIUS + FAR_SPREAD * (usual - ONE_DAY))
    }

    /** Des zooms entre lesquels [radiusAt] est presque une droite : de quoi la redire à la carte. */
    val zoomSteps: List<Double> = listOf(-FAR_ZOOMS, 0.0, 0.5, 1.0, 1.5, log2(MOST_GROWTH) / ZOOM_GROWTH).map { USUAL_ZOOM + it }

    /** Entre ces parts du rayon, le contour ondule ; il y vient et s'y perd sur [SOFT]. */
    private const val CORE = 0.45
    private const val RIM = 1.75
    private const val SOFT = 0.25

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

    private class Field(val width: Int, val height: Int) {
        val cubes = FloatArray(width * height)
        val weights = FloatArray(width * height)
        val scores = FloatArray(width * height)
        val unknown = FloatArray(width * height)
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
     * L'image en ARGB, couleurs non multipliées par leur opacité. [scale] : ses pixels par dp. [originX] et [originY] : sa
     * place dans le monde en pixels, pour que le grain ne glisse pas quand la carte bouge.
     */
    fun paint(spots: List<PaintSpot>, width: Int, height: Int, scale: Double, originX: Int = 0, originY: Int = 0): IntArray {
        val field = Field(width, height)
        spots.forEach { spot ->
            add(field, spot.x * scale, spot.y * scale, spot.radius * scale, shapeOf(spot.seed, spot.usual), spot.score)
            val around = spots.filter { it !== spot && hypot(it.x - spot.x, it.y - spot.y) < (it.radius + spot.radius) * 2 }
            drops(spot) { x, y, small ->
                // Une goutte tombée dans une autre tache y ferait un rond étranger.
                if (around.none { hypot(it.x - x, it.y - y) < it.radius * 1.3 + small }) add(field, x * scale, y * scale, small * scale, shapeOf(0, small), spot.score)
            }
        }
        return color(field, (SHADOW_DOWN * scale).roundToInt(), originX, originY)
    }

    private inline fun drops(spot: PaintSpot, draw: (Double, Double, Double) -> Unit) {
        val size = sqrt(spot.usual / ONE_DAY) * spot.radius / spot.usual
        for (i in 0 until DROPS + (spot.usual / RADIUS_PER_DROP).toInt().coerceAtMost(MOST_DROPS)) {
            val angle = 2 * PI * random(spot.seed, i, 1)
            val away = spot.radius * (1.15 + 0.55 * random(spot.seed, i, 2))
            val small = size * (SMALLEST_DROP + (LARGEST_DROP - SMALLEST_DROP) * random(spot.seed, i, 3).let { it * it })
            draw(spot.x + away * cos(angle), spot.y + away * sin(angle), small)
        }
    }

    /** Tout en pixels. */
    private fun add(field: Field, x: Double, y: Double, radius: Double, shape: Shape, score: Int?) {
        val far = radius * FAR
        val (left, right) = max(0, floor(x - far).toInt()) to min(field.width - 1, (x + far).toInt())
        val (top, bottom) = max(0, floor(y - far).toInt()) to min(field.height - 1, (y + far).toInt())
        val step = (SHAPE / (2 * far)).toFloat()
        val value = (score ?: 0).toFloat()
        for (row in top..bottom) {
            val line = ((row + 0.5 - y + far) * step).toInt()
            if (line !in 0 until SHAPE) continue
            var place = ((left + 0.5 - x + far) * step).toFloat()
            var at = row * field.width + left
            for (column in left..right) {
                val cell = place.toInt()
                place += step
                if (cell in 0 until SHAPE) {
                    val entry = shape.entries[line * SHAPE + cell].toInt()
                    val fall = falls[entry]
                    val weight = spreads[entry]
                    field.cubes[at] += fall * fall * fall
                    if (score == null) field.unknown[at] += weight else {
                        field.weights[at] += weight
                        field.scores[at] += weight * value
                    }
                }
                at++
            }
        }
    }

    private fun color(field: Field, down: Int, originX: Int, originY: Int): IntArray {
        val (width, height) = field.width to field.height
        val pixels = IntArray(width * height)
        for (row in 0 until height) for (column in 0 until width) {
            val at = row * width + column
            val above = if (row >= down) field.cubes[at - down * width] else 0f
            val own = field.cubes[at]
            if (own < LEAST && above < LEAST) continue
            val value = cbrt(own)
            val paint = step(EDGE_OUT, EDGE_IN, value) * OPACITY
            val shadow = step(SHADOW_FROM, EDGE_IN, cbrt(above)) * SHADOW * (1 - paint)
            val alpha = paint + shadow
            if (alpha <= 0.004f) continue
            var red = 0f
            var green = 0f
            var blue = 0f
            if (paint > 0) {
                val known = field.weights[at]
                val mood = if (known > 0) between(field.scores[at] / known) else NEUTRAL
                val grey = field.unknown[at] / (known + field.unknown[at])
                val light = (1 - EDGE_DARKER * (1 - step(EDGE_IN, EDGE_IN + EDGE_WIDTH, value))) * (1 + GRAIN * (2 * random(originX + column, originY + row, 7).toFloat() - 1))
                fun channel(shift: Int) = ((mood shr shift and 0xFF) * (1 - grey) + (NEUTRAL shr shift and 0xFF) * grey) * light * paint / alpha
                red = channel(16)
                green = channel(8)
                blue = channel(0)
            }
            fun byte(part: Float) = (part + 0.5f).toInt().coerceIn(0, 255)
            pixels[at] = byte(alpha * 255) shl 24 or (byte(red) shl 16) or (byte(green) shl 8) or byte(blue)
        }
        return pixels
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
