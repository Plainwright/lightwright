package app.plainwright.light.model

import app.plainwright.light.R

private fun look(vararg dials: Pair<Dial, Int>) = dials.fold(Look()) { l, (dial, value) -> l.with(dial, value) }

/** The looks the app comes with. Each is only sliders, so it can be changed further. */
val PRESETS: List<Pair<Int, Look>> = listOf(
    R.string.preset_fresh to look(Dial.EXPOSURE to 20, Dial.SHADOWS to 25, Dial.HIGHLIGHTS to -20, Dial.VIBRANCE to 30, Dial.TEMPERATURE to -6),
    R.string.preset_golden to look(Dial.TEMPERATURE to 32, Dial.TINT to 6, Dial.HIGHLIGHTS to -25, Dial.SHADOWS to 15, Dial.VIBRANCE to 18),
    R.string.preset_punch to look(Dial.CONTRAST to 40, Dial.CLARITY to 30, Dial.VIBRANCE to 30, Dial.BLACKS to -15),
    R.string.preset_soft to look(Dial.CONTRAST to -30, Dial.CLARITY to -25, Dial.SHADOWS to 25, Dial.HIGHLIGHTS to -15, Dial.EXPOSURE to 15),
    R.string.preset_faded to look(Dial.CONTRAST to -20, Dial.BLACKS to 60, Dial.SATURATION to -25, Dial.TEMPERATURE to 8, Dial.GRAIN to 15),
    R.string.preset_cold to look(Dial.TEMPERATURE to -35, Dial.CONTRAST to 15, Dial.SATURATION to -15, Dial.BLACKS to -10),
    R.string.preset_evening to look(Dial.EXPOSURE to -45, Dial.HIGHLIGHTS to -40, Dial.TEMPERATURE to -15, Dial.TINT to 10, Dial.VIGNETTE to -35, Dial.VIBRANCE to 15),
    R.string.preset_grey to look(Dial.SATURATION to -100, Dial.CONTRAST to 20, Dial.CLARITY to 15),
    R.string.preset_ink to look(Dial.SATURATION to -100, Dial.CONTRAST to 65, Dial.BLACKS to -40, Dial.CLARITY to 35, Dial.VIGNETTE to -25, Dial.GRAIN to 30),
)

/** A look someone saved. */
data class Saved(val name: String, val look: Look)

/** One line per look: its sliders and then its name, which may hold anything but a new line. */
fun write(saved: List<Saved>): String = saved.joinToString("\n") { s -> s.look.pack().joinToString(",") + " " + s.name.replace('\n', ' ') }

/** Leaves out lines it can't read. Sliders added in later versions count as 0. */
fun readSaved(text: String): List<Saved> = text.lines().mapNotNull { line ->
    val name = line.substringAfter(' ', "").ifBlank { return@mapNotNull null }
    val values = line.substringBefore(' ').split(',').map { it.toIntOrNull() ?: return@mapNotNull null }
    Saved(name, Look.unpack(values.toIntArray()))
}
