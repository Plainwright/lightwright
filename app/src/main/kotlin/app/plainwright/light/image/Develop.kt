// Ported to Kotlin, and shortened, from craft-libs (crates/develop/src/colorops.rs and finish.rs) and LightCraft (crates/pipeline/src/finish.rs) by the ArtCraft Team, used under the MIT License. See NOTICE.
package app.plainwright.light.image

import app.plainwright.light.model.Dial
import app.plainwright.light.model.Look
import app.plainwright.light.model.Trait
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private val LINEAR = FloatArray(256) { toLinear(it / 255f) }

/** Tables over the square root of a value in linear light, which spends its steps where the eye sees them. */
private const val STEPS = 4096
private val ENCODED = ByteArray(STEPS) { val v = it / (STEPS - 1f); (toEncoded(v * v) * 255 + 0.5f).toInt().toByte() }
private val STOPS = FloatArray(STEPS) { val v = it / (STEPS - 1f); stops(v * v) }

internal fun luminance(colour: Int): Float =
    LINEAR[colour shr 16 and 255] * 0.2126f + LINEAR[colour shr 8 and 255] * 0.7152f + LINEAR[colour and 255] * 0.0722f

/**
 * [base] is what shadows and highlights follow, and [middle] what clarity does.
 *
 * A [Look], worked out into tables once, and then put on any number of pixels. In this order: white balance, exposure, shadows and
 * highlights, contrast with whites and blacks, vibrance, saturation and the colour mixer in OkLab, where more colour doesn't change how
 * light something looks, and last the curves. Safe to use from several threads at once.
 */
internal class Develop(look: Look, private val base: Base?, private val middle: Base? = null) {
    private val untouched = look.untouched
    private val balance = WhiteBalance.matrix(look.share(Dial.TEMPERATURE), look.share(Dial.TINT))
    private val exposure = look[Dial.EXPOSURE] / 100f
    private val gain = 2f.pow(exposure)
    private val local: FloatArray?
    private val tone: FloatArray?
    private val vibrance = look.share(Dial.VIBRANCE)
    private val saturation = look.share(Dial.SATURATION)
    private val clarity = if (middle == null) 0f else look.share(Dial.CLARITY)
    private val vignette = look.share(Dial.VIGNETTE)
    private val grain = look.share(Dial.GRAIN) * 0.13f
    private val turn = if (look.mix.untouched) null else look.mix.wheel(Trait.HUE)
    private val strong = look.mix.wheel(Trait.SATURATION)
    private val bright = look.mix.wheel(Trait.LIGHTNESS)
    private val curves = look.curves.tables()

    init {
        val highlights = look.share(Dial.HIGHLIGHTS)
        val shadows = look.share(Dial.SHADOWS)
        local = if (base == null || highlights == 0f && shadows == 0f) null
        else FloatArray(LOCAL) { 2f.pow(localStops(highlights, shadows, LOCAL_FROM + it * LOCAL_STEP)) }
        val c = look.share(Dial.CONTRAST)
        val w = look.share(Dial.WHITES)
        val b = look.share(Dial.BLACKS)
        // What to multiply a pixel by for its brightness.
        tone = if (c == 0f && w == 0f && b == 0f) null else FloatArray(TONE) { i ->
            val s = max(i, 1) * TONE_TOP / (TONE - 1)
            displayTone(s * s, c, w, b) / (s * s)
        }
    }

    /**
     * Puts the look on row [y] of a [width] by [height] picture: [width] pixels of [from] at [at], written to [to] at [put]. With [only],
     * just the pixels it is above 0 for.
     */
    fun row(from: IntArray, to: IntArray, at: Int, y: Int, width: Int, height: Int, scratch: Scratch, put: Int = at, only: FloatArray? = null) {
        if (untouched) {
            System.arraycopy(from, at, to, put, width)
            return
        }
        val rows = scratch.of(width)
        if (local != null) base!!.row(y, height, width, rows, 0)
        if (clarity != 0f) middle!!.row(y, height, width, rows, 2)
        val dy = 2 * (y + 0.5f) / height - 1
        // The size of a grain follows the picture, so it looks the same on the screen and in the saved photo.
        val cell = 0.0014f * max(width, height)
        val m = balance
        for (x in 0 until width) {
            if (only != null && only[x] <= 0.002f) continue
            val colour = from[at + x]
            var r = LINEAR[colour shr 16 and 255]
            var g = LINEAR[colour shr 8 and 255]
            var b = LINEAR[colour and 255]
            var scale = gain
            val own = if (local == null && clarity == 0f) 0f else STOPS[(sqrt(r * 0.2126f + g * 0.7152f + b * 0.0722f) * (STEPS - 1)).toInt()]
            if (local != null) {
                val around = rows[0][x] * own + rows[1][x] + exposure
                scale *= local[((around - LOCAL_FROM) / LOCAL_STEP + 0.5f).toInt().coerceIn(0, LOCAL - 1)]
            }
            if (clarity != 0f) {
                val around = rows[2][x] * own + rows[3][x]
                scale *= 2f.pow(clarityStops(clarity, own - around, around + exposure))
            }
            if (vignette != 0f) {
                val dx = 2 * (x + 0.5f) / width - 1
                scale *= 2f.pow(vignette * 1.8f * smooth(0.55f, 1.4f, sqrt(dx * dx + dy * dy)))
            }
            if (m != null) {
                val rr = m[0] * r + m[1] * g + m[2] * b
                val gg = m[3] * r + m[4] * g + m[5] * b
                b = max(m[6] * r + m[7] * g + m[8] * b, 0f)
                r = max(rr, 0f)
                g = max(gg, 0f)
            }
            r *= scale; g *= scale; b *= scale
            val roll = exposureScale(max(r, max(g, b)), scale)
            r *= roll; g *= roll; b *= roll

            var light = r * 0.2126f + g * 0.7152f + b * 0.0722f
            if (tone != null) {
                val t = tone[min((sqrt(light) * ((TONE - 1) / TONE_TOP)).toInt(), TONE - 1)]
                r *= t; g *= t; b *= t
                light *= t
            }
            if (vibrance != 0f || saturation != 0f || turn != null) {
                // OkLab: how light it is, and how far it is from grey in two directions.
                val l = cubeRoot(0.41222147f * r + 0.53633254f * g + 0.05144599f * b)
                val n = cubeRoot(0.2119035f * r + 0.68069955f * g + 0.10739696f * b)
                val s = cubeRoot(0.08830246f * r + 0.28171884f * g + 0.6299787f * b)
                var lab = 0.21045426f * l + 0.79361779f * n - 0.00407205f * s
                var aa = 1.9779985f * l - 2.4285922f * n + 0.45059371f * s
                var bb = 0.02590404f * l + 0.78277177f * n - 0.80867577f * s
                if (turn != null) {
                    // Which colour it is, and less of everything the closer it is to grey, which has none.
                    val chroma = sqrt(aa * aa + bb * bb)
                    val sure = smooth(0.012f, 0.06f, chroma)
                    if (sure > 0f) {
                        val d = (atan2(bb, aa) * DEGREES + 360).toInt() % 360
                        val angle = turn[d] * sure * MOST_TURN
                        val c = cos(angle)
                        val s0 = sin(angle)
                        val more = max(1 + strong[d] * sure * (if (strong[d] > 0) 1.2f else 1f), 0f)
                        val a0 = aa
                        aa = (a0 * c - bb * s0) * more
                        bb = (a0 * s0 + bb * c) * more
                        lab *= 1 + bright[d] * sure * 0.28f
                    }
                }
                val k = colourScale(aa, bb)
                aa *= k; bb *= k
                val l1 = lab + 0.39633778f * aa + 0.21580376f * bb
                val n1 = lab - 0.10556135f * aa - 0.06385417f * bb
                val s1 = lab - 0.08948418f * aa - 1.2914855f * bb
                val l3 = l1 * l1 * l1
                val n3 = n1 * n1 * n1
                val s3 = s1 * s1 * s1
                r = 4.0767417f * l3 - 3.3077116f * n3 + 0.23096993f * s3
                g = -1.268438f * l3 + 2.6097574f * n3 - 0.3413194f * s3
                b = -0.00419609f * l3 - 0.70341861f * n3 + 1.7076147f * s3
                light = r * 0.2126f + g * 0.7152f + b * 0.0722f
            }
            // Only just too bright: a little darker all over, which can't be seen, where losing colour would be on a strong yellow.
            var top = max(r, max(g, b))
            if (top > 1f) {
                val dim = 1 / min(top, 1.05f)
                r *= dim; g *= dim; b *= dim
                light *= dim
                top *= dim
            }
            // A colour no screen can show loses colour until it fits, and keeps how bright it is.
            val low = min(r, min(g, b))
            if (top > 1.00001f || low < 0f) {
                val y1 = light.coerceIn(0f, 1f)
                var t = 1f
                if (low < 0f) t = min(t, y1 / max(y1 - low, 1e-9f))
                if (top > 1f) t = min(t, (1 - y1) / max(top - y1, 1e-9f))
                r = y1 + (r - y1) * t
                g = y1 + (g - y1) * t
                b = y1 + (b - y1) * t
            }
            var red = encoded(r)
            var green = encoded(g)
            var blue = encoded(b)
            if (curves != null) {
                red = curves[0][red]
                green = curves[1][green]
                blue = curves[2][blue]
            }
            if (grain != 0f) {
                // Most in the middle tones: black and white stay clean, as on film.
                val tone = (red * 54 + green * 183 + blue * 19) / 65280f
                val speck = noise(x / cell, y / cell) * 0.65f + noise(x / cell * 2.1f + 17, y / cell * 2.1f + 5) * 0.35f
                val add = (speck * grain * (0.25f + 3 * tone * (1 - tone)) * 255).toInt()
                red = (red + add).coerceIn(0, 255)
                green = (green + add).coerceIn(0, 255)
                blue = (blue + add).coerceIn(0, 255)
            }
            to[put + x] = colour and ALPHA or (red shl 16) or (green shl 8) or blue
        }
    }

    /** Vibrance lifts pale colours more than strong ones, and skin the least. */
    private fun colourScale(a: Float, b: Float): Float {
        var k = 1f
        if (vibrance != 0f) {
            val low = 1 - (sqrt(a * a + b * b) / 0.22f).coerceIn(0f, 1f)
            var skin = 1f
            if (vibrance > 0f && low > 0f) {
                var off = atan2(b, a) - SKIN
                if (off > PI) off -= (2 * PI).toFloat() else if (off < -PI) off += (2 * PI).toFloat()
                skin = 1 - 0.6f * exp(-(off / 0.35f) * (off / 0.35f))
            }
            k *= max(1 + vibrance * low * low * skin * 1.2f, 0f)
        }
        return k * max(1 + saturation, 0f)
    }

    /** Room for one row's worth of numbers; each thread needs its own. */
    class Scratch {
        private var rows = Array(4) { FloatArray(0) }
        private var own = FloatArray(0)
        private var ints = Array(2) { IntArray(0) }

        /** For how much of a mask lies on each pixel. */
        fun cover(width: Int): FloatArray {
            if (own.size < width) own = FloatArray(width)
            return own
        }

        /** Two rows of colours. */
        fun colours(width: Int): Array<IntArray> {
            if (ints[0].size < width) ints = Array(2) { IntArray(width) }
            return ints
        }

        fun of(width: Int): Array<FloatArray> {
            if (rows[0].size < width) rows = Array(4) { FloatArray(width) }
            return rows
        }
    }

    private companion object {
        const val ALPHA = 0xFF shl 24
        const val LOCAL = 1024
        const val LOCAL_FROM = -26f
        const val LOCAL_STEP = 40f / LOCAL
        const val TONE = 4096
        const val DEGREES = 57.29578f

        /** The mixer turns a colour by 35 degrees at most, about to its neighbour. */
        const val MOST_TURN = 35 / DEGREES

        /** The square root of the brightest tone the table goes to. */
        const val TONE_TOP = 2f

        /** The OkLab hue of skin: of an orange 25 degrees round from red. */
        val SKIN: Float = run {
            val g = toLinear(25 / 60f)
            val l = cubeRoot(0.41222147f + 0.53633254f * g)
            val n = cubeRoot(0.2119035f + 0.68069955f * g)
            val s = cubeRoot(0.08830246f + 0.28171884f * g)
            atan2(0.02590404f * l + 0.78277177f * n - 0.80867577f * s, 1.9779985f * l - 2.4285922f * n + 0.45059371f * s)
        }
    }
}

private fun encoded(v: Float): Int = ENCODED[(sqrt(v.coerceIn(0f, 1f)) * (STEPS - 1) + 0.5f).toInt()].toInt() and 255

/** Close to the real one within a few millionths, and much faster. */
internal fun cubeRoot(v: Float): Float {
    if (v <= 0f) return 0f
    var y = Float.fromBits(v.toRawBits() / 3 + 709921077)
    y = (2 * y + v / (y * y)) / 3
    y = (2 * y + v / (y * y)) / 3
    return (2 * y + v / (y * y)) / 3
}
