// Ported to Kotlin, and shortened, from craft-libs (crates/develop/src/local.rs, the fast guided filter of He and Sun, 2015) by the ArtCraft Team, used under the MIT License. See NOTICE.
package app.plainwright.light.image

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How bright the surroundings of every pixel are, without looking across edges: Shadows and Highlights follow it, so a dark tree against
 * the sky opens up and gets no glowing rim. It is measured once, on a small copy, and read at any size, so the finished photo
 * matches what was on the screen.
 */
internal class Base(private val width: Int, private val height: Int, private val slope: FloatArray, private val level: FloatArray) {
    /** The two values for row [y] of [rows], stretched to [columns], slope and then level, in [out] from [first] on. */
    fun row(y: Int, rows: Int, columns: Int, out: Array<FloatArray>, first: Int) {
        val fy = ((y + 0.5f) * height / rows - 0.5f).coerceIn(0f, height - 1f)
        val y0 = fy.toInt()
        val y1 = min(y0 + 1, height - 1)
        val ty = fy - y0
        for (x in 0 until columns) {
            val fx = ((x + 0.5f) * width / columns - 0.5f).coerceIn(0f, width - 1f)
            val x0 = fx.toInt()
            val x1 = min(x0 + 1, width - 1)
            val tx = fx - x0
            out[first][x] = mix(slope, x0, x1, y0, y1, tx, ty)
            out[first + 1][x] = mix(level, x0, x1, y0, y1, tx, ty)
        }
    }

    private fun mix(p: FloatArray, x0: Int, x1: Int, y0: Int, y1: Int, tx: Float, ty: Float): Float {
        val a = p[y0 * width + x0] + (p[y0 * width + x1] - p[y0 * width + x0]) * tx
        val b = p[y1 * width + x0] + (p[y1 * width + x1] - p[y1 * width + x0]) * tx
        return a + (b - a) * ty
    }

    companion object {
        private const val SIDE = 512

        /** How big a step in light, in stops squared, counts as an edge: for shadows and highlights, and for clarity. */
        const val EDGE = 0.35f
        const val SOFT_EDGE = 0.8f

        /** Measures [pixels], a [width] by [height] picture. */
        fun of(pixels: IntArray, width: Int, height: Int, edge: Float = EDGE): Base {
            val step = max(1, (max(width, height) + SIDE - 1) / SIDE)
            val w = (width + step - 1) / step
            val h = (height + step - 1) / step
            val p = FloatArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var sum = 0f
                var n = 0
                for (yy in y * step until min((y + 1) * step, height)) for (xx in x * step until min((x + 1) * step, width)) {
                    sum += stops(luminance(pixels[yy * width + xx]))
                    n++
                }
                p[y * w + x] = sum / n
            }
            val sigma = max(0.015f * max(w, h), 1f)
            val mean = blur(p, w, h, sigma)
            val square = blur(FloatArray(p.size) { p[it] * p[it] }, w, h, sigma)
            val a = FloatArray(p.size) { val v = max(square[it] - mean[it] * mean[it], 0f); v / (v + edge) }
            val b = FloatArray(p.size) { mean[it] - a[it] * mean[it] }
            return Base(w, h, blur(a, w, h, sigma), blur(b, w, h, sigma))
        }

        /** Three box blurs, which together are as good as a Gaussian one. */
        private fun blur(p: FloatArray, w: Int, h: Int, sigma: Float): FloatArray {
            val r = max(1, (sigma * 0.94f).roundToInt())
            var from = p
            repeat(3) {
                val across = FloatArray(p.size)
                for (y in 0 until h) line(from, across, y * w, 1, w, r)
                val down = FloatArray(p.size)
                for (x in 0 until w) line(across, down, x, w, h, r)
                from = down
            }
            return from
        }

        /** The mean of 2r + 1 values around each of [n], the ones at the ends repeated. */
        private fun line(from: FloatArray, to: FloatArray, start: Int, step: Int, n: Int, r: Int) {
            var sum = 0.0
            for (i in -r..r) sum += from[start + i.coerceIn(0, n - 1) * step]
            for (i in 0 until n) {
                to[start + i * step] = (sum / (2 * r + 1)).toFloat()
                sum += from[start + min(i + r + 1, n - 1) * step] - from[start + max(i - r, 0) * step]
            }
        }
    }
}
