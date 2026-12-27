package app.plainwright.light.image

import android.graphics.Bitmap
import app.plainwright.light.model.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.min

/** The two measures of a picture's surroundings that the sliders need. */
internal class Bases(pixels: IntArray, width: Int, height: Int) {
    val base = Base.of(pixels, width, height)
    val middle = Base.of(pixels, width, height, Base.SOFT_EDGE)

    companion object {
        fun of(picture: Bitmap): Bases = Bases(picture.pixels(), picture.width, picture.height)
    }
}

internal fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

/** A picture on the screen, kept as pixels, so a slider can change it many times a second. */
internal class Screen(picture: Bitmap) {
    val width = picture.width
    val height = picture.height
    val pixels = picture.pixels()
    private val result = IntArray(pixels.size)
    private val bases = Bases(pixels, width, height)

    /** Draws [look] into [to]. One at a time. */
    suspend fun draw(look: Look, to: Bitmap) {
        develop(Develop(look, bases.base, bases.middle), pixels, result, width, height, 0, height)
        to.setPixels(result, 0, width, 0, 0, width, height)
    }
}

/** Puts [look] on the whole [photo], in place, a strip at a time, so a big photo doesn't need twice the memory. */
internal suspend fun render(photo: Bitmap, look: Look, bases: Bases) {
    if (look.untouched) return
    val develop = Develop(look, bases.base, bases.middle)
    val rows = min(photo.height, STRIP)
    val from = IntArray(photo.width * rows)
    val to = IntArray(from.size)
    for (top in 0 until photo.height step rows) {
        val n = min(rows, photo.height - top)
        photo.getPixels(from, 0, photo.width, 0, top, photo.width, n)
        develop(develop, from, to, photo.width, photo.height, top, n)
        photo.setPixels(to, 0, photo.width, 0, top, photo.width, n)
    }
}

private const val STRIP = 256

/** [rows] rows of a [width] by [height] picture, from row [top] on, shared between the phone's processors. */
private suspend fun develop(develop: Develop, from: IntArray, to: IntArray, width: Int, height: Int, top: Int, rows: Int) = coroutineScope {
    val parts = min(Runtime.getRuntime().availableProcessors().coerceIn(1, 8), rows)
    repeat(parts) { part ->
        launch(Dispatchers.Default) {
            val scratch = Develop.Scratch()
            for (y in rows * part / parts until rows * (part + 1) / parts) {
                ensureActive()
                develop.row(from, to, y * width, top + y, width, height, scratch)
            }
        }
    }
}
