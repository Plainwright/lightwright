package app.plainwright.light.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plainwright.common.theme.PlainwrightColors
import app.plainwright.common.theme.PlainwrightTheme
import app.plainwright.light.LightBrownInTheDark
import app.plainwright.light.R
import app.plainwright.light.data.Pictures
import app.plainwright.light.data.Work
import app.plainwright.light.image.pixels
import app.plainwright.light.model.PRESETS
import app.plainwright.light.model.Pick
import app.plainwright.light.model.Shape
import app.plainwright.light.model.Side
import app.plainwright.light.model.shown
import kotlinx.coroutines.launch

@Composable
fun LightScreen(model: EditorViewModel, onAbout: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val bar = remember { SnackbarHostState() }
    val view = stringResource(R.string.view)
    val works by model.shelf.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    // A photo that came from the gallery goes back there.
    val leave = {
        val back = model.outside
        model.close()
        if (back) activity?.finish()
    }
    LaunchedEffect(model) {
        model.events.collect { event ->
            when (event) {
                is Event.Share -> context.startActivity(event.intent)
                is Event.Count -> bar.showSnackbar(resources.getQuantityString(R.plurals.batch_done, event.of, event.saved, event.of), duration = SnackbarDuration.Long)
                is Event.Message -> {
                    val seen = bar.showSnackbar(resources.getString(event.text), event.picture?.let { view }, duration = SnackbarDuration.Short)
                    if (seen == SnackbarResult.ActionPerformed) event.picture?.let { show(context, it) }
                }
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { model.open(it) } }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    // Not every phone's gallery shows RAW photos, and some apps give their files no type at all.
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { model.open(it) } }
    val browse = { file.launch(arrayOf("image/*", "application/octet-stream")) }
    if (state.photo == null) Home(state.opening, works, model, bar, choose, browse, onAbout) else Darkroom { Editor(state, model, bar, leave) }
}

/** The way to something new, and everything someone worked on, the last changed first. */
@Composable
private fun YourWork(works: List<Work>, model: EditorViewModel, padding: PaddingValues, buttons: @Composable () -> Unit) {
    var deleting by remember { mutableStateOf<Work?>(null) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp), modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { buttons() }
        item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.your_work), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        items(works, key = Work::id) { work ->
            val picture by produceState<ImageBitmap?>(null, work.id, work.changedAt) { value = model.small(work)?.asImageBitmap() }
            var menu by remember { mutableStateOf(false) }
            Column(Modifier.clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).clickable { model.reopen(work) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color(0xFF11100D)), contentAlignment = Alignment.Center) {
                    picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(work.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        val now = System.currentTimeMillis()
                        Text(if (now - work.changedAt < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.just_now) else DateUtils.getRelativeTimeSpanString(work.changedAt, now, DateUtils.MINUTE_IN_MILLIS).toString(), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more_for, work.name)) }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) { DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { menu = false; deleting = work }) }
                    }
                }
            }
        }
    }
    deleting?.let { work ->
        AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.delete_work)) }, text = { Text(stringResource(R.string.delete_work_body)) },
            confirmButton = { TextButton(onClick = { deleting = null; model.delete(work) }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Dark in every mode: next to a bright screen, no photo looks as it is. */
@Composable
private fun Darkroom(content: @Composable () -> Unit) {
    val window = LocalActivity.current?.window
    val light = !isSystemInDarkTheme()
    DisposableEffect(window, light) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            bars?.isAppearanceLightStatusBars = light
            bars?.isAppearanceLightNavigationBars = light
        }
    }
    PlainwrightTheme(accent = LightBrownInTheDark, onAccent = PlainwrightColors.Ink, darkTheme = true, content = content)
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
private fun Home(opening: Boolean, works: List<Work>?, model: EditorViewModel, bar: SnackbarHostState, onOpen: () -> Unit, onFile: () -> Unit, onAbout: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.ExtraBold) },
                actions = { TextButton(onClick = onAbout) { Text(stringResource(R.string.about)) } },
            )
        },
        snackbarHost = { SnackbarHost(bar) },
    ) { padding ->
        val list = works
        if (opening || list == null) Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else if (list.isNotEmpty()) YourWork(list, model, padding) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onOpen, modifier = Modifier.weight(1f).height(60.dp), shape = MaterialTheme.shapes.large) {
                    Icon(Icons.Default.AddPhotoAlternate, null, Modifier.padding(end = 10.dp))
                    Text(stringResource(R.string.open_photo), fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = onFile, modifier = Modifier.height(60.dp), shape = MaterialTheme.shapes.large) { Text(stringResource(R.string.open_raw), fontWeight = FontWeight.Bold) }
            }
        } else BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth > maxHeight
            val words = @Composable {
                Column(Modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                    Text(stringResource(R.string.home_body), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().height(60.dp), shape = MaterialTheme.shapes.large) {
                        Icon(Icons.Default.AddPhotoAlternate, null, Modifier.padding(end = 12.dp))
                        Text(stringResource(R.string.open_photo), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = onFile, modifier = Modifier.fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.large) { Text(stringResource(R.string.open_raw), fontWeight = FontWeight.Bold) }
                    Text(stringResource(R.string.home_promise), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                Example(Modifier.weight(1f))
                Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { words() }
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Example(Modifier.widthIn(max = 460.dp))
                words()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Editor(state: EditorState, model: EditorViewModel, bar: SnackbarHostState, onLeave: () -> Unit) {
    val photo = state.photo ?: return
    val picture by model.picture.collectAsStateWithLifecycle()
    var naming by rememberSaveable { mutableStateOf(false) }
    // None at first, so that the photo is as large as it can be.
    var tool by rememberSaveable { mutableStateOf<Tool?>(null) }
    var original by remember(photo) { mutableStateOf(false) }
    var brush by remember { mutableStateOf(Tip()) }
    val batch by model.batch.collectAsStateWithLifecycle()
    var sharing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var side by rememberSaveable { mutableStateOf<Int?>(null) }
    // The tilt under the finger; NaN when its slider is at rest.
    var tilting by remember(photo) { mutableFloatStateOf(Float.NaN) }
    LaunchedEffect(tool, photo) {
        model.crop(tool == Tool.CROP)
        if (tool != Tool.MASKS) model.pick(null)
    }
    // One step back at a time: the picked mask, then the tool, then the photo.
    BackHandler { if (state.mask != null) model.pick(null) else if (tool != null) tool = null else onLeave() }
    val type = Pictures.type(photo.preview)
    val place = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri -> uri?.let { model.save(side, it) } }
    val save = { most: Int? ->
        side = most
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) model.save(most) else place.launch(Pictures.copyName(photo.name, type))
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (photo.raw != null) Text(
                        "RAW", Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 3.dp),
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = { IconButton(onClick = onLeave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton(onClick = model::undo, enabled = state.edits.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
                    IconButton(onClick = model::redo, enabled = state.edits.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo)) }
                    val (_, _, w, h) = state.shape.pixels(photo.width, photo.height)
                    // With no smaller size to offer, there is nothing to ask.
                    val ask = Side.entries.any { it.most < maxOf(w, h) }
                    Box {
                        IconButton(onClick = { if (ask) sharing = true else model.share(null) }, enabled = !state.working) { Icon(Icons.Outlined.Share, stringResource(R.string.share)) }
                        SizeMenu(sharing, w, h, onClose = { sharing = false }) { model.share(it) }
                    }
                    Box(Modifier.padding(horizontal = 8.dp)) {
                        Button(onClick = { if (ask) saving = true else save(null) }, enabled = !state.working) { Text(stringResource(R.string.save), fontWeight = FontWeight.Bold) }
                        SizeMenu(saving, w, h, onClose = { saving = false }) { save(it) }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(bar) },
    ) { padding ->
        val shape = if (tilting.isNaN()) state.shape else state.shape.copy(tilt = tilting)
        Split(
            Modifier.fillMaxSize().padding(padding),
            picture = {
                Box(Modifier.fillMaxSize().background(Color(0xFF11100D)), contentAlignment = Alignment.Center) {
                    val spoken = stringResource(R.string.photo_is, photo.name)
                    val shown = picture
                    if (tool == Tool.CROP) {
                        // Until the whole photo is drawn with its look, the photo as it was.
                        val whole = shown?.takeIf { it.shape == Shape() }
                        key(whole?.turn) { CropView(photo, whole?.now ?: photo.preview, shape, spoken, onChange = { model.change(it) }) }
                    } else {
                        if (shown != null) key(shown.turn == 0) {
                            Viewer(
                                shown, photo, state.mask.takeIf { tool == Tool.MASKS }, brush, spoken, onMask = { model.live(it, placing = true) }, onDone = model::settle, onOriginal = { original = it }, original = original,
                            )
                        }
                        val help = if (original) R.string.original else if (tool != Tool.MASKS || state.mask == null) null else if (state.mask?.pick == Pick.BRUSH) R.string.paint_help else R.string.drag_help
                        if (help != null) Label(stringResource(help))
                    }
                    if (state.working || state.opening) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth())
                }
            },
            tools = { wide ->
                val room = tool?.let { if (wide) Modifier.weight(1f) else Modifier.height(it.height.dp) }
                if (room == null) { if (wide) Spacer(Modifier.weight(1f)) }
                else Box(room.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                    when (tool) {
                        Tool.PRESETS -> Presets(state, model, onKeep = { naming = true })
                        Tool.LIGHT -> LightTool(state, model)
                        Tool.COLOUR -> ColourTool(state, model)
                        Tool.EFFECTS -> EffectsTool(state, model)
                        Tool.MASKS -> Masks(state, model, brush, onBrush = { brush = it })
                        else -> CropTool(
                            shape, onTilt = { tilting = it },
                            onTilted = {
                                if (!tilting.isNaN()) model.change(state.shape.copy(tilt = tilting))
                                tilting = Float.NaN
                            },
                            onRatio = { model.change(state.shape.held(it, photo.width, photo.height)) }, onChange = { model.change(it) },
                        )
                    }
                }
                ToolBar(tool) { tool = it }
            },
        )
    }
    batch?.let { b ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.batch_title, b.done + 1, b.of)) },
            text = { LinearProgressIndicator(progress = { b.done.toFloat() / b.of }, Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = model::stopBatch) { Text(stringResource(R.string.stop)) } },
        )
    }
    if (naming) {
        var name by rememberSaveable { mutableStateOf("") }
        val kept by model.kept.collectAsStateWithLifecycle()
        val taken = kept.any { it.name == name.trim() }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.save_look)) },
            text = {
                Column {
                    Text(stringResource(R.string.save_look_body), Modifier.padding(bottom = 12.dp))
                    OutlinedTextField(name, onValueChange = { name = it.take(40) }, singleLine = true, label = { Text(stringResource(R.string.name)) }, supportingText = { if (taken) Text(stringResource(R.string.name_taken)) }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                }
            },
            confirmButton = { TextButton(onClick = { naming = false; model.keep(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(if (taken) R.string.replace else R.string.save)) } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The picture over its tools, or beside them when the phone lies on its side. */
@Composable
private fun Split(modifier: Modifier, picture: @Composable () -> Unit, tools: @Composable ColumnScope.(wide: Boolean) -> Unit) = BoxWithConstraints(modifier) {
    if (maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxHeight()) { picture() }
        Column(Modifier.width(minOf(400.dp, this@BoxWithConstraints.maxWidth * 0.48f)).fillMaxHeight()) { tools(true) }
    } else Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { picture() }
        tools(false)
    }
}

@Composable
private fun BoxScope.Label(text: String) = Text(
    text, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).background(Color.Black.copy(alpha = 0.45f), MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 2.dp),
    color = Color.White, style = MaterialTheme.typography.labelSmall,
)

