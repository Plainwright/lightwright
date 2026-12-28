package app.plainwright.light.image

import android.graphics.Bitmap
import app.plainwright.light.model.Look
import app.plainwright.light.model.Mask
import app.plainwright.light.model.Pick
import app.plainwright.light.model.Way
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** The two measures of a picture's surroundings that the sliders need. */
internal class Bases(pixels: IntArray, width: Int, height: Int) {
    val base = Base.of(pixels, width, height)
    val middle = Base.of(pixels, width, height, Base.SOFT_EDGE)

    companion object {
        fun of(picture: Bitmap): Bases = Bases(picture.pixels(), picture.width, picture.height)
    }
}

internal fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

/** A part of the photo with a look of its own: how much of it lies where, and that look on top of the whole photo's. */
internal class Local(val cover: Cover, val develop: Develop?)

/** [masks] ready to be put on a picture that [way] leads back from. The brush's paint is taken from [paints] and kept there. */
internal fun locals(look: Look, masks: List<Mask>, bases: Bases, way: Way, paints: MutableMap<Int, Paint>): List<Local> {
    paints.keys.retainAll(masks.map(Mask::id).toSet())
    return masks.filterNot(Mask::idle).map { m -> Local(cover(m, way, paints), Develop(look.plus(m.look), bases.base, bases.middle)) }
}

internal fun cover(mask: Mask, way: Way, paints: MutableMap<Int, Paint>): Cover =
    Cover(mask, way, if (mask.pick != Pick.BRUSH) null else (paints[mask.id] ?: Paint()).with(mask.strokes).also { paints[mask.id] = it })

/** A picture on the screen, kept as pixels, so a slider can change it many times a second. [way] leads back to the photo it was cut from. */
internal class Screen(picture: Bitmap, private val way: Way) {
    val width = picture.width
    val height = picture.height
    val pixels = picture.pixels()
    private val result = IntArray(pixels.size)
    private val bases = Bases(pixels, width, height)
    private val paints = HashMap<Int, Paint>()

    /** Draws [look] and [masks] into [to], with [shown] marked in red. One at a time. */
    suspend fun draw(look: Look, masks: List<Mask>, shown: Mask?, to: Bitmap) {
        // Before the others are, or a mask that changes nothing yet would lose its paint each time.
        val mark = shown?.let { cover(it, way, paints) }
        val kept = shown?.let { paints[it.id] }
        val parts = locals(look, masks, bases, way, paints)
        if (shown != null && kept != null) paints[shown.id] = kept
        develop(Develop(look, bases.base, bases.middle), parts, mark, pixels, result, width, height, 0, height)
        to.setPixels(result, 0, width, 0, 0, width, height)
    }
}

/** Puts [look] and [masks] on the whole [photo], in place, a strip at a time, so a big photo doesn't need twice the memory. */
internal suspend fun render(photo: Bitmap, look: Look, bases: Bases, masks: List<Mask> = emptyList(), way: Way? = null) {
    if (look.untouched && masks.all(Mask::idle)) return
    val develop = Develop(look, bases.base, bases.middle)
    val parts = if (way == null) emptyList() else locals(look, masks, bases, way, HashMap())
    val rows = min(photo.height, STRIP)
    val from = IntArray(photo.width * rows)
    val to = IntArray(from.size)
    for (top in 0 until photo.height step rows) {
        val n = min(rows, photo.height - top)
        photo.getPixels(from, 0, photo.width, 0, top, photo.width, n)
        develop(develop, parts, null, from, to, photo.width, photo.height, top, n)
        photo.setPixels(to, 0, photo.width, 0, top, photo.width, n)
    }
}

private const val STRIP = 256

/** [rows] rows of a [width] by [height] picture, from row [top] on, shared between the phone's processors. */
private suspend fun develop(develop: Develop, parts: List<Local>, mark: Cover?, from: IntArray, to: IntArray, width: Int, height: Int, top: Int, rows: Int) = coroutineScope {
    val shares = min(Runtime.getRuntime().availableProcessors().coerceIn(1, 8), rows)
    repeat(shares) { share ->
        launch(Dispatchers.Default) {
            val scratch = Develop.Scratch()
            for (y in rows * share / shares until rows * (share + 1) / shares) {
                ensureActive()
                row(develop, parts, mark, from, to, y * width, top + y, width, height, scratch)
            }
        }
    }
}

/** One row with everything on it. What each part changes is added up, so their order doesn't matter. */
internal fun row(develop: Develop, parts: List<Local>, mark: Cover?, from: IntArray, to: IntArray, at: Int, y: Int, width: Int, height: Int, scratch: Develop.Scratch) {
    develop.row(from, to, at, y, width, height, scratch)
    if (parts.isEmpty() && mark == null) return
    val cover = scratch.cover(width)
    val (plain, own) = scratch.colours(width)
    if (parts.isNotEmpty()) System.arraycopy(to, at, plain, 0, width)
    for (part in parts) {
        if (part.develop == null || !part.cover.row(y, width, cover)) continue
        part.develop.row(from, own, at, y, width, height, scratch, put = 0, only = cover)
        for (x in 0 until width) {
            val a = cover[x]
            if (a <= 0.002f) continue
            val p = plain[x]
            val o = own[x]
            val t = to[at + x]
            to[at + x] = (t and (0xFF shl 24)) or (add(t, o, p, a, 16) shl 16) or (add(t, o, p, a, 8) shl 8) or add(t, o, p, a, 0)
        }
    }
    if (mark != null && mark.row(y, width, cover)) for (x in 0 until width) {
        val a = cover[x] * 0.55f
        val t = to[at + x]
        fun mixed(shift: Int, red: Int) = ((t shr shift and 255) * (1 - a) + red * a).toInt()
        to[at + x] = (t and (0xFF shl 24)) or (mixed(16, 235) shl 16) or (mixed(8, 40) shl 8) or mixed(0, 50)
    }
}

private fun add(now: Int, own: Int, plain: Int, share: Float, shift: Int): Int =
    ((now shr shift and 255) + share * ((own shr shift and 255) - (plain shr shift and 255)) + 0.5f).toInt().coerceIn(0, 255)
