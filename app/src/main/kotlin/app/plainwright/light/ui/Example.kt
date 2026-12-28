package app.plainwright.light.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import kotlin.math.sin

/** What the app does, in one drawing: a picture whose dark half was opened up with a mask. */
@Composable
fun Example(modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier.fillMaxWidth().aspectRatio(4 / 3f).clip(MaterialTheme.shapes.extraLarge)) {
        hills(EVENING)
        val centre = Offset(size.width * 0.3f, size.height * 0.72f)
        val wide = size.width * 0.27f
        val high = size.height * 0.24f
        clipPath(Path().apply { addOval(Rect(centre.x - wide, centre.y - high, centre.x + wide, centre.y + high)) }) { hills(LIT) }
        drawOval(Color.White, Offset(centre.x - wide, centre.y - high), Size(2 * wide, 2 * high), style = Stroke(2.dp.toPx()))
        for (p in listOf(Offset(centre.x + wide, centre.y), Offset(centre.x, centre.y - high))) {
            drawCircle(accent, 9.dp.toPx(), p)
            drawCircle(Color.White, 7.dp.toPx(), p)
        }
    }
}

private val EVENING = listOf(0xFF33508A, 0xFFF0A878, 0xFFFFE3A8, 0xFF4A5A78, 0xFF24433F, 0xFF152A1C, 0xFF6E2A22, 0xFF2A1B17).map { Color(it) }
private val LIT = listOf(0xFF33508A, 0xFFF0A878, 0xFFFFE3A8, 0xFF7C8FAE, 0xFF4E8A78, 0xFF3F7D46, 0xFFE0563F, 0xFF6B4437).map { Color(it) }

/** Hills, a low sun and a house, drawn in [colours]: sky, sky above the hills, sun, three hills, wall and roof. */
private fun DrawScope.hills(colours: List<Color>) {
    val w = size.width
    val h = size.height
    drawRect(Brush.verticalGradient(listOf(colours[0], colours[1]), 0f, h * 0.65f))
    drawCircle(Brush.radialGradient(listOf(colours[2].copy(alpha = 0.7f), Color.Transparent), Offset(w * 0.72f, h * 0.34f), w * 0.2f), w * 0.2f, Offset(w * 0.72f, h * 0.34f))
    drawCircle(colours[2], w * 0.055f, Offset(w * 0.72f, h * 0.34f))
    for (k in 0..2) {
        val path = Path()
        path.moveTo(0f, h)
        for (i in 0..60) {
            val x = w * i / 60
            val a = i / 60f * (9f - 1.6f * k) + k * 1.3f
            path.lineTo(x, h * (0.5f + 0.13f * k) - h * (0.1f - 0.02f * k) * sin(a) - h * 0.04f * sin(a * 2.6f))
        }
        path.lineTo(w, h)
        path.close()
        drawPath(path, colours[3 + k])
    }
    val x = w * 0.22f
    val y = h * 0.84f
    val s = w * 0.1f
    drawRect(colours[6], Offset(x, y - s * 0.8f), Size(s, s * 0.8f))
    drawPath(Path().apply { moveTo(x - s * 0.15f, y - s * 0.8f); lineTo(x + s / 2, y - s * 1.4f); lineTo(x + s * 1.15f, y - s * 0.8f); close() }, colours[7])
}
