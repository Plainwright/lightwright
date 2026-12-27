package app.plainwright.light.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plainwright.light.R
import app.plainwright.light.data.Pictures
import app.plainwright.light.model.Dial
import app.plainwright.light.model.Group
import app.plainwright.light.model.Look
import app.plainwright.light.model.shown
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun LightScreen(model: EditorViewModel, onAbout: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val bar = remember { SnackbarHostState() }
    val view = stringResource(R.string.view)
    LaunchedEffect(model) {
        model.events.collect { event ->
            when (event) {
                is Event.Share -> context.startActivity(event.intent)
                is Event.Message -> {
                    val seen = bar.showSnackbar(resources.getString(event.text), event.picture?.let { view }, duration = SnackbarDuration.Short)
                    if (seen == SnackbarResult.ActionPerformed) event.picture?.let { show(context, it) }
                }
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { model.open(it) } }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    if (state.photo == null) Home(state.opening, bar, choose, onAbout) else Editor(state, model, bar)
}

private fun show(context: android.content.Context, picture: Uri) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(picture, context.contentResolver.getType(picture)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: ActivityNotFoundException) {
        // No gallery on this phone: the copy is saved all the same.
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(opening: Boolean, bar: SnackbarHostState, onOpen: () -> Unit, onAbout: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.ExtraBold) },
                actions = { TextButton(onClick = onAbout) { Text(stringResource(R.string.about)) } },
            )
        },
        snackbarHost = { SnackbarHost(bar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (opening) {
                CircularProgressIndicator()
            } else {
                Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(stringResource(R.string.home_body), Modifier.padding(top = 8.dp, bottom = 24.dp).widthIn(max = 420.dp), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Button(onClick = onOpen, modifier = Modifier.height(56.dp)) {
                    Icon(Icons.Default.AddPhotoAlternate, null, Modifier.padding(end = 10.dp))
                    Text(stringResource(R.string.open_photo), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Editor(state: EditorState, model: EditorViewModel, bar: SnackbarHostState) {
    val photo = state.photo ?: return
    val picture by model.picture.collectAsStateWithLifecycle()
    var leaving by rememberSaveable { mutableStateOf(false) }
    var group by rememberSaveable { mutableStateOf(Group.LIGHT) }
    var original by remember(photo) { mutableStateOf(false) }
    val before = remember(photo) { photo.preview.asImageBitmap() }
    val leave = { if (state.unsaved) leaving = true else model.close() }
    BackHandler(onBack = leave)
    val type = Pictures.type(photo.preview)
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri -> uri?.let { model.save(it) } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(onClick = model::undo, enabled = state.looks.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
                    IconButton(onClick = model::redo, enabled = state.looks.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo)) }
                    IconButton(onClick = { model.share() }, enabled = !state.working) { Icon(Icons.Outlined.Share, stringResource(R.string.share)) }
                    Button(
                        onClick = { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) model.save() else place.launch(Pictures.copyName(photo.name, type)) },
                        enabled = !state.working, modifier = Modifier.padding(horizontal = 8.dp),
                    ) { Text(stringResource(R.string.save_copy), fontWeight = FontWeight.Bold) }
                },
            )
        },
        snackbarHost = { SnackbarHost(bar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Box(
                Modifier.weight(1f).fillMaxWidth().background(Color(0xFF11100D)).pointerInput(photo) {
                    detectTapGestures(onPress = { original = true; tryAwaitRelease(); original = false })
                },
                contentAlignment = Alignment.Center,
            ) {
                val image = if (original) before else picture?.image ?: before
                // The same bitmaps are drawn into again and again; the key makes this one count as new.
                key(picture?.turn, original) {
                    Image(image, stringResource(R.string.photo_is, photo.name), Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
                }
                Text(
                    stringResource(if (original) R.string.original else R.string.hold_for_original),
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).background(Color.Black.copy(alpha = 0.45f), MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 2.dp),
                    color = Color.White, style = MaterialTheme.typography.labelSmall,
                )
                if (state.working || state.opening) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PrimaryTabRow(selectedTabIndex = group.ordinal, modifier = Modifier.weight(1f)) {
                    Tab(group == Group.LIGHT, onClick = { group = Group.LIGHT }, text = { Text(stringResource(R.string.light)) })
                    Tab(group == Group.COLOUR, onClick = { group = Group.COLOUR }, text = { Text(stringResource(R.string.colour)) })
                }
                TextButton(onClick = { model.change(Look()) }, enabled = !state.looks.now.untouched) { Text(stringResource(R.string.reset)) }
            }
            Column(Modifier.fillMaxWidth().height(252.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
                Dial.entries.filter { it.group == group }.forEach { dial ->
                    DialRow(dial, state.look[dial], onMove = { model.live(state.look.with(dial, it)) }, onDone = { model.change(model.state.value.look) }, onReset = { model.change(state.look.with(dial, 0)) })
                }
            }
        }
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text(stringResource(R.string.leave_title)) },
        text = { Text(stringResource(R.string.leave_body)) },
        confirmButton = { TextButton(onClick = { leaving = false; model.close() }) { Text(stringResource(R.string.leave)) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text(stringResource(R.string.keep_editing)) } },
    )
}

/** One slider: its name, the track that fills from the middle, and its number, which sets it back to 0 when tapped. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialRow(dial: Dial, value: Int, onMove: (Int) -> Unit, onDone: () -> Unit, onReset: () -> Unit) {
    val name = stringResource(NAMES.getValue(dial))
    val most = dial.most.toFloat()
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(104.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        val on = MaterialTheme.colorScheme.primary
        val off = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)
        Slider(
            value = value.toFloat(),
            // The last few steps before the middle count as the middle, so 0 is easy to find again.
            onValueChange = { onMove(if (abs(it) < most * 0.02f) 0 else it.roundToInt()) },
            onValueChangeFinished = onDone, valueRange = -most..most,
            modifier = Modifier.weight(1f).semantics { contentDescription = name },
            track = {
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    val y = size.height / 2
                    val middle = size.width / 2
                    drawLine(off, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
                    drawLine(on, Offset(middle, y), Offset(middle + middle * value / most, y), size.height)
                }
            },
        )
        val spoken = stringResource(R.string.set_back, name)
        TextButton(onClick = onReset, enabled = value != 0, modifier = Modifier.width(72.dp).semantics { if (value != 0) contentDescription = spoken }) {
            Text(shown(dial, value), maxLines = 1, textAlign = TextAlign.End)
        }
    }
}

private val NAMES = mapOf(
    Dial.EXPOSURE to R.string.exposure, Dial.CONTRAST to R.string.contrast, Dial.HIGHLIGHTS to R.string.highlights,
    Dial.SHADOWS to R.string.shadows, Dial.WHITES to R.string.whites, Dial.BLACKS to R.string.blacks,
    Dial.TEMPERATURE to R.string.temperature, Dial.TINT to R.string.tint, Dial.VIBRANCE to R.string.vibrance, Dial.SATURATION to R.string.saturation,
)
