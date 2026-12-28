// Ported to Kotlin, and shortened, from LightCraft (crates/color/src/cct.rs) and craft-libs (crates/develop/src/local.rs) by the ArtCraft Team, used under the MIT License. See NOTICE.
package app.plainwright.light.image

import kotlin.math.hypot
import kotlin.math.max

/** Warmer or cooler, greener or pinker: a 3 by 3 matrix on linear light, row by row. It keeps a grey's brightness. */
internal object WhiteBalance {
    private const val DAYLIGHT = 6500.0

    /** Mireds, the scale on which equal steps of temperature look equal, for a whole slider. */
    private const val REACH = 80.0
    private const val TINT_SCALE = 3000.0
    private const val LOW = 1667.0
    private const val HIGH = 25000.0

    /** [temperature] and [tint] from -1 to 1; null when both are 0. */
    fun matrix(temperature: Float, tint: Float): FloatArray? {
        if (temperature == 0f && tint == 0f) return null
        val kelvin = 1e6 / (1e6 / DAYLIGHT - REACH * temperature)
        val from = white(kelvin, tint * 100.0)
        val to = white(DAYLIGHT, 0.0)
        val a = times(BRADFORD, from)
        val b = times(BRADFORD, to)
        val scale = doubleArrayOf(b[0] / a[0], 0.0, 0.0, 0.0, b[1] / a[1], 0.0, 0.0, 0.0, b[2] / a[2])
        val m = product(FROM_XYZ, product(BRADFORD_BACK, product(scale, product(BRADFORD, TO_XYZ))))
        val grey = times(m, doubleArrayOf(1.0, 1.0, 1.0))
        val y = grey[0] * 0.2126 + grey[1] * 0.7152 + grey[2] * 0.0722
        return FloatArray(9) { (m[it] / y).toFloat() }
    }

    /** The colour of light at [kelvin], moved off the line of glowing bodies by [tint], as XYZ with a brightness of 1. */
    private fun white(kelvin: Double, tint: Double): DoubleArray {
        val (u, v) = locus(kelvin)
        val m = 1e6 / kelvin
        val (u0, v0) = locus(1e6 / (m + 1))
        val (u1, v1) = locus(1e6 / max(m - 1, 1.0))
        val length = max(hypot(u1 - u0, v1 - v0), 1e-12)
        var nu = -(v1 - v0) / length
        var nv = (u1 - u0) / length
        if (nv < 0) { nu = -nu; nv = -nv }
        val off = tint / TINT_SCALE
        val uu = u + nu * off
        val vv = v + nv * off
        val d = 2 * uu - 8 * vv + 4
        val x = 3 * uu / d
        val y = 2 * vv / d
        return doubleArrayOf(x / y, 1.0, (1 - x - y) / y)
    }

    /** The Planckian locus in CIE 1960 (u, v), by the cubic of Kim and others (2002). */
    private fun locus(kelvin: Double): DoubleArray {
        val t = kelvin.coerceIn(LOW, HIGH)
        val x = if (t <= 4000) -0.2661239e9 / (t * t * t) - 0.2343589e6 / (t * t) + 0.8776956e3 / t + 0.179910
        else -3.0258469e9 / (t * t * t) + 2.1070379e6 / (t * t) + 0.2226347e3 / t + 0.240390
        val y = when {
            t <= 2222 -> -1.1063814 * x * x * x - 1.34811020 * x * x + 2.18555832 * x - 0.20219683
            t <= 4000 -> -0.9549476 * x * x * x - 1.37418593 * x * x + 2.09137015 * x - 0.16748867
            else -> 3.0817580 * x * x * x - 5.87338670 * x * x + 3.75112997 * x - 0.37001483
        }
        val d = -2 * x + 12 * y + 3
        return doubleArrayOf(4 * x / d, 6 * y / d)
    }

    private fun times(m: DoubleArray, v: DoubleArray) = DoubleArray(3) { m[it * 3] * v[0] + m[it * 3 + 1] * v[1] + m[it * 3 + 2] * v[2] }

    private fun product(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> (0..2).sumOf { a[i / 3 * 3 + it] * b[it * 3 + i % 3] } }

    private val TO_XYZ = doubleArrayOf(0.4123908, 0.3575843, 0.1804808, 0.2126390, 0.7151687, 0.0721923, 0.0193308, 0.1191948, 0.9505322)
    private val FROM_XYZ = doubleArrayOf(3.2409699, -1.5373832, -0.4986108, -0.9692436, 1.8759675, 0.0415551, 0.0556301, -0.2039770, 1.0569715)
    private val BRADFORD = doubleArrayOf(0.8951, 0.2664, -0.1614, -0.7502, 1.7135, 0.0367, 0.0389, -0.0685, 1.0296)
    private val BRADFORD_BACK = doubleArrayOf(0.9869929, -0.1470543, 0.1599627, 0.4323053, 0.5183603, 0.0492912, -0.0085287, 0.0400428, 0.9684867)
}
