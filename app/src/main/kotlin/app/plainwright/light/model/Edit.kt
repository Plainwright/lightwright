package app.plainwright.light.model

/** Everything done to a photo: how it is cut and turned, and how it looks. */
data class Edit(val look: Look = Look(), val shape: Shape = Shape()) {
    val untouched: Boolean get() = look.untouched && shape.untouched
}
