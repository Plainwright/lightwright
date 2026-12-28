package app.plainwright.light.model

/** Everything done to a photo: how it is cut and turned, how it looks, and the parts of it with sliders of their own. */
data class Edit(val look: Look = Look(), val shape: Shape = Shape(), val masks: List<Mask> = emptyList()) {
    val untouched: Boolean get() = look.untouched && shape.untouched && masks.all(Mask::idle)
}
