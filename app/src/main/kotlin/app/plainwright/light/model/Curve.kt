package app.plainwright.light.model

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A point of a curve: how light something was, and how light it becomes, both from 0 to 255. */
data class Dot(val x: Int, val y: Int)

/** Which colours a curve is for. */
enum class Channel { ALL, RED, GREEN, BLUE }

/** One curve, from left to right. The one with only its two ends in the corners changes nothing. */
data class Curve(val dots: List<Dot> = STRAIGHT) {
    val straight: Boolean get() = dots.all { it.x == it.y }

    /** Adds a point, unless there is one that close already. Returns the curve and which point it is. */
    fun add(x: Int, y: Int): Pair<Curve, Int> {
        dots.indexOfFirst { abs(it.x - x) < APART }.let { if (it >= 0) return this to it }
        if (dots.size >= MOST) return this to dots.indices.minBy { abs(dots[it].x - x) }
        val next = (dots + Dot(x.coerceIn(0, 255), y.coerceIn(0, 255))).sortedBy(Dot::x)
        return Curve(next) to next.indexOfFirst { it.x == x.coerceIn(0, 255) }
    }

    /** Moves point [i], but never past its neighbours. */
    fun move(i: Int, x: Int, y: Int): Curve {
        val low = if (i == 0) 0 else dots[i - 1].x + APART
        val high = if (i == dots.lastIndex) 255 else dots[i + 1].x - APART
        return Curve(dots.toMutableList().also { it[i] = Dot(x.coerceIn(low, maxOf(low, high)), y.coerceIn(0, 255)) })
    }

    /** The ends stay. */
    fun remove(i: Int): Curve = if (i <= 0 || i >= dots.lastIndex) this else Curve(dots.filterIndexed { k, _ -> k != i })

    /** What becomes of each of the 256 tones. It goes through every point and never swings past one. */
    fun table(): IntArray {
        val n = dots.size
        val slopes = FloatArray(n - 1) { (dots[it + 1].y - dots[it].y).toFloat() / (dots[it + 1].x - dots[it].x) }
        val m = FloatArray(n) { if (it == 0) slopes[0] else if (it == n - 1) slopes[n - 2] else if (slopes[it - 1] * slopes[it] <= 0) 0f else (slopes[it - 1] + slopes[it]) / 2 }
        // Fritsch and Carlson's rule, which keeps a rising curve rising.
        for (i in 0 until n - 1) {
            if (slopes[i] == 0f) { m[i] = 0f; m[i + 1] = 0f; continue }
            val h = hypot(m[i] / slopes[i], m[i + 1] / slopes[i])
            if (h > 3) { m[i] = 3 / h * m[i]; m[i + 1] = 3 / h * m[i + 1] }
        }
        var k = 0
        return IntArray(256) { x ->
            if (x <= dots.first().x) return@IntArray dots.first().y
            if (x >= dots.last().x) return@IntArray dots.last().y
            while (x > dots[k + 1].x) k++
            val w = (dots[k + 1].x - dots[k].x).toFloat()
            val t = (x - dots[k].x) / w
            val t2 = t * t
            val t3 = t2 * t
            ((2 * t3 - 3 * t2 + 1) * dots[k].y + (t3 - 2 * t2 + t) * w * m[k] + (3 * t2 - 2 * t3) * dots[k + 1].y + (t3 - t2) * w * m[k + 1]).roundToInt().coerceIn(0, 255)
        }
    }

    companion object {
        val STRAIGHT = listOf(Dot(0, 0), Dot(255, 255))
        const val APART = 10
        const val MOST = 12

        fun of(values: List<Int>): Curve {
            val dots = values.chunked(2).filter { it.size == 2 }.map { Dot(it[0].coerceIn(0, 255), it[1].coerceIn(0, 255)) }
            return if (dots.size < 2 || dots.zipWithNext().any { (a, b) -> a.x >= b.x }) Curve() else Curve(dots)
        }
    }
}

/** The curve for everything, and one for each of the three colours. */
data class Curves(private val each: List<Curve> = List(Channel.entries.size) { Curve() }) {
    operator fun get(channel: Channel): Curve = each[channel.ordinal]

    fun with(channel: Channel, curve: Curve): Curves = Curves(each.toMutableList().also { it[channel.ordinal] = curve })

    val untouched: Boolean get() = each.all(Curve::straight)

    /** The tables for red, green and blue: first the one for everything, then the colour's own. Null when there is nothing to do. */
    fun tables(): Array<IntArray>? {
        if (untouched) return null
        val all = this[Channel.ALL].table()
        return Array(3) { c -> this[Channel.entries[c + 1]].table().let { own -> IntArray(256) { own[all[it]] } } }
    }
}
