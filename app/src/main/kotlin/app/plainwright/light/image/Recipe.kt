package app.plainwright.light.image

import app.plainwright.light.model.Dial
import app.plainwright.light.model.Look
import app.plainwright.light.model.Mask
import app.plainwright.light.model.Trait
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** The same as in rust/src/develop.rs. */
private const val HEAD = 40
private const val LOCAL = 1024
private const val TONE = 4096
private const val WHEEL = 360
private const val LOCAL_FROM = -26f
private const val LOCAL_STEP = 40f / LOCAL

/** The square root of the brightest tone the table goes to. */
private const val TONE_TOP = 4f

/** A RAW photo is a little pale next to what the camera would have made of it. */
private const val RAW_COLOUR = 1.12f

/** The strongest tint that grading gives, in OkLab. */
private const val MOST_GRADE = 0.11f

private val RAW_CURVE by lazy { Engine.rawCurve() ?: error("No curve") }

/**
 * A look, worked out into the numbers and tables that the engine puts on every pixel. A photo from a camera's sensor, [raw], also gets the
 * curve that turns measured light into a picture; a JPG has that behind it.
 */
internal fun recipe(look: Look, raw: Boolean): FloatArray {
    val r = FloatArray(HEAD + LOCAL + TONE + 3 * WHEEL + 768)
    fun on(yes: Boolean) = if (yes) 1f else 0f
    val balance = WhiteBalance.matrix(look.share(Dial.TEMPERATURE), look.share(Dial.TINT))
    val highlights = look.share(Dial.HIGHLIGHTS)
    val shadows = look.share(Dial.SHADOWS)
    val local = highlights != 0f || shadows != 0f
    val c = look.share(Dial.CONTRAST)
    val w = look.share(Dial.WHITES)
    val b = look.share(Dial.BLACKS)
    val tone = raw || c != 0f || w != 0f || b != 0f
    val curves = look.curves.tables()
    val saturation = (1 + look.share(Dial.SATURATION)) * (if (raw) RAW_COLOUR else 1f) - 1
    r[0] = on(!raw && look.untouched)
    r[1] = look[Dial.EXPOSURE] / 100f
    r[2] = look.share(Dial.VIBRANCE)
    r[3] = saturation
    r[4] = look.share(Dial.CLARITY)
    r[5] = look.share(Dial.VIGNETTE)
    r[6] = look.share(Dial.GRAIN) * 0.13f
    r[7] = on(balance != null)
    balance?.copyInto(r, 8)
    r[17] = on(local)
    r[18] = on(tone)
    r[19] = on(!look.mix.untouched)
    r[20] = on(curves != null)
    r[21] = on(raw)
    for ((i, zone) in GRADES.withIndex()) {
        val much = look.share(zone.second) * MOST_GRADE
        if (much == 0f) continue
        r[22] = 1f
        val angle = look[zone.first] * PI.toFloat() / 180
        r[27 + 2 * i] = much * cos(angle)
        r[28 + 2 * i] = much * sin(angle)
    }
    var at = HEAD
    if (local) for (i in 0 until LOCAL) r[at + i] = 2f.pow(localStops(highlights, shadows, LOCAL_FROM + i * LOCAL_STEP))
    at += LOCAL
    // What to multiply a pixel by for its brightness.
    if (tone) for (i in 0 until TONE) {
        val s = max(i, 1) * TONE_TOP / (TONE - 1)
        r[at + i] = displayTone(if (raw) RAW_CURVE[max(i, 1)] else s * s, c, w, b) / (s * s)
    }
    at += TONE
    for (trait in Trait.entries) {
        if (!look.mix.untouched) look.mix.wheel(trait).copyInto(r, at)
        at += WHEEL
    }
    curves?.forEachIndexed { i, table -> table.forEachIndexed { v, to -> r[at + i * 256 + v] = to.toFloat() } }
    return r
}

/** For each part of the light, the slider for its hue and the one for how much of it. */
val GRADES = listOf(Dial.SHADOW_HUE to Dial.SHADOW_TINT, Dial.MIDDLE_HUE to Dial.MIDDLE_TINT, Dial.LIGHT_HUE to Dial.LIGHT_TINT)

/** Where a mask lies, as the engine reads it. */
internal fun numbers(m: Mask) = floatArrayOf(m.pick.ordinal.toFloat(), m.from.x, m.from.y, m.to.x, m.to.y, m.wide, m.high, m.angle, if (m.invert) 1f else 0f)
