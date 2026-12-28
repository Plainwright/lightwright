package app.plainwright.light.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** A place on the photo as it was taken, before any crop: 1 is its longer side, so a circle stays round. */
data class Spot(val x: Float, val y: Float)

/** One stroke of the brush, or of its eraser. */
data class Sweep(val spots: List<Spot>, val radius: Float, val erase: Boolean = false)

/** How a part of the photo is picked. */
enum class Pick { GRADIENT, CIRCLE, BRUSH }

/**
 * A part of the photo with sliders of its own. A gradient is full at [from] and fades out towards [to]. A circle lies around [from],
 * [wide] and [high] from its middle, turned by [angle] degrees. A brush is its [strokes]. [invert] picks everything else instead.
 */
data class Mask(
    val id: Int,
    val pick: Pick,
    val look: Look = Look(),
    val from: Spot = Spot(0.5f, 0.2f),
    val to: Spot = Spot(0.5f, 0.6f),
    val wide: Float = 0.25f,
    val high: Float = 0.25f,
    val angle: Float = 0f,
    val invert: Boolean = false,
    val strokes: List<Sweep> = emptyList(),
) {
    /** Whether it changes anything yet. */
    val idle: Boolean get() = look.untouched || pick == Pick.BRUSH && strokes.isEmpty() && !invert
}

/** The sliders a mask has. */
val LOCAL = listOf(Dial.EXPOSURE, Dial.CONTRAST, Dial.HIGHLIGHTS, Dial.SHADOWS, Dial.TEMPERATURE, Dial.TINT, Dial.SATURATION, Dial.CLARITY)

const val MOST_MASKS = 8

/** Straight-line maths between a cut picture's pixels and the photo's [Spot]s: x = a[0] + a[1] * px + a[2] * py, and y with the next three. */
class Way(private val a: FloatArray) {
    fun x(px: Float, py: Float) = a[0] + a[1] * px + a[2] * py

    fun y(px: Float, py: Float) = a[3] + a[4] * px + a[5] * py

    /** How much x and y change from one pixel to the next one on its right. */
    val stepX: Float get() = a[1]
    val stepY: Float get() = a[4]

    /** The same for a picture whose pixels are [by] times as large. */
    fun scaled(by: Float) = Way(floatArrayOf(a[0], a[1] * by, a[2] * by, a[3], a[4] * by, a[5] * by))

    /** The way back. */
    fun back(): Way {
        val d = a[1] * a[5] - a[2] * a[4]
        val b1 = a[5] / d
        val b2 = -a[2] / d
        val b4 = -a[4] / d
        val b5 = a[1] / d
        return Way(floatArrayOf(-(b1 * a[0] + b2 * a[3]), b1, b2, -(b4 * a[0] + b5 * a[3]), b4, b5))
    }
}

/** From the pixels of the picture that [this] cuts out of a [width] by [height] photo to the photo's spots. */
fun Shape.way(width: Int, height: Int): Way {
    val f = frame(width, height)
    val (left, top) = pixels(width, height)
    val angle = -(turns * 90 + tilt) * PI / 180
    val c = cos(angle)
    val s = sin(angle)
    val flip = if (mirrored) -1 else 1
    val long = max(width, height).toDouble()
    // Seen from the middle of the frame, turned back, mirrored back, and from the photo's corner again.
    val ox = left - f.width / 2
    val oy = top - f.height / 2
    return Way(
        doubleArrayOf(
            (flip * (c * ox - s * oy) + width / 2.0) / long, flip * c / long, -flip * s / long,
            (s * ox + c * oy + height / 2.0) / long, s / long, c / long,
        ).map(Double::toFloat).toFloatArray(),
    )
}

/** Leaves out points that are closer together than the brush can show. */
fun thinned(spots: List<Spot>, radius: Float): List<Spot> {
    val out = ArrayList<Spot>()
    spots.forEachIndexed { i, s -> if (out.isEmpty() || i == spots.lastIndex || hypot(s.x - out.last().x, s.y - out.last().y) >= radius / 5) out += s }
    return out
}

private fun num(v: Float) = (v * 10000).toInt().toString()

/** All of an edit as text: its look, its shape and its masks, a line for each. */
fun writeEdit(edit: Edit): String = with(edit.shape) {
    "l " + edit.look.write() + "\ns " + listOf(turns, if (mirrored) 1 else 0, tilt, crop.left, crop.top, crop.right, crop.bottom, ratio ?: "-").joinToString(",")
} + if (edit.masks.isEmpty()) "" else writeMasks(edit.masks).lines().joinToString("") { "\nm $it" }

/** Leaves out what it can't read, so that a photo always opens. */
fun readEdit(text: String): Edit = text.lines().fold(Edit()) { e, line ->
    runCatching {
        val rest = line.drop(2)
        when (line.take(2)) {
            "l " -> e.copy(look = Look.read(rest) ?: e.look)
            "s " -> rest.split(',').let { v -> e.copy(shape = Shape(v[0].toInt(), v[1] == "1", v[2].toFloat(), Box(v[3].toFloat(), v[4].toFloat(), v[5].toFloat(), v[6].toFloat()), v[7].toFloatOrNull())) }
            "m " -> e.copy(masks = e.masks + readMasks(rest))
            else -> e
        }
    }.getOrDefault(e)
}

/** Masks as text. */
fun writeMasks(masks: List<Mask>): String = masks.joinToString("\n") { m ->
    val place = listOf(m.from.x, m.from.y, m.to.x, m.to.y, m.wide, m.high, m.angle / 100).joinToString(",", transform = ::num)
    val strokes = m.strokes.joinToString("/") { s -> (if (s.erase) "-" else "+") + num(s.radius) + ":" + s.spots.joinToString(",") { num(it.x) + "," + num(it.y) } }
    listOf(m.id, m.pick.ordinal, if (m.invert) 1 else 0, place, m.look.write(), strokes).joinToString(" ")
}

/** Leaves out what it can't read. */
fun readMasks(text: String): List<Mask> = text.lines().mapNotNull { line ->
    runCatching {
        val p = line.split(' ')
        val v = p[3].split(',').map { it.toInt() / 10000f }
        val strokes = p[5].split('/').filter(String::isNotEmpty).map { s ->
            val (size, spots) = s.drop(1).split(':')
            Sweep(spots.split(',').map { it.toInt() / 10000f }.chunked(2).map { Spot(it[0], it[1]) }, size.toInt() / 10000f, s[0] == '-')
        }
        Mask(p[0].toInt(), Pick.entries[p[1].toInt()], Look.read(p[4])!!, Spot(v[0], v[1]), Spot(v[2], v[3]), v[4], v[5], v[6] * 100, p[2] == "1", strokes)
    }.getOrNull()
}
