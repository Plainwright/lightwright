package app.plainwright.light.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookTest {
    @Test fun backToZeroIsUntouched() {
        assertTrue(Look().with(Dial.CONTRAST, 20).with(Dial.CONTRAST, 0).untouched)
        assertEquals(Look(), Look().with(Dial.CONTRAST, 20).with(Dial.CONTRAST, 0))
    }

    @Test fun staysInRangeAndPacks() {
        val l = Look().with(Dial.EXPOSURE, 900).with(Dial.TINT, -500).with(Dial.SHADOWS, 33)
        assertEquals(listOf(400, -100, 33), listOf(l[Dial.EXPOSURE], l[Dial.TINT], l[Dial.SHADOWS]))
        assertEquals(l, Look.read(l.write()))
        assertEquals(Look(), Look.read(""))
    }

    @Test fun savedLooksComeBack() {
        val saved = listOf(Saved("Lake, 5 pm", Look().with(Dial.EXPOSURE, -120).with(Dial.GRAIN, 12)), Saved("ሰላም", Look().with(Dial.TINT, 4)))
        assertEquals(saved, readSaved(write(saved)))
        assertEquals(emptyList<Saved>(), readSaved(""))
        assertEquals(listOf("ok"), readSaved("nonsense\n1,x name\n5,0 ok").map(Saved::name))
        assertEquals(0, Look().with(Dial.GRAIN, -40)[Dial.GRAIN])
    }

    @Test fun mixerAndCurvesComeBack() {
        val l = Look().with(Dial.TINT, 4).with(Mix().with(Hue.BLUE, Trait.SATURATION, -40).with(Hue.RED, Trait.HUE, 100))
            .with(Curves().with(Channel.ALL, Curve(listOf(Dot(0, 10), Dot(100, 140), Dot(255, 250)))).with(Channel.BLUE, Curve().add(128, 90).first))
        assertEquals(l, Look.read(l.write()))
        assertTrue(' ' !in l.write())
        assertEquals(listOf(Saved("My look", l)), readSaved(write(listOf(Saved("My look", l)))))
    }

    @Test fun allOfAnEditComesBack() {
        val edit = Edit(
            Look().with(Dial.EXPOSURE, 120).with(Mix().with(Hue.BLUE, Trait.HUE, 20)), Shape(1, true, 4.5f, Box(0f, 0.25f, 0.5f, 1f)),
            listOf(Mask(1, Pick.CIRCLE, Look().with(Dial.TINT, 9), Spot(0.5f, 0.25f), Spot(0.5f, 0.5f), 0.25f, 0.125f), Mask(2, Pick.GRADIENT, invert = true, from = Spot(0f, 0f), to = Spot(0f, 0.5f))),
        )
        assertEquals(edit, readEdit(writeEdit(edit)))
        assertEquals(Edit(), readEdit(writeEdit(Edit())))
        assertEquals(Edit(), readEdit("nonsense\ns 1,2"))
    }

    @Test fun masksComeBack() {
        val m = listOf(
            Mask(1, Pick.GRADIENT, Look().with(Dial.EXPOSURE, 50), Spot(0.1f, 0.2f), Spot(0.3f, 0.4f), invert = true),
            Mask(4, Pick.CIRCLE, wide = 0.2f, high = 0.1f, angle = -30f),
            Mask(5, Pick.BRUSH, strokes = listOf(Sweep(listOf(Spot(0.5f, 0.5f), Spot(0.25f, 0.75f)), 0.05f), Sweep(listOf(Spot(0.5f, 0.25f)), 0.01f, erase = true))),
        )
        val back = readMasks(writeMasks(m))
        assertEquals(m.map { listOf(it.id, it.pick, it.look, it.invert, it.strokes.map { s -> s.erase to s.spots.size }) }, back.map { listOf(it.id, it.pick, it.look, it.invert, it.strokes.map { s -> s.erase to s.spots.size }) })
        m.zip(back).forEach { (a, b) -> assertEquals(a.angle, b.angle, 0.02f); assertEquals(a.to.y, b.to.y, 0.0002f) }
        assertEquals(emptyList<Mask>(), readMasks("x\n1 2"))
    }

    @Test fun readsLikeASlider() {
        assertEquals(listOf("+1.25", "-0.05", "0"), listOf(shown(Dial.EXPOSURE, 125), shown(Dial.EXPOSURE, -5), shown(Dial.EXPOSURE, 0)))
        assertEquals(listOf("+30", "-7"), listOf(shown(Dial.TINT, 30), shown(Dial.TINT, -7)))
    }
}
