package app.plainwright.light.image

import android.graphics.Bitmap
import app.plainwright.light.model.Dial
import app.plainwright.light.model.Look
import app.plainwright.light.model.Mask
import app.plainwright.light.model.Pick
import app.plainwright.light.model.Way
import java.io.IOException
import kotlin.math.min
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private fun Long?.photo(): Native = if (this == null || this == 0L) throw IOException("Not enough memory for this photo") else Native(this, Engine::freePhoto)

internal fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

/** A photo's pixels, held by the engine. A [raw] one holds what the camera measured, which is more than a screen can show. */
internal class Source(private val photo: Native, val raw: Boolean) : AutoCloseable by photo {
    val width: Int
    val height: Int

    init {
        val size = photo.hold(Engine::size)
        width = (size ushr 32).toInt()
        height = size.toInt()
    }

    /** The [width] by [height] part that [way] leads back from. */
    fun cut(way: Way, width: Int, height: Int) = Source(photo.hold { Engine.cut(it, way.numbers, width, height) }.photo(), raw)

    /** What the sliders for light follow. */
    fun bases() = Native(photo.hold(Engine::bases).also { if (it == 0L) throw IOException("Couldn't measure it") }, Engine::freeBases)

    /** With the noise taken out and sharpened as [look] says; this one when it says nothing. */
    fun detailed(look: Look): Source {
        val (sharpen, noise, colour) = DETAIL.map(look::share)
        if (sharpen == 0f && noise == 0f && colour == 0f) return this
        return Source(photo.hold { Engine.detail(it, sharpen, noise, colour) }.photo(), raw)
    }

    /** Draws [rows] rows from [top] on into [out], with [shown] marked in red. */
    fun draw(bases: Native, look: Look, masks: List<Mask>, shown: Mask?, way: Way, paints: MutableMap<Int, Paint>, top: Int, rows: Int, out: IntArray) {
        val parts = masks.filterNot(Mask::idle)
        val all = parts + listOfNotNull(shown)
        paints.keys.retainAll(all.map(Mask::id).toSet())
        val sheets = Array(all.size) { i -> all[i].takeIf { it.pick == Pick.BRUSH }?.let { m -> (paints[m.id] ?: Paint()).with(m.strokes).also { paints[m.id] = it }.sheet } }
        val looks = (listOf(look) + parts.map { look.plus(it.look) }).map { recipe(it, raw) }
        val numbers = FloatArray(all.size * 9).also { to -> all.forEachIndexed { i, m -> numbers(m).copyInto(to, i * 9) } }
        val recipes = FloatArray(looks.size * looks[0].size).also { to -> looks.forEachIndexed { i, r -> r.copyInto(to, i * r.size) } }
        val done = photo.hold { p -> bases.hold { b -> Engine.draw(p, b, way.numbers, recipes, numbers, sheets, shown != null, top, rows, out) } }
        if (!done) throw IOException("Couldn't draw it")
    }

    companion object {
        fun of(pixels: IntArray, width: Int, height: Int) = Source(Engine.photo(pixels, width, height).photo(), raw = false)

        /** A strip at a time, so a big photo doesn't need twice the memory for Java's own. */
        fun of(picture: Bitmap): Source {
            val native = Engine.blank(picture.width, picture.height).photo()
            val rows = IntArray(picture.width * min(picture.height, STRIP))
            for (top in 0 until picture.height step STRIP) {
                val n = min(STRIP, picture.height - top)
                picture.getPixels(rows, 0, picture.width, 0, top, picture.width, n)
                native.hold { Engine.fill(it, rows, top, n) }
            }
            return Source(native, raw = false)
        }

        /** Null when [bytes] are not a RAW photo the engine can read. */
        fun raw(bytes: ByteArray, side: Int = 0): Source? = Engine.raw(bytes, side).takeIf { it != 0L }?.let { Source(it.photo(), raw = true) }
    }
}

private val DETAIL = listOf(Dial.SHARPEN, Dial.NOISE, Dial.COLOUR_NOISE)

/** A picture on the screen, kept by the engine, so a slider can change it many times a second. [way] leads back to the photo it was cut from. */
internal class Screen(private val source: Source, private val way: Way) {
    private val result = IntArray(source.width * source.height)
    private val bases = source.bases()
    private val paints = HashMap<Int, Paint>()
    private var detail = List(3) { 0 }
    private var detailed = source

    /** Draws [look] and [masks] into [to], with [shown] marked in red. One at a time. */
    fun draw(look: Look, masks: List<Mask>, shown: Mask?, to: Bitmap) {
        val wanted = DETAIL.map { look[it] }
        if (wanted != detail) {
            if (detailed !== source) detailed.close()
            detailed = source.detailed(look)
            detail = wanted
        }
        detailed.draw(bases, look, masks, shown, way, paints, 0, source.height, result)
        to.setPixels(result, 0, source.width, 0, 0, source.width, source.height)
    }
}

/** Puts [look] and [masks] on [source], as [to] or a new picture. [bases] were measured on the copy on the screen, so it looks as it did there. */
internal suspend fun render(source: Source, look: Look, bases: Native, masks: List<Mask> = emptyList(), way: Way? = null, to: Bitmap? = null): Bitmap {
    val out = to ?: Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888, false)
    val detailed = source.detailed(look)
    try {
        val strip = IntArray(source.width * min(source.height, STRIP))
        val paints = HashMap<Int, Paint>()
        for (top in 0 until source.height step STRIP) {
            currentCoroutineContext().ensureActive()
            val n = min(STRIP, source.height - top)
            detailed.draw(bases, look, if (way == null) emptyList() else masks, null, way ?: NO_WAY, paints, top, n, strip)
            out.setPixels(strip, 0, source.width, 0, top, source.width, n)
        }
    } finally {
        if (detailed !== source) detailed.close()
    }
    return out
}

private val NO_WAY = Way(FloatArray(6))
private const val STRIP = 512
