package app.plainwright.light.model

/** The colours of the mixer, each with where it lies on the OkLab colour wheel, in degrees. */
enum class Hue(val degrees: Float) { RED(29f), ORANGE(58f), YELLOW(110f), GREEN(142f), AQUA(195f), BLUE(264f), PURPLE(295f), MAGENTA(328f) }

/** What can be changed about one of them. */
enum class Trait { HUE, SATURATION, LIGHTNESS }

/** The colour mixer: three sliders from -100 to 100 for each colour. */
@ConsistentCopyVisibility
data class Mix private constructor(private val values: Map<Int, Int>) {
    constructor() : this(emptyMap())

    operator fun get(hue: Hue, trait: Trait): Int = values[at(hue, trait)] ?: 0

    fun with(hue: Hue, trait: Trait, value: Int): Mix = value.coerceIn(-100, 100).let { Mix(if (it == 0) values - at(hue, trait) else values + (at(hue, trait) to it)) }

    val untouched: Boolean get() = values.isEmpty()

    fun pack(): List<Int> = if (untouched) emptyList() else Hue.entries.flatMap { h -> Trait.entries.map { this[h, it] } }

    /** What a [trait] comes to, from -1 to 1, for each degree of the wheel: smooth from one colour to the next. */
    fun wheel(trait: Trait): FloatArray = FloatArray(360) { d ->
        val next = Hue.entries.firstOrNull { it.degrees > d } ?: Hue.RED
        val last = Hue.entries[(next.ordinal + Hue.entries.size - 1) % Hue.entries.size]
        val span = (next.degrees - last.degrees + 360) % 360
        val t = ((d - last.degrees + 360) % 360) / span
        val s = t * t * (3 - 2 * t)
        (this[last, trait] * (1 - s) + this[next, trait] * s) / 100f
    }

    private fun at(hue: Hue, trait: Trait) = hue.ordinal * Trait.entries.size + trait.ordinal

    companion object {
        fun unpack(values: List<Int>): Mix = values.foldIndexed(Mix()) { i, mix, v ->
            val hue = Hue.entries.getOrNull(i / Trait.entries.size) ?: return@foldIndexed mix
            mix.with(hue, Trait.entries[i % Trait.entries.size], v)
        }
    }
}
