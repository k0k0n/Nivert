package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class IconVariantsTest {
    @Test
    fun eachStyleKeepsTheVariantItDraws() {
        assertEquals(IconVariant.COLOR, IconVariants.variantFor(IconStyle.COLOR, isMonoGlyph = true))
        assertEquals(IconVariant.DARK, IconVariants.variantFor(IconStyle.DARK, isMonoGlyph = true))
        assertEquals(IconVariant.GLYPH, IconVariants.variantFor(IconStyle.GLASS, isMonoGlyph = true))
        assertEquals(IconVariant.COLOR, IconVariants.variantFor(IconStyle.GLASS, isMonoGlyph = false))
        assertEquals(IconVariant.GLYPH, IconVariants.variantFor(IconStyle.TINTED, isMonoGlyph = true))
        assertEquals(IconVariant.COLOR, IconVariants.variantFor(IconStyle.TINTED, isMonoGlyph = false))
    }
}
