package app.plainwright.light.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.plainwright.light.R
import app.plainwright.light.data.Opened
import app.plainwright.light.data.Pictures
import app.plainwright.light.image.Screen
import app.plainwright.light.image.render
import app.plainwright.light.model.History
import app.plainwright.light.model.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** What is on the screen. [saved] is the edit that was last saved, so leaving asks only when something would be lost. */
data class EditorState(
    val photo: Opened? = null,
    val looks: History<Look> = History(Look()),
    /** The look while a slider is held; null when none is. */
    val live: Look? = null,
    val saved: Look = Look(),
    val opening: Boolean = false,
    val working: Boolean = false,
) {
    val look: Look get() = live ?: looks.now
    val unsaved: Boolean get() = photo != null && looks.now != saved && !looks.now.untouched
}

/** [turn] tells one drawing from the next, as the same bitmaps are used again. */
class Picture(val image: ImageBitmap, val turn: Int)

sealed interface Event {
    data class Message(val text: Int, val picture: Uri? = null) : Event
    data class Share(val intent: Intent) : Event
}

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
    val picture: StateFlow<Picture?> = pictures

    init {
        // Android may have closed the app in the background; the photo and the edit come back.
        handle.get<String>(PHOTO)?.let { open(it.toUri(), handle.get<IntArray>(LOOK)?.let(Look::unpack)) }
    }

    fun open(uri: Uri, look: Look? = null) {
        opening?.cancel()
        opening = viewModelScope.launch {
            flow.update { it.copy(opening = true) }
            val photo = attempt { Pictures.open(app, uri, PREVIEW) }
            if (photo == null) {
                flow.update { it.copy(opening = false) }
                channel.send(Event.Message(R.string.cant_open))
            } else {
                handle[PHOTO] = uri.toString()
                flow.value = EditorState(photo, History(look ?: Look()))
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
            val ready = Screen(photo.preview)
            screen = ready
            // Three, so that the one on the screen is never the one being drawn into.
            val bitmaps = List(3) { Bitmap.createBitmap(ready.width, ready.height, Bitmap.Config.ARGB_8888, photo.preview.hasAlpha()) }
            var next = 0
            flow.map { it.look }.distinctUntilChanged().conflate().collect { look ->
                val to = bitmaps[next++ % bitmaps.size]
                ready.draw(look, to)
                pictures.value = Picture(to.asImageBitmap(), next)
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
        flow.value = EditorState()
    }

    /** A slider being moved. */
    fun live(look: Look) = flow.update { it.copy(live = look) }

    /** A slider let go, or any other finished change. */
    fun change(look: Look) {
        flow.update { it.copy(looks = it.looks.then(look), live = null) }
        remember()
    }

    fun undo() { flow.update { it.copy(looks = it.looks.undo()) }; remember() }

    fun redo() { flow.update { it.copy(looks = it.looks.redo()) }; remember() }

    /** Saves a copy: to the gallery, or to [to] where Android has no gallery folder for apps yet. */
    fun save(to: Uri? = null) = work { photo, look ->
        val uri = withPicture(photo, look) { picture ->
            if (to != null) to.also { Pictures.write(app, picture, it) }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Pictures.saveToGallery(app, picture, photo.name)
            else throw IOException("Needs a place")
        }
        if (uri != null) flow.update { it.copy(saved = look) }
        channel.send(if (uri != null) Event.Message(R.string.saved, uri) else Event.Message(R.string.cant_save))
    }

    fun share() = work { photo, look ->
        val intent = withPicture(photo, look) { Pictures.share(app, it, photo.name) }
        channel.send(if (intent != null) Event.Share(intent) else Event.Message(R.string.cant_save))
    }

    private fun work(block: suspend (Opened, Look) -> Unit) {
        val now = flow.value
        val photo = now.photo ?: return
        if (now.working) return
        flow.update { it.copy(working = true) }
        viewModelScope.launch {
            try {
                block(photo, now.looks.now)
            } finally {
                flow.update { it.copy(working = false) }
            }
        }
    }

    private suspend fun <T> withPicture(photo: Opened, look: Look, use: (Bitmap) -> T): T? = attempt {
        val base = screen?.base ?: throw IOException("Closed")
        val picture = Pictures.full(app, photo.uri)
        try {
            render(picture, look, base)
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
        handle[LOOK] = flow.value.looks.now.pack()
    }

    private companion object {
        const val PHOTO = "photo"
        const val LOOK = "look"

        /** The longer side of the copy on the screen: sharp enough, and small enough to follow a slider. */
        const val PREVIEW = 1440
    }
}
