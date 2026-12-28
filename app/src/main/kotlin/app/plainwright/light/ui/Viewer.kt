package app.plainwright.light.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.plainwright.light.R
import app.plainwright.light.data.Opened
import app.plainwright.light.model.Mask
import app.plainwright.light.model.Pick
import app.plainwright.light.model.Spot
import app.plainwright.light.model.Sweep
import app.plainwright.light.model.Way
import app.plainwright.light.model.thinned
import app.plainwright.light.model.way
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.map

/** How large the brush is, and whether it takes away. The size is what it looks like under the finger, however far the photo is zoomed in. */
data class Tip(val size: Float = 40f, val erase: Boolean = false)

/** The part of a mask that a finger can drag. */
private enum class Hold { FROM, TO, WIDE, HIGH, ALL }

/**
 * The photo as it looks now. Two fingers zoom and move it. One finger held still shows the original; with a [mask] out, it drags the
 * mask's handles or paints. [onMask] gets the mask at every step, [onDone] when the finger lets go.
 */
@Composable
fun Viewer(
    picture: Picture, photo: Opened, mask: Mask?, brush: Tip, description: String,
    onMask: (Mask) -> Unit, onDone: () -> Unit, onOriginal: (Boolean) -> Unit, original: Boolean, modifier: Modifier = Modifier,
) {
    var zoom by remember(photo) { mutableFloatStateOf(1f) }
    var shift by remember(photo) { mutableStateOf(Offset.Zero) }
    var finger by remember { mutableStateOf<Offset?>(null) }
    val now by rememberUpdatedState(picture)
    val shownMask by rememberUpdatedState(mask)
    val tool by rememberUpdatedState(brush)
    val report by rememberUpdatedState(onMask)
    val done by rememberUpdatedState(onDone)
    val compare by rememberUpdatedState(onOriginal)
    val accent = MaterialTheme.colorScheme.primary
    Box(modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = description }.pointerInput(photo) {
                val screen = Size(size.width.toFloat(), size.height.toFloat())
                val pad = 8.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = shownMask
                    val area = place(now, screen, pad, zoom, shift)
                    val scale = area.width / now.now.width
                    val way = now.shape.way(photo.preview.width, photo.preview.height)
                    val long = max(photo.preview.width, photo.preview.height)
                    fun spot(p: Offset) = ((p.x - area.left) / scale to (p.y - area.top) / scale).let { (x, y) -> Spot(way.x(x, y), way.y(x, y)) }
                    val hold = if (start == null || start.pick == Pick.BRUSH) null else held(start, way.back(), area, scale, long, down.position, 30.dp.toPx())
                    val painted = ArrayList<Spot>()
                    var many = false
                    var moved = false
                    var changed = false
                    var held = false
                    while (true) {
                        // Held still for a moment: the original, until the finger lets go.
                        val event = if (start != null || many || moved || held) awaitPointerEvent() else withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis / 2) { awaitPointerEvent() }
                        if (event == null) { held = true; compare(true); continue }
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            // A second finger always means zooming; what the first one began is taken back.
                            if (!many) { many = true; compare(false); if (changed && start != null) { report(start); done(); changed = false }; finger = null }
                            val by = event.calculateZoom()
                            val middle = event.calculateCentroid(useCurrent = false)
                            val next = (zoom * by).coerceIn(1f, 8f)
                            if (middle != Offset.Unspecified) {
                                // What is between the fingers stays between them.
                                val centre = Offset(screen.width / 2, screen.height / 2)
                                shift = (middle - centre) * (1 - next / zoom) + shift * (next / zoom) + event.calculatePan()
                            }
                            zoom = next
                            shift = within(now, screen, pad, zoom, shift)
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        if (many) { event.changes.forEach { it.consume() }; continue }
                        val at = pressed[0]
                        val far = at.position - down.position
                        if (!moved && far.getDistance() < viewConfiguration.touchSlop / 2 && start?.pick != Pick.BRUSH) continue
                        if (held) continue
                        moved = true
                        if (start == null) {
                            if (zoom > 1f) { shift = within(now, screen, pad, zoom, shift + at.position - at.previousPosition) }
                        } else if (start.pick == Pick.BRUSH) {
                            finger = at.position
                            if (painted.isEmpty()) painted += spot(down.position)
                            painted += spot(at.position)
                            val radius = tool.size.dp.toPx() / 2 / scale / long
                            report(start.copy(strokes = start.strokes + Sweep(thinned(painted, radius), radius, tool.erase)))
                            changed = true
                        } else if (hold != null) {
                            report(dragged(start, hold, spot(down.position), spot(at.position)))
                            changed = true
                        }
                        at.consume()
                    }
                    if (start == null) compare(false)
                    else if (start.pick == Pick.BRUSH && !many) {
                        if (!changed) {
                            val radius = tool.size.dp.toPx() / 2 / scale / long
                            report(start.copy(strokes = start.strokes + Sweep(listOf(spot(down.position)), radius, tool.erase)))
                        }
                        changed = true
                    }
                    if (changed) done()
                    finger = null
                }
            },
        ) {
            val area = place(picture, size, 8.dp.toPx(), zoom, shift)
            val image = (if (original) picture.original else picture.now).asImageBitmap()
            drawImage(image, dstOffset = IntOffset(area.left.roundToInt(), area.top.roundToInt()), dstSize = IntSize(area.width.roundToInt(), area.height.roundToInt()), filterQuality = FilterQuality.Medium)
            if (mask != null && !original) {
                val back = picture.shape.way(photo.preview.width, photo.preview.height).back()
                handles(mask, back, area, area.width / picture.now.width, max(photo.preview.width, photo.preview.height), accent)
            }
            finger?.let { drawCircle(Color.White, brush.size.dp.toPx() / 2, it, style = Stroke(1.5.dp.toPx())) }
        }
        if (zoom > 1.01f) FilledTonalButton(onClick = { zoom = 1f; shift = Offset.Zero }, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) { Text(stringResource(R.string.whole_photo)) }
    }
}

/** Where the picture lies on the screen. */
private fun place(picture: Picture, screen: Size, pad: Float, zoom: Float, shift: Offset): Rect {
    val w = picture.now.width
    val h = picture.now.height
    val scale = min((screen.width - 2 * pad) / w, (screen.height - 2 * pad) / h).coerceAtLeast(1e-4f) * zoom
    return Rect(Offset((screen.width - w * scale) / 2 + shift.x, (screen.height - h * scale) / 2 + shift.y), Size(w * scale, h * scale))
}

/** The nearest [shift] that leaves no empty space beside a picture that is larger than the screen. */
private fun within(picture: Picture, screen: Size, pad: Float, zoom: Float, shift: Offset): Offset {
    val area = place(picture, screen, pad, zoom, Offset.Zero)
    val x = ((area.width - screen.width) / 2 + pad).coerceAtLeast(0f)
    val y = ((area.height - screen.height) / 2 + pad).coerceAtLeast(0f)
    return Offset(shift.x.coerceIn(-x, x), shift.y.coerceIn(-y, y))
}

private fun Way.on(spot: Spot, area: Rect, scale: Float) = Offset(area.left + x(spot.x, spot.y) * scale, area.top + y(spot.x, spot.y) * scale)

/** The end of a circle's half axis: the wide one, or the high one a quarter turn on. */
private fun Mask.edge(high: Boolean): Spot {
    val a = (angle + if (high) 90 else 0) * PI / 180
    val r = if (high) this.high else wide
    return Spot(from.x + (cos(a) * r).toFloat(), from.y + (sin(a) * r).toFloat())
}

/** What a finger at [at] takes hold of; far from every handle, the whole mask. */
private fun held(mask: Mask, back: Way, area: Rect, scale: Float, long: Int, at: Offset, reach: Float): Hold {
    val places = if (mask.pick == Pick.GRADIENT) listOf(Hold.FROM to mask.from, Hold.TO to mask.to) else listOf(Hold.WIDE to mask.edge(false), Hold.HIGH to mask.edge(true))
    val (hold, far) = places.map { (h, s) -> h to (back.on(s, area, scale) - at).getDistance() }.minBy { it.second }
    return if (far <= reach) hold else Hold.ALL
}

private fun dragged(mask: Mask, hold: Hold, from: Spot, to: Spot): Mask {
    val dx = to.x - from.x
    val dy = to.y - from.y
    fun Spot.moved() = Spot(x + dx, y + dy)
    val x = to.x - mask.from.x
    val y = to.y - mask.from.y
    val far = hypot(x, y).coerceIn(0.01f, 2f)
    return when (hold) {
        Hold.FROM -> mask.copy(from = mask.from.moved())
        Hold.TO -> mask.copy(to = mask.to.moved())
        Hold.ALL -> mask.copy(from = mask.from.moved(), to = mask.to.moved())
        Hold.WIDE -> mask.copy(wide = far, angle = (atan2(y, x) * 180 / PI).toFloat())
        Hold.HIGH -> mask.copy(high = far, angle = (atan2(y, x) * 180 / PI).toFloat() - 90)
    }
}

private fun DrawScope.handles(mask: Mask, back: Way, area: Rect, scale: Float, long: Int, accent: Color) {
    fun dot(at: Offset) { drawCircle(accent, 9.dp.toPx(), at); drawCircle(Color.White, 7.dp.toPx(), at) }
    fun line(a: Offset, b: Offset) { drawLine(Color.Black.copy(alpha = 0.4f), a, b, 3.dp.toPx()); drawLine(Color.White, a, b, 1.5.dp.toPx()) }
    when (mask.pick) {
        Pick.BRUSH -> {}
        Pick.GRADIENT -> {
            val a = back.on(mask.from, area, scale)
            val b = back.on(mask.to, area, scale)
            line(a, b)
            // Across the gradient, where it is full and where it ends.
            val d = b - a
            val n = Offset(-d.y, d.x).let { if (it.getDistance() > 1f) it / it.getDistance() * 60.dp.toPx() else Offset.Zero }
            line(a - n, a + n)
            line(b - n, b + n)
            dot(a)
            dot(b)
        }
        Pick.CIRCLE -> {
            val path = Path()
            for (i in 0..72) {
                val t = i * 5 * PI / 180
                val a = mask.angle * PI / 180
                val x = cos(t) * mask.wide
                val y = sin(t) * mask.high
                val p = back.on(Spot(mask.from.x + (x * cos(a) - y * sin(a)).toFloat(), mask.from.y + (x * sin(a) + y * cos(a)).toFloat()), area, scale)
                if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            drawPath(path, Color.Black.copy(alpha = 0.4f), style = Stroke(3.dp.toPx()))
            drawPath(path, Color.White, style = Stroke(1.5.dp.toPx()))
            drawCircle(Color.White, 4.dp.toPx(), back.on(mask.from, area, scale))
            dot(back.on(mask.edge(false), area, scale))
            dot(back.on(mask.edge(true), area, scale))
        }
    }
}
