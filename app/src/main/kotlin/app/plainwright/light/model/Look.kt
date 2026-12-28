package app.plainwright.light.model

/** One slider. Exposure counts in hundredths of a stop; the others go from -100 to 100. */
enum class Dial(val group: Group, val most: Int = 100) {
    EXPOSURE(Group.LIGHT, 400), CONTRAST(Group.LIGHT), HIGHLIGHTS(Group.LIGHT), SHADOWS(Group.LIGHT), WHITES(Group.LIGHT), BLACKS(Group.LIGHT),
    TEMPERATURE(Group.COLOUR), TINT(Group.COLOUR), VIBRANCE(Group.COLOUR), SATURATION(Group.COLOUR),
}

enum class Group { LIGHT, COLOUR }

/** Where every slider stands. A photo as it was taken is [Look] with nothing in it. */
@ConsistentCopyVisibility
data class Look private constructor(private val values: Map<Dial, Int>) {
    constructor() : this(emptyMap())

    operator fun get(dial: Dial): Int = values[dial] ?: 0

    fun with(dial: Dial, value: Int): Look {
        val v = value.coerceIn(-dial.most, dial.most)
        return Look(if (v == 0) values - dial else values + (dial to v))
    }

    /** From -1 to 1. */
    fun share(dial: Dial): Float = this[dial].toFloat() / dial.most

    val untouched: Boolean get() = values.isEmpty()

    fun pack(): IntArray = IntArray(Dial.entries.size) { this[Dial.entries[it]] }

    companion object {
        fun unpack(values: IntArray): Look = Dial.entries.foldIndexed(Look()) { i, look, dial -> look.with(dial, values.getOrElse(i) { 0 }) }
    }
}

/** "+1.25" for exposure, "+30" for the others, and "0". */
fun shown(dial: Dial, value: Int): String {
    val sign = if (value > 0) "+" else if (value < 0) "-" else ""
    val v = kotlin.math.abs(value)
    return sign + if (dial == Dial.EXPOSURE && v != 0) "${v / 100}.${(v % 100).toString().padStart(2, '0')}" else v.toString()
}
