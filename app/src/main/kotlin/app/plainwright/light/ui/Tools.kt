package app.plainwright.light.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.FilterVintage
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lens
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plainwright.light.R
import app.plainwright.light.model.PRESETS
import app.plainwright.light.model.Shape
import kotlin.math.abs
import kotlin.math.roundToInt

/** The tools, as they lie next to each other at the bottom, and how much room each needs under the photo. */
enum class Tool(val title: Int, val icon: ImageVector, val height: Int) {
    PRESETS(R.string.presets, Icons.Outlined.FilterVintage, 184), LIGHT(R.string.light, Icons.Outlined.LightMode, 256), COLOUR(R.string.colour, Icons.Outlined.Palette, 256),
    EFFECTS(R.string.effects, Icons.Outlined.AutoAwesome, 256), MASKS(R.string.masks, Icons.Outlined.Lens, 256), CROP(R.string.crop, Icons.Outlined.Crop, 148),
}

/** The row under the thumb. A tap on the tool that is out puts it away again. */
@Composable
fun ToolBar(tool: Tool?, onPick: (Tool?) -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).selectableGroup()) {
        Tool.entries.forEach { t ->
            val on = t == tool
            val colour = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            Column(
                Modifier.weight(1f).height(64.dp).selectable(on, role = Role.Tab) { onPick(if (on) null else t) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Icon(t.icon, null, tint = colour)
                Text(stringResource(t.title), color = colour, style = MaterialTheme.typography.labelMedium, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

/** What every tool has in the same place: one slider or row of choices right under the photo, and the things to pick from below it. */
@Composable
private fun Panel(top: @Composable () -> Unit, strip: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) { top() }
        Box(Modifier.fillMaxWidth().height(92.dp), contentAlignment = Alignment.Center) { strip() }
    }
}

@Composable
private fun Strip(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically, content = content,
)

/** One choice: a picture or icon over its name. */
@Composable
private fun Choice(name: String, on: Boolean, onClick: () -> Unit, note: String? = null, picture: @Composable (Color) -> Unit) {
    val colour = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(
        Modifier.widthIn(min = 68.dp).height(84.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).semantics { selected = on }.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.height(30.dp), contentAlignment = Alignment.Center) { picture(colour) }
        Text(name, color = colour, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Text(note.orEmpty(), Modifier.height(14.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** The one slider: it fills from 0, and its number sets it back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OneSlider(name: String, value: Int, least: Int, most: Int = 100, onMove: (Int) -> Unit, onDone: () -> Unit, onReset: () -> Unit, text: String = if (value > 0 && least < 0) "+$value" else "$value") {
    Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val zero = maxOf(least, 0)
        Slider(
            // The last few steps before 0 count as 0, so it is easy to find again.
            value = value.toFloat(), onValueChange = { onMove(if (abs(it - zero) < (most - least) * 0.012f) zero else it.roundToInt()) }, onValueChangeFinished = onDone, valueRange = least.toFloat()..most.toFloat(),
            // At the edge of the screen, Android would take the finger for its Back gesture.
            modifier = Modifier.weight(1f).systemGestureExclusion().semantics { contentDescription = name; stateDescription = text }, track = { Track(value.toFloat(), least.toFloat(), most.toFloat()) },
        )
        val spoken = stringResource(R.string.set_back, name)
        TextButton(onClick = onReset, modifier = Modifier.width(76.dp).semantics { contentDescription = "$text, $spoken" }) { Text(text, color = MaterialTheme.colorScheme.onSurface, maxLines = 1) }
    }
}

@Composable
fun CropTool(shape: Shape, onTilt: (Float) -> Unit, onTilted: () -> Unit, onRatio: (Float?) -> Unit, onChange: (Shape) -> Unit) = Panel(
    // In tenths of a degree, so that the slider can be as fine as it is long.
    top = {
        OneSlider(
            stringResource(R.string.straighten), (shape.tilt * 10).roundToInt(), -(Shape.MAX_TILT * 10).toInt(), (Shape.MAX_TILT * 10).toInt(), onMove = { onTilt(it / 10f) }, onDone = onTilted, onReset = { onChange(shape.copy(tilt = 0f)) },
            text = stringResource(R.string.degrees, shape.tilt),
        )
    },
    strip = {
        Strip {
            Choice(stringResource(R.string.turn), false, onClick = { onChange(shape.turned()) }) { Icon(Icons.Default.Rotate90DegreesCw, null, tint = it) }
            Choice(stringResource(R.string.flip), false, onClick = { onChange(shape.flippedAcross()) }) { Icon(Icons.Default.Flip, null, tint = it) }
            Choice(stringResource(R.string.flip_over), false, onClick = { onChange(shape.flippedDown()) }) { Icon(Icons.Default.Flip, null, Modifier.rotate(90f), tint = it) }
            VerticalDivider(Modifier.height(48.dp).padding(horizontal = 6.dp))
            RATIOS.forEach { r ->
                val on = shape.ratio.let { if (it == null || r.value == null) it == r.value else abs(it - r.value) < 1e-3f }
                Choice(r.name?.let { stringResource(it) } ?: r.text, on, onClick = { onRatio(r.value) }) { colour ->
                    if (r.value == null) Icon(Icons.Outlined.CropFree, null, tint = colour)
                    else if (r.value == Shape.ORIGINAL) Icon(Icons.Outlined.Image, null, tint = colour)
                    else Canvas(Modifier.size(28.dp)) {
                        val w = size.width * minOf(1f, r.value)
                        val h = size.height * minOf(1f, 1 / r.value)
                        drawRoundRect(colour, Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h), CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx()))
                    }
                }
            }
        }
    },
)
