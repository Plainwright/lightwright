// Ported to Kotlin, and shortened, from craft-libs (crates/develop/src/tone.rs) and LightCraft (crates/pipeline/src/finish.rs) by the ArtCraft Team, used under the MIT License. See NOTICE.
package app.plainwright.light.image

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Middle grey, in linear light. */
const val GREY = 0.18f

/** 0 below [from], 1 above [to], and a smooth slope between. */
internal fun smooth(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/**
 * Contrast, whites and blacks for a photo that already has its look, such as a JPG: with all three at 0 it changes nothing at all.
 * Contrast is an S-curve that holds black, middle grey and white in place. Luminance in, luminance out, both in linear light.
 */
internal fun displayTone(y: Float, contrast: Float, whites: Float, blacks: Float): Float {
    if (y <= 0f) return 0f
    val middle = GREY.pow(1 / 2.2f)
    var p = y.pow(1 / 2.2f)
    if (p <= 1f) {
        p += contrast * 0.35f * (p - middle) * (1 - (2 * p - 1) * (2 * p - 1))
        p += whites * 0.12f * smooth(0.45f, 1f, p) * (1 - p * 0.5f)
        p += blacks * 0.07f * (1 - smooth(0f, 0.45f, p)) * min(p * 2, 1f)
    } else {
        p += whites * 0.12f * 0.5f
    }
    var o = max(p, 0f).pow(2.2f)
    val neutral = contrast == 0f && whites == 0f && blacks == 0f
    if (o > 0.95f && !neutral) {
        // A short shoulder, so the brightest tones roll into white instead of stopping dead.
        val d = min(o - 0.95f, 0.1f)
        o = 0.95f + d - d * d / 0.2f
    }
    return o.coerceIn(0f, 1f)
}

/** How many stops Shadows and Highlights move a pixel whose surroundings are [base] stops from middle grey. */
internal fun localStops(highlights: Float, shadows: Float, base: Float): Float {
    val dark = 1 - smooth(-4.8f, 0.3f, base)
    return shadows * 1.7f * dark * sqrt(dark) + highlights * 1.7f * smooth(-1f, 2.8f, base)
}

/** Stops from middle grey. */
internal fun stops(y: Float): Float = log2(max(y, 1e-7f) / GREY)

internal fun toLinear(v: Float): Float = if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

internal fun toEncoded(v: Float): Float = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - 0.055f

internal fun near(a: Float, b: Float) = abs(a - b) < 1e-6f

private val LINEAR = FloatArray(256) { toLinear(it / 255f) }

internal fun luminance(colour: Int): Float =
    LINEAR[colour shr 16 and 255] * 0.2126f + LINEAR[colour shr 8 and 255] * 0.7152f + LINEAR[colour and 255] * 0.0722f
