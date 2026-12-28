package app.plainwright.light.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CurveTest {
    @Test fun straightChangesNothing() {
        assertArrayEquals(IntArray(256) { it }, Curve().table())
        assertArrayEquals(IntArray(256) { it }, Curve().add(100, 100).first.table())
        assertNull(Curves().tables())
    }

    @Test fun goesThroughItsPointsAndNeverTurnsBack() {
        val random = Random(5)
        repeat(200) {
            var c = Curve()
            repeat(5) { c = c.add(random.nextInt(256), random.nextInt(256)).first }
            val rising = Curve(c.dots.map { it.x }.zip(c.dots.map { it.y }.sorted()).map { (x, y) -> Dot(x, y) })
            val table = rising.table()
            rising.dots.forEach { assertEquals(it.y, table[it.x]) }
            for (i in 1..255) assertTrue("$rising", table[i] >= table[i - 1])
        }
    }

    @Test fun pointsStayInOrder() {
        val (c, i) = Curve().add(100, 50)
        assertEquals(1, i)
        assertEquals(Dot(245, 60), c.move(1, 999, 60).dots[1])
        assertEquals(1, c.add(105, 9).second)
        assertEquals(c, c.remove(0))
        assertEquals(Curve(), c.remove(1))
        var many = Curve()
        for (x in 0..255 step 12) many = many.add(x, 255 - x).first
        assertEquals(Curve.MOST, many.dots.size)
    }

    @Test fun mixerIsStrongestAtItsColour() {
        val w = Mix().with(Hue.GREEN, Trait.HUE, 100).wheel(Trait.HUE)
        assertEquals(1f, w[142], 0.001f)
        assertEquals(0f, w[110], 0.001f)
        assertTrue(w[150] > w[170])
        assertEquals(0f, w[20], 0f)
        val red = Mix().with(Hue.RED, Trait.HUE, 100).wheel(Trait.HUE)
        assertTrue(red[0] > 0.1f && red[359] > 0.1f)
    }
}
