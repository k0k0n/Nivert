package app.nivert.launcher

/** Który z trzech wyrenderowanych wariantów ikony jest potrzebny na ekranie. */
enum class IconVariant { COLOR, DARK, GLYPH }

object IconVariants {
    /**
     * Styl „Kolor” → kolorowa ikona, „Ciemny” → ciemna, „Szkło” i „Barwiony” → glif,
     * jeśli ikona ma czytelny glif (isMonoGlyph), a w przeciwnym razie kolorowa.
     * Musi zgadzać się z tym, co rysują ikony w HomeWidgets.kt.
     */
    fun variantFor(style: IconStyle, isMonoGlyph: Boolean): IconVariant = when (style) {
        IconStyle.COLOR -> IconVariant.COLOR
        IconStyle.DARK -> IconVariant.DARK
        IconStyle.GLASS, IconStyle.TINTED -> if (isMonoGlyph) IconVariant.GLYPH else IconVariant.COLOR
    }
}
