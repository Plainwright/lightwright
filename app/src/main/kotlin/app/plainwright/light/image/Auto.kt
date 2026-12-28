package app.plainwright.light.image

import app.plainwright.light.model.Dial
import app.plainwright.light.model.Look
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A good place to start for a photo that already looks like a photo: it brings a dark or pale picture halfway to the middle, stretches it
 * to use black and white, and opens deep shadows or a bright sky only when there is much of them. Colour stays as it is, but for a
 * little vibrance when there is none; so a grey picture stays grey.
 */
internal fun auto(pixels: IntArray, look: Look): Look {
    val counts = IntArray(256)
    var stops = 0.0
    val step = max(1, pixels.size / 200_000)
    var n = 0
    for (i in pixels.indices step step) {
        val y = luminance(pixels[i])
        stops += max(stops(y), -7f)
        counts[(toEncoded(y) * 255).roundToInt().coerceIn(0, 255)]++
        n++
    }
    if (n == 0) return look
    /** The tone that [share] of the picture is darker than. */
    fun at(share: Float): Int {
        var left = (n * share).toInt()
        for (t in 0..255) { left -= counts[t]; if (left < 0) return t }
        return 255
    }
    fun part(tones: IntRange) = tones.sumOf { counts[it] }.toFloat() / n
    val wanted = ((-0.6 - stops / n) * 0.5).coerceIn(-0.8, 1.3)
    // Only a picture with much that is nearly white is made darker; one that is merely light is left as it is.
    val exposure = if (wanted < 0) wanted * min(1f, part(225..255) * 4) else wanted
    val white = at(0.995f)
    val black = at(0.005f)
    return look
        .with(Dial.EXPOSURE, (exposure * 20).roundToInt() * 5)
        .with(Dial.CONTRAST, if (white - black < 170) 25 else 10)
        .with(Dial.HIGHLIGHTS, -min(60, (part(235..255) * 250).roundToInt()))
        .with(Dial.SHADOWS, min(50, (part(0..40) * 110).roundToInt()))
        .with(Dial.WHITES, ((240 - white) * 0.8f).roundToInt().coerceIn(0, 60))
        .with(Dial.BLACKS, -((black - 12) * 1.5f).roundToInt().coerceIn(0, 60))
        .let { if (it[Dial.VIBRANCE] == 0) it.with(Dial.VIBRANCE, 15) else it }
}
