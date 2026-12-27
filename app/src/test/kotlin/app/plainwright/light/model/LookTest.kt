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
        assertEquals(l, Look.unpack(l.pack()))
        assertEquals(Look(), Look.unpack(IntArray(0)))
    }

    @Test fun savedLooksComeBack() {
        val saved = listOf(Saved("Lake, 5 pm", Look().with(Dial.EXPOSURE, -120).with(Dial.GRAIN, 12)), Saved("ሰላም", Look().with(Dial.TINT, 4)))
        assertEquals(saved, readSaved(write(saved)))
        assertEquals(emptyList<Saved>(), readSaved(""))
        assertEquals(listOf("ok"), readSaved("nonsense\n1,x name\n5,0 ok").map(Saved::name))
        assertEquals(0, Look().with(Dial.GRAIN, -40)[Dial.GRAIN])
    }

    @Test fun readsLikeASlider() {
        assertEquals(listOf("+1.25", "-0.05", "0"), listOf(shown(Dial.EXPOSURE, 125), shown(Dial.EXPOSURE, -5), shown(Dial.EXPOSURE, 0)))
        assertEquals(listOf("+30", "-7"), listOf(shown(Dial.TINT, 30), shown(Dial.TINT, -7)))
    }
}
