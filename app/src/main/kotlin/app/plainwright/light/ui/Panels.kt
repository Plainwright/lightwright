package app.plainwright.light.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush as Fill
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plainwright.light.R
import app.plainwright.light.image.GRADES
import app.plainwright.light.image.auto
import app.plainwright.light.model.Channel
import app.plainwright.light.model.Curve
import app.plainwright.light.model.Dial
import app.plainwright.light.model.Group
import app.plainwright.light.model.Hue
import app.plainwright.light.model.LOCAL
import app.plainwright.light.model.Look
import app.plainwright.light.model.MOST_MASKS
import app.plainwright.light.model.Mix
import app.plainwright.light.model.PRESETS
import app.plainwright.light.model.Pick
import app.plainwright.light.model.Saved
import app.plainwright.light.model.Shape
import app.plainwright.light.model.Trait
import app.plainwright.light.model.shown
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The pages of one tool, side by side: which one is out, and the way to the others. */
@Composable
private fun RowScope.Pages(names: List<Int>, on: Int, onPick: (Int) -> Unit) = Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    names.forEachIndexed { i, name -> FilterChip(i == on, onClick = { onPick(i) }, label = { Text(stringResource(name)) }) }
}

/** Light: the sliders with Auto, and the curve. */
@Composable
fun LightTool(state: EditorState, model: EditorViewModel) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Pages(listOf(R.string.sliders, R.string.curve), page) { page = it }
            if (page == 0) FilledTonalButton(onClick = model::auto) {
                Icon(Icons.Default.AutoFixHigh, null, Modifier.padding(end = 8.dp).size(18.dp))
                Text(stringResource(R.string.auto))
            }
        }
        if (page == 1) CurvePanel(state, model) else Dials(Group.LIGHT, state, model)
    }
}

/** Colour: the sliders for all of it, the mixer for one colour at a time, and grading for the dark and the light parts. */
@Composable
fun ColourTool(state: EditorState, model: EditorViewModel) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Pages(listOf(R.string.all_colours, R.string.mixer, R.string.grading), page) { page = it } }
        when (page) { 1 -> Mixer(state, model); 2 -> Grading(state, model); else -> Dials(Group.COLOUR, state, model) }
    }
}

/** Effects for the whole photo, and detail: noise and sharpness. */
@Composable
fun EffectsTool(state: EditorState, model: EditorViewModel) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Pages(listOf(R.string.effects, R.string.detail), page) { page = it } }
        Dials(if (page == 1) Group.DETAIL else Group.EFFECTS, state, model)
    }
}

/** A tint of its own for the shadows, the middle tones and the highlights. */
@Composable
private fun Grading(state: EditorState, model: EditorViewModel) {
    var zone by rememberSaveable { mutableIntStateOf(0) }
    val (hue, much) = GRADES[zone]
    val look = state.look
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.shadows, R.string.middle_tones, R.string.highlights).forEachIndexed { i, name ->
                val (h, m) = GRADES[i]
                FilterChip(
                    i == zone, onClick = { zone = i }, label = { Text(stringResource(name)) },
                    leadingIcon = if (look[m] == 0) null else { { Box(Modifier.size(14.dp).background(wheel(look[h]), CircleShape)) } },
                )
            }
        }
        SliderRow(
            stringResource(R.string.hue), look[hue], 0, hue.most, shown(hue, look[hue]),
            // A hue alone can't be seen: the first one that is picked comes with some strength.
            onMove = { model.live(look.with(hue, it).let { l -> if (l[much] == 0) l.with(much, 30) else l }) }, onDone = model::settle, onReset = { model.change(look.with(hue, 0)) }, colours = WHEEL,
        )
        SliderRow(stringResource(R.string.strength), look[much], 0, much.most, shown(much, look[much]), onMove = { model.live(look.with(much, it)) }, onDone = model::settle, onReset = { model.change(look.with(much, 0)) })
        val own = GRADES.flatMap { it.toList() }
        TextButton(onClick = { model.change(own.fold(look) { l, dial -> l.with(dial, 0) }) }, enabled = own.any { look[it] != 0 }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.reset)) }
    }
}

/** About the colour that a hue of OkLab, in degrees, has on a screen. */
private fun wheel(degrees: Int): Color {
    val angle = degrees * PI.toFloat() / 180
    return Color(0.72f, 0.13f * cos(angle), 0.13f * sin(angle), 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

private val WHEEL = List(25) { wheel(it * 15) }

/** The sliders of one group. */
@Composable
fun Dials(group: Group, state: EditorState, model: EditorViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Dial.entries.filter { it.group == group }.forEach { dial ->
            DialRow(dial, state.look[dial], onMove = { model.live(state.look.with(dial, it)) }, onDone = model::settle, onReset = { model.change(state.look.with(dial, 0)) })
        }
        val own = Dial.entries.filter { it.group == group }
        TextButton(onClick = { model.change(own.fold(state.look) { look, dial -> look.with(dial, 0) }) }, enabled = own.any { state.look[it] != 0 }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.reset)) }
    }
}

@Composable
private fun DialRow(dial: Dial, value: Int, onMove: (Int) -> Unit, onDone: () -> Unit, onReset: () -> Unit) =
    SliderRow(stringResource(NAMES.getValue(dial)), value, dial.least, dial.most, shown(dial, value), onMove, onDone, onReset)

/** The colour mixer: pick a colour, and change only that one. */
@Composable
fun Mixer(state: EditorState, model: EditorViewModel) {
    var hue by rememberSaveable { mutableStateOf(Hue.RED) }
    val mix = state.look.mix
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Hue.entries.forEach { h ->
                val name = stringResource(HUES.getValue(h).first)
                val on = h == hue
                Box(
                    Modifier.weight(1f).height(44.dp).clickable(role = Role.RadioButton) { hue = h }.semantics { contentDescription = name; selected = on },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(if (on) 34.dp else 26.dp).background(HUES.getValue(h).second, CircleShape).border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape))
                }
            }
        }
        Trait.entries.forEach { trait ->
            val value = mix[hue, trait]
            SliderRow(
                stringResource(when (trait) { Trait.HUE -> R.string.hue; Trait.SATURATION -> R.string.saturation; Trait.LIGHTNESS -> R.string.lightness }), value, -100, 100, if (value > 0) "+$value" else "$value",
                onMove = { model.live(state.look.with(mix.with(hue, trait, it))) }, onDone = model::settle, onReset = { model.change(state.look.with(mix.with(hue, trait, 0))) },
            )
        }
        TextButton(onClick = { model.change(state.look.with(Mix())) }, enabled = !mix.untouched, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.reset)) }
    }
}

private val HUES = mapOf(
    Hue.RED to (R.string.red to Color(0xFFE0342B)), Hue.ORANGE to (R.string.orange to Color(0xFFF08A24)), Hue.YELLOW to (R.string.yellow to Color(0xFFF2D024)), Hue.GREEN to (R.string.green to Color(0xFF3FA535)),
    Hue.AQUA to (R.string.aqua to Color(0xFF2BB8B8)), Hue.BLUE to (R.string.blue to Color(0xFF2F6BE0)), Hue.PURPLE to (R.string.purple to Color(0xFF8A45E0)), Hue.MAGENTA to (R.string.magenta to Color(0xFFD63FB4)),
)

/** The curve: dark on the left and light on the right. A tap adds a point, a drag moves it, and a drag out of the square takes it away. */
@Composable
fun CurvePanel(state: EditorState, model: EditorViewModel) {
    var channel by rememberSaveable { mutableStateOf(Channel.ALL) }
    val curves = state.look.curves
    val curve = curves[channel]
    val look by rememberUpdatedState(state.look)
    val spoken = stringResource(R.string.curve_help)
    val line = MaterialTheme.colorScheme.onSurface
    val colour = when (channel) { Channel.ALL -> line; Channel.RED -> Color(0xFFE0554B); Channel.GREEN -> Color(0xFF4FB545); Channel.BLUE -> Color(0xFF4F86F0) }
    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Canvas(
            Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true).semantics { contentDescription = spoken }.pointerInput(channel) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun x(p: Offset) = (p.x / size.width * 255).roundToInt()
                    fun y(p: Offset) = (255 - p.y / size.height * 255).roundToInt()
                    val before = look.curves
                    val old = before[channel]
                    // A point close to the finger, else a new one.
                    val near = old.dots.indices.minBy { hypot((old.dots[it].x - x(down.position)).toFloat(), (old.dots[it].y - y(down.position)).toFloat()) }
                    val close = hypot((old.dots[near].x - x(down.position)).toFloat(), (old.dots[near].y - y(down.position)).toFloat()) < 28
                    val (first, i) = if (close) old to near else old.add(x(down.position), y(down.position))
                    var next = if (close) first else first.move(i, x(down.position), y(down.position))
                    model.live(look.with(before.with(channel, next)))
                    while (true) {
                        val event = awaitPointerEvent()
                        val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!finger.pressed) break
                        finger.consume()
                        val p = finger.position
                        val out = 36.dp.toPx()
                        val gone = p.x < -out || p.y < -out || p.x > size.width + out || p.y > size.height + out
                        next = if (gone) first.remove(i) else first.move(i, x(p), y(p))
                        model.live(look.with(before.with(channel, next)))
                    }
                    model.settle()
                }
            },
        ) {
            val grid = line.copy(alpha = 0.15f)
            for (i in 0..4) {
                drawLine(grid, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height))
                drawLine(grid, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4))
            }
            drawLine(grid, Offset(0f, size.height), Offset(size.width, 0f))
            fun at(x: Float, y: Float) = Offset(size.width * x / 255, size.height * (1 - y / 255))
            val table = curve.table()
            val path = Path()
            table.forEachIndexed { x, y -> at(x.toFloat(), y.toFloat()).let { if (x == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
            drawPath(path, colour, style = Stroke(2.5.dp.toPx()))
            curve.dots.forEach { drawCircle(colour, 6.dp.toPx(), at(it.x.toFloat(), it.y.toFloat())) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Channel.entries.forEach { c ->
                    FilterChip(c == channel, onClick = { channel = c }, label = { Text(stringResource(when (c) { Channel.ALL -> R.string.all; Channel.RED -> R.string.red; Channel.GREEN -> R.string.green; Channel.BLUE -> R.string.blue })) })
                }
            }
            Text(spoken, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { model.change(state.look.with(curves.with(channel, Curve()))) }, enabled = !curve.straight) { Text(stringResource(R.string.reset)) }
        }
    }
}

/** The masks: which there are, new ones, and the sliders of the one that is picked. */
@Composable
fun Masks(state: EditorState, model: EditorViewModel, brush: Tip, onBrush: (Tip) -> Unit) {
    val mask = state.mask
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            state.masks.forEach { m ->
                val same = state.masks.filter { it.pick == m.pick }
                val name = stringResource(PICKS.getValue(m.pick).first) + if (same.size > 1) " ${same.indexOf(m) + 1}" else ""
                FilterChip(m.id == state.picked, onClick = { model.pick(if (m.id == state.picked) null else m.id) }, label = { Text(name) }, leadingIcon = { Icon(PICKS.getValue(m.pick).second, null, Modifier.size(18.dp)) })
            }
            if (mask == null && state.masks.size < MOST_MASKS) Pick.entries.forEach { p ->
                OutlinedButton(onClick = { model.addMask(p) }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("+ " + stringResource(PICKS.getValue(p).first)) }
            }
        }
        if (mask == null) {
            Text(stringResource(if (state.masks.isEmpty()) R.string.masks_help else R.string.masks_pick), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (mask.pick == Pick.BRUSH) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!brush.erase, onClick = { onBrush(brush.copy(erase = false)) }, label = { Text(stringResource(R.string.paint)) })
                    FilterChip(brush.erase, onClick = { onBrush(brush.copy(erase = true)) }, label = { Text(stringResource(R.string.erase)) })
                }
                SliderRow(stringResource(R.string.brush_size), brush.size.roundToInt(), 8, 120, brush.size.roundToInt().toString(), onMove = { onBrush(brush.copy(size = it.toFloat())) }, onDone = {}, onReset = { onBrush(brush.copy(size = 40f)) }, zero = 8)
            }
            LOCAL.forEach { dial ->
                DialRow(dial, mask.look[dial], onMove = { model.live(mask.copy(look = mask.look.with(dial, it)), placing = false) }, onDone = model::settle, onReset = { model.change(mask.copy(look = mask.look.with(dial, 0))) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(mask.invert, onClick = { model.change(mask.copy(invert = !mask.invert)) }, label = { Text(stringResource(R.string.invert)) })
                TextButton(onClick = { model.removeMask(mask) }) { Text(stringResource(R.string.delete_mask)) }
            }
        }
    }
}

private val PICKS = mapOf(Pick.GRADIENT to (R.string.gradient to Icons.Default.Gradient), Pick.CIRCLE to (R.string.circle to Icons.Outlined.Circle), Pick.BRUSH to (R.string.brush to Icons.Default.Brush))

/** One slider: its name, the track that fills from [zero], and its number, which sets it back when tapped. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SliderRow(name: String, value: Int, least: Int, most: Int, text: String, onMove: (Int) -> Unit, onDone: () -> Unit, onReset: () -> Unit, zero: Int = 0, colours: List<Color>? = null) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(104.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        Slider(
            value = value.toFloat(),
            // The last few steps before the middle count as the middle, so 0 is easy to find again.
            onValueChange = { onMove(if (abs(it - zero) < (most - zero) * 0.02f) zero else it.roundToInt()) },
            onValueChangeFinished = onDone, valueRange = least.toFloat()..most.toFloat(),
            modifier = Modifier.weight(1f).semantics { contentDescription = name; stateDescription = text },
            track = {
                if (colours == null) Track(value.toFloat(), least.toFloat(), most.toFloat(), zero.toFloat())
                else Box(Modifier.fillMaxWidth().height(10.dp).background(Fill.horizontalGradient(colours), CircleShape))
            },
        )
        val spoken = stringResource(R.string.set_back, name)
        // Brown on black is hard to read as small as this.
        TextButton(onClick = onReset, enabled = value != zero, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface), modifier = Modifier.width(72.dp).semantics { if (value != zero) contentDescription = spoken }) {
            Text(text, maxLines = 1, textAlign = TextAlign.End)
        }
    }
}

/** The photo in every look, small: the ones someone saved first, then the app's own. */
@Composable
fun Presets(state: EditorState, model: EditorViewModel, onKeep: () -> Unit) {
    val kept by model.kept.collectAsStateWithLifecycle()
    val looks = remember(kept) { listOf(Look()) + kept.map(Saved::look) + PRESETS.map { it.second } }
    var deleting by remember { mutableStateOf<Saved?>(null) }
    val samples by remember(looks) { model.samples(looks) }.collectAsStateWithLifecycle(emptyMap())
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Sample(stringResource(R.string.original), samples[Look()], state.look.untouched, onForget = null) { model.change(Look()) } }
            items(kept, key = Saved::name) { s -> Sample(s.name, samples[s.look], state.look == s.look, onForget = { deleting = s }) { model.change(s.look) } }
            items(PRESETS, key = { it.first }) { (name, look) -> Sample(stringResource(name), samples[look], state.look == look, onForget = null) { model.change(look) } }
        }
        val copied by model.copied.collectAsStateWithLifecycle()
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            TextButton(onClick = onKeep, enabled = !state.look.untouched) { Text(stringResource(R.string.save_look)) }
            TextButton(onClick = model::copyLook, enabled = !state.look.untouched && state.look != copied) { Text(stringResource(R.string.copy_look)) }
            TextButton(onClick = { copied?.let(model::change) }, enabled = copied != null && copied != state.look) { Text(stringResource(R.string.paste_look)) }
            // Saving many files without asking for a place each time needs Android's own gallery folder.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val many = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { model.useOn(it) }
                TextButton(onClick = { many.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !state.look.untouched) { Text(stringResource(R.string.use_on_many)) }
            }
        }
    }
    deleting?.let { saved ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.forget_title)) },
            text = { Text(stringResource(R.string.forget_body, saved.name)) },
            confirmButton = { TextButton(onClick = { deleting = null; model.forget(saved) }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Sample(name: String, picture: ImageBitmap?, on: Boolean, onForget: (() -> Unit)?, onClick: () -> Unit) {
    Column(Modifier.width(96.dp).clip(MaterialTheme.shapes.small).clickable(onClick = onClick).semantics { selected = on }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainer).border(if (on) 3.dp else 0.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, MaterialTheme.shapes.small)) {
            if (picture != null) Image(picture, null, Modifier.fillMaxSize().padding(if (on) 3.dp else 0.dp), contentScale = ContentScale.Crop)
            if (onForget != null) IconButton(onClick = onForget, modifier = Modifier.align(Alignment.TopEnd).size(36.dp)) {
                Icon(Icons.Default.Close, stringResource(R.string.forget_look, name), Modifier.size(20.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(3.dp), tint = Color.White)
            }
        }
        Text(name, Modifier.padding(vertical = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
    }
}

/** A track that fills from [zero], wherever that lies on it. */
@Composable
fun Track(value: Float, least: Float, most: Float, zero: Float = 0f) {
    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)
    Canvas(Modifier.fillMaxWidth().height(4.dp)) {
        val y = size.height / 2
        val at = { v: Float -> size.width * (v - least) / (most - least) }
        drawLine(off, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
        drawLine(on, Offset(at(zero), y), Offset(at(value), y), size.height)
    }
}

private val NAMES = mapOf(
    Dial.EXPOSURE to R.string.exposure, Dial.CONTRAST to R.string.contrast, Dial.HIGHLIGHTS to R.string.highlights,
    Dial.SHADOWS to R.string.shadows, Dial.WHITES to R.string.whites, Dial.BLACKS to R.string.blacks,
    Dial.TEMPERATURE to R.string.temperature, Dial.TINT to R.string.tint, Dial.VIBRANCE to R.string.vibrance, Dial.SATURATION to R.string.saturation,
    Dial.CLARITY to R.string.clarity, Dial.VIGNETTE to R.string.vignette, Dial.GRAIN to R.string.grain,
    Dial.SHARPEN to R.string.sharpen, Dial.NOISE to R.string.noise, Dial.COLOUR_NOISE to R.string.colour_noise,
)

class Ratio(val name: Int?, val text: String, val value: Float?)

val RATIOS = listOf(
    Ratio(R.string.free, "", null), Ratio(R.string.original, "", Shape.ORIGINAL), Ratio(null, "1:1", 1f),
    Ratio(null, "4:5", 4 / 5f), Ratio(null, "9:16", 9 / 16f), Ratio(null, "16:9", 16 / 9f), Ratio(null, "3:4", 3 / 4f), Ratio(null, "4:3", 4 / 3f),
    Ratio(null, "2:3", 2 / 3f), Ratio(null, "3:2", 3 / 2f), Ratio(null, "5:4", 5 / 4f),
)
