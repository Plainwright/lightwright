package app.plainwright.light.image

import app.plainwright.light.model.Box
import app.plainwright.light.model.Dial
import app.plainwright.light.model.Hue
import app.plainwright.light.model.Look
import app.plainwright.light.model.Mask
import app.plainwright.light.model.Mix
import app.plainwright.light.model.Pick
import app.plainwright.light.model.Shape
import app.plainwright.light.model.Spot
import app.plainwright.light.model.Sweep
import app.plainwright.light.model.Trait
import app.plainwright.light.model.way
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverTest {
    private val straight = Shape().way(100, 50)
    private fun grey(n: Int, v: Int) = IntArray(n) { 0xFF shl 24 or (v shl 16) or (v shl 8) or v }

    @Test fun theWayLeadsBackAndForth() {
        assertEquals(1f, straight.x(100f, 0f), 1e-5f)
        assertEquals(0.5f, straight.y(0f, 50f), 1e-5f)
        // A quarter turn clockwise: the top left corner now was the bottom left one.
        val turned = Shape(turns = 1).way(100, 50)
        assertEquals(0f, turned.x(0f, 0f), 1e-5f)
        assertEquals(0.5f, turned.y(0f, 0f), 1e-5f)
        assertEquals(0f, Shape(mirrored = true).way(100, 50).x(100f, 0f), 1e-5f)
        assertEquals(0.25f, Shape(crop = Box(0.25f, 0f, 1f, 1f)).way(100, 50).x(0f, 0f), 1e-5f)
        for (shape in listOf(Shape(2, true, 12f, Box(0.1f, 0.2f, 0.8f, 0.9f)), Shape(3, false, -30f))) {
            val way = shape.way(400, 300)
            val back = way.back()
            assertEquals(37f, back.x(way.x(37f, 81f), way.y(37f, 81f)), 0.01f)
            assertEquals(81f, back.y(way.x(37f, 81f), way.y(37f, 81f)), 0.01f)
        }
    }

    /** How much of a mask lies on one spot, as the engine sees it. */
    private inner class On(private val mask: Mask, private val paint: Paint? = null) {
        fun at(u: Float, v: Float) = Engine.cover(numbers(mask), paint?.sheet, u, v)
    }

    private fun Paint.at(u: Float, v: Float) = On(Mask(1, Pick.BRUSH), this).at(u, v)

    @Test fun gradientAndCircle() {
        val g = On(Mask(1, Pick.GRADIENT, from = Spot(0f, 0.1f), to = Spot(0f, 0.3f)))
        assertEquals(1f, g.at(0.9f, 0.05f), 0f)
        assertEquals(0.5f, g.at(0.2f, 0.2f), 0.01f)
        assertEquals(0f, g.at(0.2f, 0.4f), 0f)
        val c = On(Mask(1, Pick.CIRCLE, from = Spot(0.5f, 0.25f), wide = 0.2f, high = 0.1f, angle = 90f))
        assertEquals(1f, c.at(0.5f, 0.25f), 0f)
        assertEquals(0f, c.at(0.65f, 0.25f), 1e-5f)
        assertTrue(c.at(0.5f, 0.38f) > 0.1f)
    }

    @Test fun brushPaintsAndErases() {
        val line = Sweep(listOf(Spot(0.2f, 0.2f), Spot(0.8f, 0.2f)), 0.05f)
        val one = Paint().with(listOf(line))
        assertEquals(1f, one.at(0.5f, 0.2f), 0.01f)
        assertEquals(0f, one.at(0.5f, 0.3f), 0f)
        val less = one.with(listOf(line, Sweep(listOf(Spot(0.5f, 0.2f)), 0.05f, erase = true)))
        assertEquals(0f, less.at(0.5f, 0.2f), 0.01f)
        assertEquals(1f, less.at(0.3f, 0.2f), 0.01f)
        assertEquals(1f, less.with(listOf(line)).at(0.5f, 0.2f), 0.01f)
    }

    private fun rows(pixels: IntArray, look: Look, masks: List<Mask>): IntArray {
        val out = IntArray(pixels.size)
        Source.of(pixels, 100, 50).use { s -> s.bases().use { s.draw(it, look, masks, null, straight, HashMap(), 0, 50, out) } }
        return out
    }

    /** Only the masked part changes, and there as much as the same slider on the whole photo. */
    @Test fun aMaskIsTheSliderOnAPart() {
        val pixels = grey(5000, 90)
        val more = Look().with(Dial.EXPOSURE, 100)
        val mask = Mask(1, Pick.GRADIENT, more, from = Spot(0f, 0.1f), to = Spot(0f, 0.3f))
        val out = rows(pixels, Look(), listOf(mask))
        val all = rows(pixels, more, emptyList())
        assertEquals(all[205], out[205])
        assertEquals(pixels[4905], out[4905])
        assertArrayEquals(pixels, rows(pixels, Look(), listOf(mask.copy(look = Look()))))
        val other = rows(pixels, Look(), listOf(mask.copy(invert = true)))
        assertEquals(pixels[205], other[205])
        assertEquals(all[4905], other[4905])
    }

    @Test fun masksDoNotCareAboutTheirOrder() {
        val pixels = grey(5000, 90)
        val a = Mask(1, Pick.CIRCLE, Look().with(Dial.EXPOSURE, 40), from = Spot(0.4f, 0.2f))
        val b = Mask(2, Pick.CIRCLE, Look().with(Dial.TEMPERATURE, 40), from = Spot(0.6f, 0.2f))
        rows(pixels, Look(), listOf(a, b)).zip(rows(pixels, Look(), listOf(b, a))).forEach { (x, y) ->
            for (s in listOf(16, 8, 0)) assertEquals((x shr s and 255).toFloat(), (y shr s and 255).toFloat(), 1f)
        }
    }

    @Test fun theMixerChangesOneColourAndLeavesGrey() {
        val blue = 0xFF2050C0.toInt()
        val red = 0xFFC03020.toInt()
        val pixels = grey(5000, 120).also { it.fill(blue, 0, 1000); it.fill(red, 1000, 2000) }
        val out = rows(pixels, Look().with(Mix().with(Hue.BLUE, Trait.SATURATION, -100)), emptyList())
        val (r, g, b) = listOf(16, 8, 0).map { out[500] shr it and 255 }
        assertTrue("$r $g $b", maxOf(r, g, b) - minOf(r, g, b) < 25)
        for (i in listOf(1500, 4000)) for (s in listOf(16, 8, 0)) assertEquals((pixels[i] shr s and 255).toFloat(), (out[i] shr s and 255).toFloat(), 2f)
    }
}
