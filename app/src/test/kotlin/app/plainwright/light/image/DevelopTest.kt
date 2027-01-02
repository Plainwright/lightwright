package app.plainwright.light.image

import app.plainwright.light.model.Dial
import app.plainwright.light.model.Group
import app.plainwright.light.model.Look
import app.plainwright.light.model.Shape
import app.plainwright.light.model.way
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class DevelopTest {
    private fun rgb(r: Int, g: Int, b: Int) = 0xFF shl 24 or (r shl 16) or (g shl 8) or b
    private fun Int.parts() = listOf(this shr 16 and 255, this shr 8 and 255, this and 255)
    private fun look(vararg dials: Pair<Dial, Int>) = dials.fold(Look()) { l, (d, v) -> l.with(d, v) }

    /** A picture of one colour, so its surroundings are the colour itself. */
    private fun one(colour: Int, look: Look): Int = apply(IntArray(64) { colour }, 8, 8, look)[27]

    private fun apply(pixels: IntArray, width: Int, height: Int, look: Look, top: Int = 0, rows: Int = height): IntArray = Source.of(pixels, width, height).use { whole ->
        val out = IntArray(width * rows)
        whole.bases().use { b -> whole.detailed(look).draw(b, look, emptyList(), null, Shape().way(width, height), HashMap(), top, rows, out) }
        out
    }

    @Test fun nothingSetChangesNothing() {
        val random = Random(1)
        val pixels = IntArray(4096) { random.nextInt() }
        assertArrayEquals(pixels, apply(pixels, 64, 64, Look()))
    }

    /** The smallest step of any slider only just moves a colour: there is no jump away from the photo as it was. */
    @Test fun aSmallStepIsASmallChange() {
        val random = Random(2)
        for (dial in Dial.entries) for (sign in listOf(-1, 1).filter { it >= dial.least }) repeat(300) {
            val c = rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
            val out = one(c, look(dial to sign))
            // In linear light: next to two bright channels, a few steps in a nearly black one can't be seen.
            c.parts().zip(out.parts()).forEach { (a, b) -> assertTrue("$dial $sign: ${c.parts()} to ${out.parts()}", abs(toLinear(a / 255f) - toLinear(b / 255f)) <= 0.03f) }
        }
    }

    @Test fun greysStayGreyUnderEveryLightSlider() {
        for (dial in Dial.entries.filter { it != Dial.TEMPERATURE && it != Dial.TINT && it.group != Group.GRADING }) for (v in listOf(dial.least, dial.most / 2, dial.most)) for (g in 0..255 step 5) {
            val (r, gg, b) = one(rgb(g, g, g), look(dial to v)).parts()
            assertTrue("$dial $v on $g: $r $gg $b", abs(r - gg) <= 1 && abs(gg - b) <= 1)
        }
    }

    /** Whatever the sliders say, a brighter grey never ends up darker than a darker one. */
    @Test fun brighterStaysBrighter() {
        val random = Random(3)
        val light = Dial.entries.filter { it.group == Group.LIGHT && it != Dial.SHADOWS && it != Dial.HIGHLIGHTS }
        repeat(150) {
            val l = look(*light.map { it to random.nextInt(it.least, it.most + 1) }.toTypedArray())
            var last = -1
            for (g in 0..255) {
                val now = one(rgb(g, g, g), l).parts()[1]
                assertTrue("$l at $g: $last then $now", now >= last - 1)
                last = maxOf(now, last)
            }
        }
    }

    @Test fun moreExposureIsBrighterAndKeepsWhite() {
        val mid = rgb(100, 110, 120)
        assertTrue(one(mid, look(Dial.EXPOSURE to 100)).parts()[1] > 140)
        assertTrue(one(mid, look(Dial.EXPOSURE to -100)).parts()[1] < 85)
        assertEquals(listOf(255, 255, 255), one(rgb(255, 255, 255), look(Dial.EXPOSURE to 200)).parts())
        // The sky doesn't turn into one flat white.
        assertTrue(one(rgb(235, 235, 235), look(Dial.EXPOSURE to 100)).parts()[1] < one(rgb(250, 250, 250), look(Dial.EXPOSURE to 100)).parts()[1])
    }

    @Test fun shadowsAndHighlightsMoveTheirOwnEnd() {
        val dark = rgb(35, 35, 35)
        val bright = rgb(225, 225, 225)
        assertTrue(one(dark, look(Dial.SHADOWS to 100)).parts()[1] > 55)
        assertTrue(abs(one(bright, look(Dial.SHADOWS to 100)).parts()[1] - 225) <= 2)
        assertTrue(one(bright, look(Dial.HIGHLIGHTS to -100)).parts()[1] < 200)
        assertTrue(abs(one(dark, look(Dial.HIGHLIGHTS to -100)).parts()[1] - 35) <= 1)
    }

    /** A dark half against a bright one: opening the shadows must not make a bright rim along the edge. */
    @Test fun openingShadowsLeavesNoHalo() {
        val w = 256
        val pixels = IntArray(w * 64) { if (it % w < w / 2) rgb(30, 30, 30) else rgb(220, 220, 220) }
        val row = apply(pixels, w, 64, look(Dial.SHADOWS to 100)).copyOfRange(32 * w, 33 * w).map { it.parts()[1] }
        val far = row[10]
        for (x in 0 until w / 2) assertTrue("at $x: ${row[x]}, far away $far", abs(row[x] - far) <= 12)
        for (x in w / 2 until w) assertTrue("at $x: ${row[x]}", abs(row[x] - 220) <= 12)
    }

    @Test fun warmerIsRedderAndCoolerIsBluer() {
        val grey = rgb(128, 128, 128)
        val (r, _, b) = one(grey, look(Dial.TEMPERATURE to 50)).parts()
        assertTrue("$r $b", r > 132 && b < 120)
        val (r2, _, b2) = one(grey, look(Dial.TEMPERATURE to -50)).parts()
        assertTrue("$r2 $b2", r2 < 124 && b2 > 132)
        val (r3, g3, b3) = one(grey, look(Dial.TINT to 60)).parts()
        assertTrue("$r3 $g3 $b3", g3 < r3 && g3 < b3)
    }

    @Test fun saturationRemovesOrAddsColour() {
        val (r, g, b) = one(rgb(180, 90, 60), look(Dial.SATURATION to -100)).parts()
        assertTrue("$r $g $b", abs(r - g) <= 1 && abs(g - b) <= 1)
        val more = one(rgb(150, 120, 110), look(Dial.SATURATION to 50)).parts()
        assertTrue("$more", more[0] - more[2] > 50)
    }

    @Test fun vibranceSparesSkinAndStrongColours() {
        fun gain(c: Int): Float {
            val before = c.parts().let { it.max() - it.min() }
            return (one(c, look(Dial.VIBRANCE to 100)).parts().let { it.max() - it.min() }).toFloat() / before
        }
        val sky = gain(rgb(150, 165, 185))
        assertTrue(sky > gain(rgb(190, 160, 145)))
        assertTrue(sky > gain(rgb(20, 60, 220)))
    }

    /** A big photo is worked through in strips; where one ends must not show. */
    @Test fun aStripLooksLikeTheWhole() {
        val random = Random(5)
        val w = 40
        val h = 60
        val pixels = IntArray(w * h) { val g = 30 + it / w * 3; rgb(g, (g + random.nextInt(20)).coerceAtMost(255), g / 2) }
        val l = look(Dial.SHADOWS to 60, Dial.HIGHLIGHTS to -40, Dial.CONTRAST to 30, Dial.VIBRANCE to 40, Dial.CLARITY to 50, Dial.VIGNETTE to -60, Dial.GRAIN to 80)
        val whole = apply(pixels, w, h, l)
        assertArrayEquals(whole.copyOfRange(w * 25, w * 35), apply(pixels, w, h, l, top = 25, rows = 10))
    }

    @Test fun wildSettingsStayInside() {
        val random = Random(9)
        repeat(3000) {
            val l = look(*Dial.entries.map { it to random.nextInt(it.least, it.most + 1) }.toTypedArray())
            val c = rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
            assertEquals(255, one(c, l) ushr 24)
        }
    }

    @Test fun aVignetteLeavesTheMiddle() {
        val w = 101
        val pixels = IntArray(w * w) { rgb(128, 128, 128) }
        val out = apply(pixels, w, w, look(Dial.VIGNETTE to -100))
        assertEquals(128, out[50 * w + 50].parts()[1])
        assertTrue(out[0].parts()[1] < 80)
        assertTrue(apply(pixels, w, w, look(Dial.VIGNETTE to 100))[0].parts()[1] > 160)
    }

    @Test fun grainStirsButKeepsTheTone() {
        val w = 200
        val out = apply(IntArray(w * w) { rgb(128, 128, 128) }, w, w, look(Dial.GRAIN to 100)).map { it.parts()[1] }
        assertEquals(128.0, out.average(), 2.0)
        assertTrue(out.toSet().size > 15)
        assertTrue(apply(IntArray(w * w) { rgb(255, 255, 255) }, w, w, look(Dial.GRAIN to 100)).all { it.parts()[1] > 240 })
    }

    @Test fun clarityPullsNeighboursApart() {
        val w = 120
        // Soft stripes: the kind of detail clarity is for.
        val pixels = IntArray(w * w) { val g = 120 + (12 * kotlin.math.sin(it % w / 2.0)).toInt(); rgb(g, g, g) }
        fun spread(p: IntArray) = p.map { it.parts()[1] }.let { it.max() - it.min() }
        assertTrue(spread(apply(pixels, w, w, look(Dial.CLARITY to 100))) > spread(pixels) + 6)
        assertTrue(spread(apply(pixels, w, w, look(Dial.CLARITY to -100))) < spread(pixels) - 6)
    }

    @Test fun autoLiftsTheDarkAndLeavesTheGood() {
        val random = Random(8)
        fun picture(low: Int, high: Int) = IntArray(40_000) { val g = random.nextInt(low, high); rgb(g, g, g) }
        val dark = auto(picture(5, 90), Look())
        assertTrue("$dark", dark[Dial.EXPOSURE] >= 50 && dark[Dial.WHITES] > 20 && dark[Dial.SHADOWS] > 15)
        val good = auto(picture(0, 256), Look())
        assertTrue("$good", kotlin.math.abs(good[Dial.EXPOSURE]) <= 40 && good[Dial.WHITES] == 0 && good[Dial.BLACKS] == 0)
        assertTrue(auto(picture(200, 256), Look())[Dial.EXPOSURE] < 0)
        // A light sky over dark hills, and nothing near white: no reason to make it darker.
        val evening = picture(130, 200) + picture(30, 90)
        assertTrue("${auto(evening, Look())}", auto(evening, Look())[Dial.EXPOSURE] >= 0)
        assertEquals(20, auto(picture(0, 256), look(Dial.TEMPERATURE to 20))[Dial.TEMPERATURE])
        assertEquals(Look(), auto(IntArray(0), Look()))
        assertEquals(-100, auto(picture(0, 256), look(Dial.SATURATION to -100))[Dial.SATURATION])
        assertEquals(40, auto(picture(0, 256), look(Dial.VIBRANCE to 40))[Dial.VIBRANCE])
    }

    /** Blue shadows and orange lights, the look of many films: each goes only where it belongs, and nothing gets lighter or darker by much. */
    @Test fun gradingTintsItsOwnPart() {
        val l = look(Dial.SHADOW_HUE to 250, Dial.SHADOW_TINT to 60, Dial.LIGHT_HUE to 60, Dial.LIGHT_TINT to 60)
        val (r, g, b) = one(rgb(45, 45, 45), l).parts()
        assertTrue("$r $g $b", b > r + 8)
        val (r2, g2, b2) = one(rgb(220, 220, 220), l).parts()
        assertTrue("$r2 $g2 $b2", r2 > b2 + 8)
        assertTrue(abs(g - 45) < 14 && abs(g2 - 220) < 14)
        for (end in listOf(0, 255)) one(rgb(end, end, end), l).parts().forEach { assertTrue("$end: $it", abs(it - end) < 12) }
        // A hue without strength does nothing.
        assertEquals(rgb(90, 80, 70), one(rgb(90, 80, 70), look(Dial.MIDDLE_HUE to 200)))
    }

    /** A camera's file has more light in it than white, and Exposure brings that back; what is no RAW photo is left to Android. */
    @Test fun whatIsNoRawPhotoIsLeftAlone() {
        assertEquals(0L, Engine.rawSize(ByteArray(0)))
        assertEquals(null, Source.raw("II*\u0000 not really a photo".toByteArray()))
        val curve = Engine.rawCurve()!!
        assertEquals(4096, curve.size)
        assertEquals(0f, curve[0], 0f)
        assertTrue(curve.last() > 0.98f && curve.all { it in 0f..1f })
    }
}
