package app.plainwright.light.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.plainwright.light.R
import app.plainwright.light.data.Opened
import app.plainwright.light.data.Pictures
import app.plainwright.light.image.Bases
import app.plainwright.light.image.Screen
import app.plainwright.light.image.auto
import app.plainwright.light.image.cut
import app.plainwright.light.image.render
import app.plainwright.light.model.Box
import app.plainwright.light.model.Edit
import app.plainwright.light.model.History
import app.plainwright.light.model.Look
import app.plainwright.light.model.Saved
import app.plainwright.light.model.Shape
import app.plainwright.light.model.readSaved
import app.plainwright.light.model.sized
import app.plainwright.light.model.write
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is on the screen. [saved] is the edit that was last saved, so leaving asks only when something would be lost. */
data class EditorState(
    val photo: Opened? = null,
    val edits: History<Edit> = History(Edit()),
    /** The look while a slider is held; null when none is. */
    val live: Look? = null,
    val saved: Edit = Edit(),
    /** Whether the crop box is out: then the whole photo is on the screen. */
    val cropping: Boolean = false,
    val opening: Boolean = false,
    val working: Boolean = false,
) {
    val look: Look get() = live ?: edits.now.look
    val shape: Shape get() = edits.now.shape
    val unsaved: Boolean get() = photo != null && edits.now != saved && !edits.now.untouched
}

/**
 * The photo as it looks now, cut to [shape]; the same without its look; and that again but small. [turn] tells one drawing from the
 * next, as the same bitmaps are used again.
 */
class Picture(val now: Bitmap, val original: Bitmap, val small: Bitmap, val shape: Shape, val turn: Int)

sealed interface Event {
    data class Message(val text: Int, val picture: Uri? = null) : Event
    data class Share(val intent: Intent) : Event
}

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModel(private val app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val flow = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = flow
    private val channel = Channel<Event>(Channel.BUFFERED)
    val events = channel.receiveAsFlow()
    private var opening: Job? = null
    private var drawing: Job? = null
    private var screen: Screen? = null

    /** The photo as it looks now, and as it was. */
    private val pictures = MutableStateFlow<Picture?>(null)
    private val prefs = app.getSharedPreferences("light", Context.MODE_PRIVATE)
    private val savedLooks = MutableStateFlow(readSaved(prefs.getString(SAVED, "").orEmpty()))

    /** The looks someone saved, the oldest first. */
    val kept: StateFlow<List<Saved>> = savedLooks
    val picture: StateFlow<Picture?> = pictures

    private val copiedLook = MutableStateFlow(prefs.getString(COPIED, null)?.split(',')?.mapNotNull(String::toIntOrNull)?.let { Look.unpack(it.toIntArray()) })

    /** The look that was copied last; null when none was. */
    val copied: StateFlow<Look?> = copiedLook

    init {
        // Android may have closed the app in the background; the photo and the edit come back.
        handle.get<String>(PHOTO)?.let { open(it.toUri(), remembered()) }
    }

    fun open(uri: Uri, edit: Edit? = null) {
        opening?.cancel()
        opening = viewModelScope.launch {
            flow.update { it.copy(opening = true) }
            val photo = attempt { Pictures.open(app, uri, PREVIEW) }
            if (photo == null) {
                flow.update { it.copy(opening = false) }
                channel.send(Event.Message(R.string.cant_open))
            } else {
                handle[PHOTO] = uri.toString()
                flow.value = EditorState(photo, History(edit ?: Edit()))
                remember()
                draw(photo)
            }
        }
    }

    /** Follows the sliders. When they move faster than the phone can draw, it skips to the newest. */
    private fun draw(photo: Opened) {
        drawing?.cancel()
        pictures.value = null
        drawing = viewModelScope.launch(Dispatchers.Default) {
            var ready: Screen? = null
            var made: Shape? = null
            var original = photo.preview
            var small = photo.preview
            var bitmaps = emptyList<Bitmap>()
            var next = 0
            flow.map { it.look to if (it.cropping) Shape() else it.shape }.distinctUntilChanged().conflate().collect { (look, shape) ->
                val on = ready.takeIf { made == shape } ?: run {
                    original = cut(photo.preview, shape)
                    val k = min(1f, SMALL.toFloat() / min(original.width, original.height))
                    small = original.scale((original.width * k).roundToInt().coerceAtLeast(1), (original.height * k).roundToInt().coerceAtLeast(1))
                    // Three, so that the one on the screen is never the one being drawn into.
                    bitmaps = List(3) { Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888, photo.preview.hasAlpha()) }
                    made = shape
                    Screen(original).also { ready = it; screen = it }
                }
                val to = bitmaps[next++ % bitmaps.size]
                on.draw(look, to)
                pictures.value = Picture(to, original, small, shape, next)
            }
        }
    }

    fun close() {
        opening?.cancel()
        drawing?.cancel()
        screen = null
        pictures.value = null
        handle.remove<String>(PHOTO)
        handle.remove<IntArray>(LOOK)
        handle.remove<FloatArray>(SHAPE)
        flow.value = EditorState()
    }

    /** A slider being moved. */
    fun live(look: Look) = flow.update { it.copy(live = look) }

    /** A slider let go, or any other finished change. */
    fun change(look: Look) = change(flow.value.edits.now.copy(look = look))

    /** The photo cut or turned. */
    fun change(shape: Shape) = change(flow.value.edits.now.copy(shape = shape))

    private fun change(edit: Edit) {
        flow.update { it.copy(edits = it.edits.then(edit), live = null) }
        remember()
    }

    fun crop(on: Boolean) = flow.update { it.copy(cropping = on) }

    /** Lets the app pick a place to start. Whatever was set for colour stays. */
    fun auto() {
        val pixels = screen?.pixels ?: return
        viewModelScope.launch {
            val look = withContext(Dispatchers.Default) { auto(pixels, flow.value.edits.now.look) }
            change(look)
        }
    }

    /** Remembers the look, without the crop, for the next photos; also when the app was closed in between. */
    fun copyLook() {
        val look = flow.value.edits.now.look
        copiedLook.value = look
        prefs.edit { putString(COPIED, look.pack().joinToString(",")) }
        viewModelScope.launch { channel.send(Event.Message(R.string.look_copied)) }
    }

    fun keep(name: String) = store(savedLooks.value.filterNot { it.name == name } + Saved(name, flow.value.edits.now.look))

    fun forget(saved: Saved) = store(savedLooks.value - saved)

    private fun store(saved: List<Saved>) {
        savedLooks.value = saved
        prefs.edit { putString(SAVED, write(saved)) }
    }

    /** The photo in each of [looks], small. One after the other, as fast as the phone can. */
    fun samples(looks: List<Look>): Flow<Map<Look, ImageBitmap>> = pictures.map { it?.small }.distinctUntilChanged().transformLatest { small ->
        if (small == null) return@transformLatest
        val screen = Screen(small)
        val done = LinkedHashMap<Look, ImageBitmap>()
        for (look in looks.distinct()) {
            val to = Bitmap.createBitmap(small.width, small.height, Bitmap.Config.ARGB_8888)
            screen.draw(look, to)
            done[look] = to.asImageBitmap()
            emit(done.toMap())
        }
    }.flowOn(Dispatchers.Default)

    fun undo() { flow.update { it.copy(edits = it.edits.undo()) }; remember() }

    fun redo() { flow.update { it.copy(edits = it.edits.redo()) }; remember() }

    /** Saves a copy, its longer side at most [side]: to the gallery, or to [to] where Android has no gallery folder for apps yet. */
    fun save(side: Int? = null, to: Uri? = null) = work { photo, edit ->
        val uri = withPicture(photo, edit, side) { picture ->
            if (to != null) to.also { Pictures.write(app, picture, it) }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Pictures.saveToGallery(app, picture, photo.name)
            else throw IOException("Needs a place")
        }
        if (uri != null) flow.update { it.copy(saved = edit) }
        channel.send(if (uri != null) Event.Message(R.string.saved, uri) else Event.Message(R.string.cant_save))
    }

    /** Hands a copy to another app, its longer side at most [side]. */
    fun share(side: Int? = null) = work { photo, edit ->
        val intent = withPicture(photo, edit, side) { Pictures.share(app, it, photo.name) }
        channel.send(if (intent != null) Event.Share(intent) else Event.Message(R.string.cant_save))
    }

    private fun work(block: suspend (Opened, Edit) -> Unit) {
        val now = flow.value
        val photo = now.photo ?: return
        if (now.working) return
        flow.update { it.copy(working = true) }
        viewModelScope.launch {
            try {
                block(photo, now.edits.now)
            } finally {
                flow.update { it.copy(working = false) }
            }
        }
    }

    private suspend fun <T> withPicture(photo: Opened, edit: Edit, side: Int?, use: (Bitmap) -> T): T? = attempt {
        // Measured on the copy on the screen, so the saved photo looks as it did there.
        val bases = Bases.of(cut(photo.preview, edit.shape))
        // Read smaller to begin with, which is quicker and sharper than shrinking what comes out.
        val (_, _, w, h) = edit.shape.pixels(photo.width, photo.height)
        val (wide, high) = sized(w, h, side)
        val full = Pictures.full(app, photo.uri, side?.let { (maxOf(wide, high).toFloat() / maxOf(w, h) * maxOf(photo.width, photo.height)).roundToInt() })
        val made = cut(full, edit.shape)
        if (made !== full) full.recycle()
        // Rounding can leave it a pixel off.
        val picture = if (made.width == wide && made.height == high) made else made.scale(wide, high).also { made.recycle() }
        try {
            render(picture, edit.look, bases)
            use(picture)
        } finally {
            picture.recycle()
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun remember() {
        val (look, shape) = flow.value.edits.now
        handle[LOOK] = look.pack()
        handle[SHAPE] = with(shape) { floatArrayOf(turns.toFloat(), if (mirrored) 1f else 0f, tilt, crop.left, crop.top, crop.right, crop.bottom, ratio ?: Float.NaN) }
    }

    private fun remembered(): Edit? {
        val look = handle.get<IntArray>(LOOK) ?: return null
        val a = handle.get<FloatArray>(SHAPE) ?: return Edit(Look.unpack(look))
        return Edit(Look.unpack(look), Shape(a[0].toInt(), a[1] == 1f, a[2], Box(a[3], a[4], a[5], a[6]), a[7].takeUnless(Float::isNaN)))
    }

    private companion object {
        const val PHOTO = "photo"
        const val LOOK = "look"
        const val SHAPE = "shape"
        const val SAVED = "looks"
        const val COPIED = "copied"
        const val SMALL = 160

        /** The longer side of the copy on the screen: sharp enough, and small enough to follow a slider. */
        const val PREVIEW = 1440
    }
}
