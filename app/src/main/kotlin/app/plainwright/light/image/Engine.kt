package app.plainwright.light.image

/**
 * The part written in Rust, which does all the work on pixels: see rust/src/android.rs. Numbers of type Long stand for something it holds;
 * 0 means it couldn't be made. [Native] looks after them, so nothing else should call this.
 */
internal object Engine {
    init {
        System.loadLibrary("lightwright")
    }

    /** A photo from 0xAARRGGBB pixels. */
    @JvmStatic external fun photo(pixels: IntArray, width: Int, height: Int): Long

    /** An empty photo, for [fill] to put rows into. */
    @JvmStatic external fun blank(width: Int, height: Int): Long
    @JvmStatic external fun fill(photo: Long, pixels: IntArray, top: Int, rows: Int): Boolean

    /** The size of a RAW photo, its width in the upper half of the number, or 0 when it isn't one this app can read. */
    @JvmStatic external fun rawSize(bytes: ByteArray): Long

    /** A RAW photo, its longer side at most [side], or at its own size when that is 0. */
    @JvmStatic external fun raw(bytes: ByteArray, side: Int): Long
    @JvmStatic external fun size(photo: Long): Long
    @JvmStatic external fun cut(photo: Long, way: FloatArray, width: Int, height: Int): Long
    @JvmStatic external fun detail(photo: Long, sharpen: Float, noise: Float, colour: Float): Long
    @JvmStatic external fun bases(photo: Long): Long

    /** Draws [rows] rows from [top] on. [looks] is the [recipe] of the whole photo and then one for each mask; with [marked], one more mask follows that is only shown in red. */
    @JvmStatic external fun draw(
        photo: Long, bases: Long, way: FloatArray, looks: FloatArray, masks: FloatArray, sheets: Array<FloatArray?>, marked: Boolean, top: Int, rows: Int, out: IntArray,
    ): Boolean
    @JvmStatic external fun cover(mask: FloatArray, sheet: FloatArray?, u: Float, v: Float): Float
    @JvmStatic external fun rawCurve(): FloatArray?
    @JvmStatic external fun freePhoto(photo: Long)
    @JvmStatic external fun freeBases(bases: Long)
}

/** Something the engine holds. It is let go of by [close], or when nothing leads here any more, but never while it is being used. */
internal class Native(private var at: Long, private val free: (Long) -> Unit) : AutoCloseable {
    @Synchronized fun <T> hold(block: (Long) -> T): T {
        check(at != 0L) { "Already let go of" }
        return block(at)
    }

    @Synchronized override fun close() {
        if (at != 0L) free(at)
        at = 0
    }

    protected fun finalize() = close()
}
