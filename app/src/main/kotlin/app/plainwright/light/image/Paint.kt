package app.plainwright.light.image

import app.plainwright.light.model.Spot
import app.plainwright.light.model.Sweep
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** What a brush painted, on a small sheet as large as the photo's longer side. Read smoothly, it fits a picture of any size. */
internal class Paint private constructor(val sheet: FloatArray, private val strokes: List<Sweep>) {
    constructor() : this(FloatArray(SIDE * SIDE), emptyList())

    /** The sheet with exactly [next] on it. When they only go on from here, only the new ones are painted. */
    fun with(next: List<Sweep>): Paint {
        if (next == strokes) return this
        val more = next.size > strokes.size && next.subList(0, strokes.size) == strokes
        val to = if (more) sheet.copyOf() else FloatArray(SIDE * SIDE)
        for (stroke in if (more) next.drop(strokes.size) else next) paint(to, stroke)
        return Paint(to, next)
    }

    companion object {
        /** The same as in rust/src/cover.rs. */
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
