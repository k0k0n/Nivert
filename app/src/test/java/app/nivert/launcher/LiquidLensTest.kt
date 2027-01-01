package app.nivert.launcher

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidLensTest {
    private val glass = LauncherSettings()

    @Test
    fun lensOnlyInItsThemeAndFromAndroid13() {
        assertTrue(glass.wantsLens(powerSaving = false, sdk = 33))
        assertFalse("starszy Android nie ma shaderów", glass.wantsLens(powerSaving = false, sdk = 32))
        assertTrue("oszczędzanie baterii samo nie zmienia wyglądu", glass.wantsLens(powerSaving = true, sdk = 34))
        val light = glass.copy(lightOnBatterySaver = true)
        assertFalse("ale można tak ustawić", light.wantsLens(powerSaving = true, sdk = 34))
        assertTrue(light.wantsLens(powerSaving = false, sdk = 34))
        assertFalse(glass.copy(liquidLensEnabled = false).wantsLens(powerSaving = false, sdk = 34))
        ThemeStyle.entries.filter { it != ThemeStyle.GLASS }.forEach {
            assertFalse(it.name, glass.copy(themeStyle = it).wantsLens(powerSaving = false, sdk = 34))
        }
    }

    @Test
    fun dropPicksTheRowUnderTheFinger() {
        val chips = mapOf(
            0 to Rect(0f, 0f, 60f, 30f),
            1 to Rect(70f, 0f, 120f, 30f),
            2 to Rect(0f, 40f, 60f, 70f)
        )
        assertEquals(0, DropRules.nearest(chips, 20f, 15f))
        assertEquals(1, DropRules.nearest(chips, 100f, 20f))
        assertEquals("drugi rząd", 2, DropRules.nearest(chips, 100f, 60f))
        assertEquals("palec poza końcem", 1, DropRules.nearest(chips, 400f, 10f))
        assertEquals(null, DropRules.nearest(emptyMap(), 0f, 0f))
    }

    @Test
    fun stretchedDropGetsThinnerButNeverCollapses() {
        assertEquals(1f, DropRules.squeeze(100f, 100f), 0.001f)
        assertTrue(DropRules.squeeze(150f, 100f) < 1f)
        assertTrue(DropRules.squeeze(900f, 100f) >= 0.8f)
        assertEquals("jeszcze bez rozmiaru", 1f, DropRules.squeeze(50f, 0f), 0.001f)
    }

    /** Trzecie szkło w Bibliotece (zębatka) nie miało efektu, bo limit w kodzie był mniejszy niż rząd przycisków. */
    @Test
    fun lensHasRoomForEveryButtonInTheLibraryHeader() {
        assertEquals(3, LensSurface.MAX_GLASSES)
        repeat(LensSurface.MAX_GLASSES) { assertTrue("g$it", "uniform float4 g$it;" in LENS_SHADER && "through(p, g$it," in LENS_SHADER) }
        assertTrue("uniform float${LensSurface.MAX_GLASSES} corners;" in LENS_SHADER)
    }

    /** Pasek nie rozszczepia kolorów, a rozmywa się tylko spokojny środek pod napisem: brzeg zostaje ostry. */
    @Test
    fun barsAboveListsAreClear() {
        val water = LENS_SHADER.substringAfter("half4 through(").substringBefore("half4 main(")
        assertEquals("ostry obraz i rozmyty środek", 2, Regex("content\\.eval").findAll(water).count())
        assertTrue("rozmycie tylko w środku", "if (calm > 0.0)" in water)
        assertTrue("obok napisu widać listę", "* (1.0 - aside)" in water && "labels.x)" in LENS_SHADER)
        assertFalse("bez tęczy", Regex("c\\.[rb] =").containsMatchIn(water))
        assertEquals("okna", 1, Regex("content\\.eval").findAll(WINDOW_SHADER.substringAfter("half4 through(").substringBefore("half4 main(")).count())
        assertTrue("w pasku zostaje spokojny środek", LensLook.DEPTH < PAGE_PILL / 2)
    }

    /** Nazwa jak wbudowana funkcja odrzuca cały shader, a wtedy soczewka znika bez żadnego błędu na ekranie. */
    @Test
    fun shaderNamesDoNotClashWithBuiltIns() {
        val builtIns = setOf(
            "radians", "degrees", "sin", "cos", "tan", "asin", "acos", "atan", "pow", "exp", "log", "exp2", "log2",
            "sqrt", "inversesqrt", "abs", "sign", "floor", "ceil", "fract", "mod", "min", "max", "clamp", "saturate",
            "mix", "step", "smoothstep", "length", "distance", "dot", "cross", "normalize", "faceforward", "reflect",
            "refract", "matrixCompMult", "inverse", "lessThan", "greaterThan", "equal", "any", "all", "not", "round",
            "trunc", "sample", "unpremul", "toLinearSrgb", "fromLinearSrgb", "half", "float", "int", "bool", "shader"
        )
        val declared = Regex("""\b(?:uniform\s+)?(?:shader|half[234]?|float[234]?|int|bool)\s+(\w+)\s*[;=(,)]""")
        listOf(LENS_SHADER, DROP_SHADER, WALLPAPER_SHADER, PHOTO_LIGHT_SHADER, PHOTO_RIBS_SHADER, PHOTO_FLY_SHADER, PHOTO_PAGE_SHADER).forEach { source ->
            val names = declared.findAll(source).map { it.groupValues[1] }.toSet()
            assertTrue("test widzi nazwy", listOf("content", "photo", "before").any { it in names } && "main" in names)
            assertEquals(emptySet<String>(), names intersect builtIns)
        }
    }

    @Test
    fun everyUniformIsSet() {
        val code = listOf("LiquidLens.kt", "WallpaperRim.kt", "PhotoChange.kt").joinToString("\n") {
            java.io.File("src/main/java/app/nivert/launcher/$it").readText()
        }
        listOf(LENS_SHADER, DROP_SHADER, WALLPAPER_SHADER, PHOTO_LIGHT_SHADER, PHOTO_RIBS_SHADER, PHOTO_FLY_SHADER, PHOTO_PAGE_SHADER).forEach { source ->
            Regex("""uniform\s+(?!shader)\w+\s+(\w+);""").findAll(source).map { it.groupValues[1] }.forEach { name ->
                val set = "setFloatUniform(\"$name\"" in code || (name.startsWith("g") && "setFloatUniform(\"g\$i\"" in code)
                assertTrue("brak wartości dla $name", set)
            }
        }
    }
}
