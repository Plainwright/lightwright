package app.plainwright.light.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import androidx.core.graphics.scale
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.plainwright.light.R
import app.plainwright.light.data.Opened
import app.plainwright.light.data.Pictures
import app.plainwright.light.data.Work
import app.plainwright.light.data.Works
import app.plainwright.light.image.Screen
import app.plainwright.light.image.Source
import app.plainwright.light.image.auto
import app.plainwright.light.image.cut
import app.plainwright.light.image.pixels
import app.plainwright.light.image.render
import app.plainwright.light.model.Edit
import app.plainwright.light.model.History
import app.plainwright.light.model.Look
import app.plainwright.light.model.MOST_MASKS
import app.plainwright.light.model.Mask
import app.plainwright.light.model.Pick
import app.plainwright.light.model.Saved
import app.plainwright.light.model.Shape
import app.plainwright.light.model.Spot
import app.plainwright.light.model.readEdit
import app.plainwright.light.model.readSaved
import app.plainwright.light.model.sized
import app.plainwright.light.model.way
import app.plainwright.light.model.write
import app.plainwright.light.model.writeEdit
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What is on the screen. */
data class EditorState(
    val photo: Opened? = null,
    val edits: History<Edit> = History(Edit()),
    /** The edit while a slider is held or a mask is dragged; null when none is. */
    val live: Edit? = null,
    /** The mask whose sliders are out. */
    val picked: Int? = null,
    /** Whether a finger is changing where the picked mask lies. */
    val placing: Boolean = false,
    /** Whether the crop box is out: then the whole photo is on the screen. */
    val cropping: Boolean = false,
    val opening: Boolean = false,
    val working: Boolean = false,
) {
    val look: Look get() = (live ?: edits.now).look
    val masks: List<Mask> get() = (live ?: edits.now).masks
    val mask: Mask? get() = masks.firstOrNull { it.id == picked }

    /** The mask to mark in red: the picked one while it is being placed, or as long as it does nothing that would show where it is. */
    val marked: Mask? get() = mask?.takeIf { !cropping && (placing || it.look.untouched) }
    val shape: Shape get() = edits.now.shape
}

/**
 * The photo as it looks now, cut to [shape]; the same without its look; and that again but small. [turn] tells one drawing from the
 * next, as the same bitmaps are used again.
 */
class Picture(val now: Bitmap, val original: Bitmap, val small: Bitmap, val shape: Shape, val turn: Int)

/** Everything the picture on the screen depends on. */
private data class Drawn(val look: Look, val shape: Shape, val masks: List<Mask>, val marked: Mask?)

/** Many photos getting the same look: how many are done, of how many. */
data class Batch(val done: Int, val of: Int)

sealed interface Event {
    data class Message(val text: Int, val picture: Uri? = null) : Event
    data class Share(val intent: Intent) : Event

    /** A batch ended: so many of so many were saved. */
    data class Count(val saved: Int, val of: Int) : Event
}

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModel(private val app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val flow = MutableStateFlow(EditorState())
    val state: StateFlow<EditorState> = flow
    private val channel = Channel<Event>(Channel.BUFFERED)
    val events = channel.receiveAsFlow()
    private val works = Works(app)
    private val shelved = MutableStateFlow<List<Work>?>(null)

    /** Everything someone worked on; null until it was read. */
    val shelf: StateFlow<List<Work>?> = shelved
    private val writing = Mutex()

    /** What was written of each work last. */
    private val written = ConcurrentHashMap<String, String>()
    private var opening: Job? = null
    private var drawing: Job? = null
    private var onScreen: Bitmap? = null

    /** The photo as it looks now, and as it was. */
    private val pictures = MutableStateFlow<Picture?>(null)
    private val prefs = app.getSharedPreferences("light", Context.MODE_PRIVATE)
    private val savedLooks = MutableStateFlow(readSaved(prefs.getString(SAVED, "").orEmpty()))

    /** The looks someone saved, the oldest first. */
    val kept: StateFlow<List<Saved>> = savedLooks
    val picture: StateFlow<Picture?> = pictures

    private val copiedLook = MutableStateFlow(prefs.getString(COPIED, null)?.let(Look::read))

    /** The look that was copied last; null when none was. */
    val copied: StateFlow<Look?> = copiedLook

    init {
        viewModelScope.launch {
            val last = handle.get<String>(WORK)
            withContext(Dispatchers.IO) { works.tidy(last) }
            refresh()
            // Android may have closed the app in the background; what was open comes back.
            if (last != null) withContext(Dispatchers.IO) { works.read(last) }?.let(::reopen)
        }
    }

    private suspend fun refresh() {
        shelved.value = withContext(Dispatchers.IO) { works.all() }
    }

    /** Whether another app handed the photo over; then leaving it leads back there. */
    val outside: Boolean get() = handle[OUTSIDE] ?: false

    /** Starts on a new photo: it is copied in, so that it stays with the work. */
    fun open(uri: Uri, outside: Boolean = false) = begin(outside) {
        val name = Pictures.name(app.contentResolver, uri)
        Triple(works.keep(listOf(uri)), name, Edit())
    }

    /** Goes on where someone stopped. */
    fun reopen(work: Work) = begin(outside = false) { Triple(work.id, work.name, readEdit(work.text)) }

    private fun begin(outside: Boolean, find: () -> Triple<String, String, Edit>) {
        opening?.cancel()
        opening = viewModelScope.launch {
            put()
            handle[OUTSIDE] = outside
            flow.update { it.copy(opening = true) }
            val found = attempt { find().let { (id, name, edit) -> Triple(id, Pictures.open(app, Uri.fromFile(works.photo(id)), PREVIEW, name), edit) } }
            if (found == null) {
                flow.update { it.copy(opening = false) }
                channel.send(Event.Message(R.string.cant_open))
            } else {
                val (id, photo, edit) = found
                handle[WORK] = id
                flow.value = EditorState(photo, History(edit))
                draw(photo)
            }
        }
    }

    /** Keeps the work as it is now, after every change and before it is closed. Only what someone changed counts as work. */
    private suspend fun put() {
        val id = handle.get<String>(WORK) ?: return
        val now = flow.value
        val photo = now.photo ?: return
        writing.withLock {
            val text = writeEdit(now.edits.now)
            if (text == written[id] || now.edits.now.untouched && written[id] == null && works.read(id) == null) return
            val done = attempt { works.write(id, photo.name, text, small(photo, now.edits.now)) }
            if (done != null) written[id] = text else channel.send(Event.Message(R.string.cant_keep))
        }
    }

    suspend fun small(work: Work): Bitmap? = withContext(Dispatchers.IO) { runCatching { works.small(work.id) }.getOrNull() }

    fun delete(work: Work) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { works.delete(work.id) }
            refresh()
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
            flow.map { Drawn(it.look, if (it.cropping) Shape() else it.shape, it.masks, it.marked) }.distinctUntilChanged().conflate().collect { (look, shape, masks, marked) ->
                val on = ready.takeIf { made == shape } ?: run {
                    original = cut(photo.preview, shape)
                    val k = min(1f, SMALL.toFloat() / min(original.width, original.height))
                    small = original.scale((original.width * k).roundToInt().coerceAtLeast(1), (original.height * k).roundToInt().coerceAtLeast(1))
                    // Three, so that the one on the screen is never the one being drawn into.
                    bitmaps = List(3) { Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888, photo.preview.hasAlpha()) }
                    made = shape
                    onScreen = original
                    val way = shape.way(photo.preview.width, photo.preview.height)
                    Screen(source(photo, original, shape), way).also { ready = it }
                }
                val to = bitmaps[next++ % bitmaps.size]
                on.draw(look, masks, marked, to)
                pictures.value = Picture(to, original, small, shape, next)
            }
        }
    }

    /** Puts the work away. Nothing is lost: it is on the home page. */
    fun close() {
        opening?.cancel()
        viewModelScope.launch {
            put()
            drawing?.cancel()
            onScreen = null
            pictures.value = null
            handle.remove<String>(WORK)
            flow.value = EditorState()
            withContext(Dispatchers.IO) { works.tidy(null) }
            refresh()
        }
    }

    /** What the engine draws from: what the camera measured, cut like [picture], or [picture] itself. */
    private fun source(photo: Opened, picture: Bitmap, shape: Shape): Source =
        photo.raw?.cut(shape.way(photo.preview.width, photo.preview.height), picture.width, picture.height) ?: Source.of(picture)

    /** The finished picture, small, for the home page. */
    private suspend fun small(photo: Opened, edit: Edit): Bitmap {
        val whole = cut(photo.preview, edit.shape)
        val (wide, high) = sized(whole.width, whole.height, HOME)
        // The way back to the photo, as if all of it were as small as this.
        val by = wide.toFloat() / whole.width
        val way = edit.shape.way(photo.preview.width, photo.preview.height).scaled(1 / by)
        val small = photo.raw?.cut(way, wide, high) ?: Source.of(whole.scale(wide, high))
        return small.use { source -> source.bases().use { render(source, edit.look, it, edit.masks, way) }.apply { setHasAlpha(whole.hasAlpha()) } }
    }

    /** A slider being moved. */
    fun live(look: Look) = flow.update { it.copy(live = it.edits.now.copy(look = look)) }

    /** A mask being placed or painted, or one of its sliders being moved. */
    fun live(mask: Mask, placing: Boolean) = flow.update { it.copy(live = it.edits.now.copy(masks = it.edits.now.masks.with(mask)), placing = placing) }

    fun change(mask: Mask) = change(flow.value.edits.now.let { it.copy(masks = it.masks.with(mask)) })

    /** What a finger was doing, kept as it is now. */
    fun settle() = change(flow.value.live ?: flow.value.edits.now)

    private fun List<Mask>.with(mask: Mask) = map { if (it.id == mask.id) mask else it }

    fun pick(id: Int?) = flow.update { it.copy(picked = id) }

    /** A new mask, in the middle of what is left of the photo. */
    fun addMask(pick: Pick) {
        val now = flow.value
        val photo = now.photo ?: return
        if (now.masks.size >= MOST_MASKS) return
        val (_, _, w, h) = now.shape.pixels(photo.width, photo.height)
        val way = now.shape.way(photo.width, photo.height)
        fun spot(x: Float, y: Float) = Spot(way.x(w * x, h * y), way.y(w * x, h * y))
        val size = 0.28f * min(w, h) / max(photo.width, photo.height)
        val id = (now.masks.maxOfOrNull(Mask::id) ?: 0) + 1
        change(now.edits.now.copy(masks = now.edits.now.masks + Mask(id, pick, from = if (pick == Pick.GRADIENT) spot(0.5f, 0.1f) else spot(0.5f, 0.5f), to = spot(0.5f, 0.55f), wide = size, high = size)))
        pick(id)
    }

    fun removeMask(mask: Mask) {
        change(flow.value.edits.now.let { it.copy(masks = it.masks - mask) })
        pick(null)
    }

    /** A slider let go, or any other finished change. */
    fun change(look: Look) = change(flow.value.edits.now.copy(look = look))

    /** The photo cut or turned. */
    fun change(shape: Shape) = change(flow.value.edits.now.copy(shape = shape))

    private fun change(edit: Edit) {
        flow.update { it.copy(edits = it.edits.then(edit), live = null, placing = false) }
        remember()
    }

    fun crop(on: Boolean) = flow.update { it.copy(cropping = on) }

    /** Lets the app pick a place to start. Whatever was set for colour stays. */
    fun auto() {
        val picture = onScreen ?: return
        viewModelScope.launch {
            val look = withContext(Dispatchers.Default) { auto(picture.pixels(), flow.value.edits.now.look) }
            change(look)
        }
    }

    /** Remembers the look, without the crop, for the next photos; also when the app was closed in between. */
    fun copyLook() {
        val look = flow.value.edits.now.look
        copiedLook.value = look
        prefs.edit { putString(COPIED, look.write()) }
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
        val screen = Screen(Source.of(small), Shape().way(small.width, small.height))
        val done = LinkedHashMap<Look, ImageBitmap>()
        for (look in looks.distinct()) {
            val to = Bitmap.createBitmap(small.width, small.height, Bitmap.Config.ARGB_8888)
            screen.draw(look, emptyList(), null, to)
            done[look] = to.asImageBitmap()
            emit(done.toMap())
        }
    }.flowOn(Dispatchers.Default)

    private val batches = MutableStateFlow<Batch?>(null)

    /** Null when no batch is running. */
    val batch: StateFlow<Batch?> = batches
    private var batching: Job? = null

    /** Saves a copy of every one of [photos] with the look that is out now, one after the other. Crop and masks belong to one photo and are left out. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun useOn(photos: List<Uri>) {
        if (photos.isEmpty() || batching?.isActive == true) return
        val look = flow.value.edits.now.look
        batching = viewModelScope.launch {
            var saved = 0
            try {
                photos.forEachIndexed { i, uri ->
                    batches.value = Batch(i, photos.size)
                    val ok = attempt {
                        val photo = Pictures.open(app, uri, PREVIEW)
                        val picture = withPicture(photo, Edit(look), null) { Pictures.saveToGallery(app, it, photo.name) }
                        picture ?: throw IOException("Couldn't save it")
                    }
                    if (ok != null) saved++
                }
            } finally {
                batches.value = null
                channel.trySend(Event.Count(saved, photos.size))
            }
        }
    }

    fun stopBatch() {
        batching?.cancel()
    }

    fun undo() { flow.update { it.copy(edits = it.edits.undo()) }; remember() }

    fun redo() { flow.update { it.copy(edits = it.edits.redo()) }; remember() }

    /** Saves a copy, its longer side at most [side]: to the gallery, or to [to] where Android has no gallery folder for apps yet. */
    fun save(side: Int? = null, to: Uri? = null) = work { photo, edit ->
        val uri = withPicture(photo, edit, side) { picture ->
            if (to != null) to.also { Pictures.write(app, picture, it) }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Pictures.saveToGallery(app, picture, photo.name)
            else throw IOException("Needs a place")
        }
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
        val bases = source(photo, cut(photo.preview, edit.shape), edit.shape).use(Source::bases)
        // Read smaller to begin with, which is quicker and sharper than shrinking what comes out.
        val (_, _, w, h) = edit.shape.pixels(photo.width, photo.height)
        val (wide, high) = sized(w, h, side)
        val most = side?.let { (maxOf(wide, high).toFloat() / maxOf(w, h) * maxOf(photo.width, photo.height)).roundToInt() }
        val picture = bases.use {
            if (photo.raw != null) {
                val full = Pictures.raw(app, photo.uri, most) ?: throw IOException("Can't read it any more")
                val (_, _, x, _) = edit.shape.pixels(full.width, full.height)
                val way = edit.shape.way(full.width, full.height).scaled(x.toFloat() / wide)
                // Not cut when there is nothing to cut, so it is in memory only once.
                val whole = edit.shape.untouched && full.width == wide && full.height == high
                val made = if (whole) full else full.use { it.cut(way, wide, high) }
                made.use { render(it, edit.look, bases, edit.masks, way) }
            } else {
                val full = Pictures.full(app, photo.uri, most)
                val way = edit.shape.way(full.width, full.height)
                val made = cut(full, edit.shape)
                if (made !== full) full.recycle()
                // Rounding can leave it a pixel off.
                val sized = if (made.width == wide && made.height == high) made else made.scale(wide, high).also { made.recycle() }
                if (edit.look.untouched && edit.masks.all(Mask::idle)) sized else Source.of(sized).use { render(it, edit.look, bases, edit.masks, way, to = sized) }
            }
        }
        try {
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
        viewModelScope.launch { put() }
    }

    private companion object {
        const val WORK = "work"
        const val OUTSIDE = "outside"
        const val SAVED = "looks"
        const val COPIED = "copied"
        const val SMALL = 160

        /** The longer side of the picture on the home page. */
        const val HOME = 640

        /** The longer side of the copy on the screen: sharp enough, and small enough to follow a slider. */
        const val PREVIEW = 1440
    }
}
