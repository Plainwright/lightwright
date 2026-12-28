package app.plainwright.light.model

/** One slider. Exposure counts in hundredths of a stop; the others go up to 100, and down to -100 where less makes sense. */
enum class Dial(val group: Group, val most: Int = 100, val least: Int = -most) {
    EXPOSURE(Group.LIGHT, 400), CONTRAST(Group.LIGHT), HIGHLIGHTS(Group.LIGHT), SHADOWS(Group.LIGHT), WHITES(Group.LIGHT), BLACKS(Group.LIGHT),
    TEMPERATURE(Group.COLOUR), TINT(Group.COLOUR), VIBRANCE(Group.COLOUR), SATURATION(Group.COLOUR),
    CLARITY(Group.EFFECTS), VIGNETTE(Group.EFFECTS), GRAIN(Group.EFFECTS, least = 0),

    // New ones go to the end: the order is how looks are saved.
    SHARPEN(Group.DETAIL, least = 0), NOISE(Group.DETAIL, least = 0), COLOUR_NOISE(Group.DETAIL, least = 0),
    SHADOW_HUE(Group.GRADING, 359, 0), SHADOW_TINT(Group.GRADING, least = 0), MIDDLE_HUE(Group.GRADING, 359, 0), MIDDLE_TINT(Group.GRADING, least = 0),
    LIGHT_HUE(Group.GRADING, 359, 0), LIGHT_TINT(Group.GRADING, least = 0),
}

enum class Group { LIGHT, COLOUR, EFFECTS, DETAIL, GRADING }

/** Where every slider stands, the colour mixer and the curves. A photo as it was taken is [Look] with nothing in it. */
@ConsistentCopyVisibility
data class Look private constructor(private val values: Map<Dial, Int>, val mix: Mix = Mix(), val curves: Curves = Curves()) {
    constructor() : this(emptyMap())

    operator fun get(dial: Dial): Int = values[dial] ?: 0

    fun with(dial: Dial, value: Int): Look {
        val v = value.coerceIn(dial.least, dial.most)
        return copy(values = if (v == 0) values - dial else values + (dial to v))
    }

    fun with(mix: Mix): Look = copy(mix = mix)

    fun with(curves: Curves): Look = copy(curves = curves)

    /** This look with the sliders of [other] on top, for a part of the photo that gets more. */
    fun plus(other: Look): Look = Dial.entries.fold(this) { look, dial -> if (other[dial] == 0) look else look.with(dial, look[dial] + other[dial]) }

    /** From -1 to 1. */
    fun share(dial: Dial): Float = this[dial].toFloat() / dial.most

    val untouched: Boolean get() = values.isEmpty() && mix.untouched && curves.untouched

    /** All of it as text without a space: the sliders, the mixer and the four curves, with a semicolon between. */
    fun write(): String = (
        listOf(Dial.entries.map { this[it] }, mix.pack()) + Channel.entries.map { c -> if (curves[c].straight) emptyList() else curves[c].dots.flatMap { listOf(it.x, it.y) } }
        ).joinToString(";") { it.joinToString(",") }

    companion object {
        /** Null when it isn't one. What later versions add counts as untouched. */
        fun read(text: String): Look? {
            val parts = text.split(';').map { part -> if (part.isEmpty()) emptyList() else part.split(',').map { it.toIntOrNull() ?: return null } }
            val dials = Dial.entries.foldIndexed(Look()) { i, look, dial -> look.with(dial, parts[0].getOrElse(i) { 0 }) }
            val curves = Channel.entries.fold(Curves()) { all, c -> parts.getOrNull(2 + c.ordinal)?.takeIf { it.isNotEmpty() }?.let { all.with(c, Curve.of(it)) } ?: all }
            return dials.with(Mix.unpack(parts.getOrElse(1) { emptyList() })).with(curves)
        }
    }
}

/** "+1.25" for exposure, "+30" for the others, and "0". */
fun shown(dial: Dial, value: Int): String {
    if (dial.most == 359) return "$value°"
    val sign = if (value > 0 && dial.least < 0) "+" else if (value < 0) "-" else ""
    val v = kotlin.math.abs(value)
    return sign + if (dial == Dial.EXPOSURE && v != 0) "${v / 100}.${(v % 100).toString().padStart(2, '0')}" else v.toString()
}
