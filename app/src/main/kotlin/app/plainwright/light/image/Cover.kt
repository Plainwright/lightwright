package app.plainwright.light.image

import app.plainwright.light.model.Mask
import app.plainwright.light.model.Pick
import app.plainwright.light.model.Spot
import app.plainwright.light.model.Sweep
import app.plainwright.light.model.Way
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** How much of a [mask] lies on each pixel of a picture, from 0 to 1. [paint] is what its brush painted. */
internal class Cover(private val mask: Mask, private val way: Way, private val paint: Paint?) {
    private val dx = mask.to.x - mask.from.x
    private val dy = mask.to.y - mask.from.y
    private val long = max(dx * dx + dy * dy, 1e-8f)
    private val c = cos(mask.angle * PI / 180).toFloat()
    private val s = sin(mask.angle * PI / 180).toFloat()

    /** Row [y] into [out]; true when there is anything on it. */
    fun row(y: Int, width: Int, out: FloatArray): Boolean {
        var u = way.x(0.5f, y + 0.5f)
        var v = way.y(0.5f, y + 0.5f)
        var any = false
        for (x in 0 until width) {
            var a = at(u, v)
            if (mask.invert) a = 1 - a
            out[x] = a
            if (a > 0.002f) any = true
            u += way.stepX
            v += way.stepY
        }
        return any
    }

    fun at(u: Float, v: Float): Float = when (mask.pick) {
        Pick.GRADIENT -> 1 - smooth(0f, 1f, ((u - mask.from.x) * dx + (v - mask.from.y) * dy) / long)
        Pick.CIRCLE -> {
            val x = u - mask.from.x
            val y = v - mask.from.y
            val a = (x * c + y * s) / max(mask.wide, 1e-4f)
            val b = (y * c - x * s) / max(mask.high, 1e-4f)
            1 - smooth(0.35f, 1f, sqrt(a * a + b * b))
        }
        Pick.BRUSH -> paint?.at(u, v) ?: 0f
    }
}

/** What a brush painted, on a small sheet as large as the photo's longer side. Read smoothly, it fits a picture of any size. */
internal class Paint private constructor(private val sheet: FloatArray, private val strokes: List<Sweep>) {
    constructor() : this(FloatArray(SIDE * SIDE), emptyList())

    fun at(u: Float, v: Float): Float {
        val x = (u * SIDE - 0.5f).coerceIn(0f, SIDE - 1.001f)
        val y = (v * SIDE - 0.5f).coerceIn(0f, SIDE - 1.001f)
        val i = x.toInt()
        val j = y.toInt()
        val k = j * SIDE + i
        val top = sheet[k] + (sheet[k + 1] - sheet[k]) * (x - i)
        val low = sheet[k + SIDE] + (sheet[k + SIDE + 1] - sheet[k + SIDE]) * (x - i)
        return top + (low - top) * (y - j)
    }

    /** The sheet with exactly [next] on it. When they only go on from here, only the new ones are painted. */
    fun with(next: List<Sweep>): Paint {
        if (next == strokes) return this
        val more = next.size > strokes.size && next.subList(0, strokes.size) == strokes
        val to = if (more) sheet.copyOf() else FloatArray(SIDE * SIDE)
        for (stroke in if (more) next.drop(strokes.size) else next) paint(to, stroke)
        return Paint(to, next)
    }

    companion object {
        private const val SIDE = 768

        private fun paint(sheet: FloatArray, stroke: Sweep) {
            val r = max(stroke.radius * SIDE, 0.8f)
            val spots = stroke.spots.map { Spot(it.x * SIDE - 0.5f, it.y * SIDE - 0.5f) }
            // One piece of the line after the other. The strongest counts, so a line is as even as a single dab.
            val own = if (stroke.erase) HashMap<Int, Float>() else null
            for (i in 0..max(spots.size - 2, 0)) {
                val a = spots.getOrNull(i) ?: return
                val b = spots.getOrElse(i + 1) { a }
                val dx = b.x - a.x
                val dy = b.y - a.y
                val long = dx * dx + dy * dy
                for (y in max((min(a.y, b.y) - r).toInt(), 0)..min((max(a.y, b.y) + r).toInt() + 1, SIDE - 1)) {
                    for (x in max((min(a.x, b.x) - r).toInt(), 0)..min((max(a.x, b.x) + r).toInt() + 1, SIDE - 1)) {
                        val t = if (long == 0f) 0f else (((x - a.x) * dx + (y - a.y) * dy) / long).coerceIn(0f, 1f)
                        val d = hypot(x - a.x - t * dx, y - a.y - t * dy)
                        if (d >= r) continue
                        val on = 1 - smooth(r * 0.4f, r, d)
                        val k = y * SIDE + x
                        if (own != null) { if (on > (own[k] ?: 0f)) own[k] = on } else if (on > sheet[k]) sheet[k] = on
                    }
                }
            }
            own?.forEach { (k, on) -> sheet[k] *= 1 - on }
        }
    }
}
