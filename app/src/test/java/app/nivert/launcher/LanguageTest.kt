package app.nivert.launcher

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class LanguageTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    /** Klucz → miejsca na wstawki. Brak napisu w jednym z plików widać dopiero na telefonie w tym języku. */
    private fun texts(folder: String): Map<String, List<Set<String>>> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).documentElement.childNodes
        return (0 until nodes.length).map { nodes.item(it) }.filterIsInstance<Element>()
            .filter { it.getAttribute("translatable") != "false" }
            .associate { e ->
                val items = e.getElementsByTagName("item")
                val values = if (items.length == 0) listOf(e.textContent) else (0 until items.length).map { items.item(it).textContent }
                assertTrue("pusty ${e.getAttribute("name")} w $folder", values.none { it.isBlank() })
                e.getAttribute("name") to values.map { v -> Regex("""%\d\$[sd]""").findAll(v).map { it.value }.toSet() }.distinct()
            }
    }

    @Test
    fun bothLanguagesHaveTheSameTexts() {
        val english = texts("values")
        val polish = texts("values-pl")
        assertTrue(english.size > 800)
        assertEquals("brak po polsku", emptySet<String>(), english.keys - polish.keys)
        assertEquals("brak po angielsku", emptySet<String>(), polish.keys - english.keys)
        english.forEach { (key, places) -> assertEquals(key, places, polish[key]) }
    }

    @Test
    fun englishHasNoPolishLetters() {
        val left = File("src/main/res/values/strings.xml").readLines().filter { line -> line.any { it in "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ" } }
        assertEquals(emptyList<String>(), left)
    }

    @Test
    fun namesFromTheLayoutAreTranslatedOnlyOnScreen() {
        assertEquals(listOf("Fluid glass", "Palette", "Classic"), ThemeStyle.entries.map { it.label })
        assertEquals("zapis użytkownika", listOf("GLASS", "PALETTE", "CLASSIC"), ThemeStyle.entries.map { it.name })
        assertEquals(listOf("Normal", "Work", "Private", "Night"), defaultFocusProfiles().map { it.title })
        assertEquals(listOf("Clear glass", "Titanium", "Dark night", "Colour 3D"), builtInAppearancePresets().map { it.title })
        assertEquals(listOf("Water 2L", "Workout", "Reading"), defaultHabits().map { it.shownTitle })
        assertEquals("Maps and travel", categoryTitle("Mapy i Podróże"))
        assertEquals("własna nazwa zostaje", "Rodzina", folderTitle("Rodzina"))
        assertEquals("0/8 glasses", HabitProgress.progressLabel(defaultHabits().first(), LocalDate.of(2026, 12, 24)))
    }

    @Config(qualifiers = "pl")
    @Test
    fun polishStaysPolish() {
        assertEquals(listOf("Płynne szkło", "Paleta", "Klasyczny"), ThemeStyle.entries.map { it.label })
        assertEquals("zapis użytkownika", listOf("GLASS", "PALETTE", "CLASSIC"), ThemeStyle.entries.map { it.name })
        val names = listOf("Komunikacja", "Finanse i Zakupy", "Mapy i Podróże", "Foto i Wideo", "Media i Audio", "Społeczność", "Narzędzia", "Gry", "Inne")
        assertEquals(names, names.map(::categoryTitle))
        assertEquals(defaultFocusProfiles().map { it.name }, defaultFocusProfiles().map { it.title })
        assertEquals(listOf("1 aplikacja", "3 aplikacje", "5 aplikacji", "22 aplikacje"), listOf(1, 3, 5, 22).map { strCount(R.plurals.apps, it) })
        assertEquals("14:00", AppText.clock("14:00"))
        assertEquals("czwartek, 24 grudnia", date("EEEE, d MMMM"))
    }

    @Test
    fun datesAndHoursFollowThePhone() {
        assertEquals("Thursday, December 24", date("EEEE, d MMMM"))
        assertEquals("December 2026", date("LLLL yyyy"))
        assertEquals("Dec 24, 2026", date("dd.MM.yyyy"))
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "12")
        assertEquals("2 PM", AppText.clock("14:00"))
        assertEquals("7:43 AM", AppText.clock("07:43"))
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        assertEquals("14:00", AppText.clock("14:00"))
    }

    /** Napisy są wtedy angielskie, więc i nazwy dni nie mogą być niemieckie. */
    @Config(qualifiers = "de-rDE")
    @Test
    fun unknownLanguageIsFullyEnglish() {
        assertEquals("Search", str(R.string.search))
        assertEquals(Locale.UK, AppText.locale)
        assertTrue(date("EEEE, d MMMM"), date("EEEE, d MMMM").startsWith("Thursday"))
    }

    @Test
    fun englishCommandsAndUnits() {
        fun convert(query: String) = UnitCurrencyConverter.evaluate(query)?.outputValue
        assertEquals("16.09 km", convert("10 miles"))
        assertEquals("16.09 km", convert("10 mil"))
        assertEquals("14 days", convert("2 weeks"))
        assertTrue(convert("50 pounds").orEmpty(), convert("50 pounds").orEmpty().endsWith("EUR"))
        assertTrue(convert("50 euro").orEmpty(), convert("50 euro").orEmpty().endsWith("USD"))
        assertEquals("6.21 mi", convert("10 KM"))
        assertTrue(SearchSystemCommand.PROFILE_WORK in SearchCommandMatcher.match("work mode"))
        assertTrue(SearchSystemCommand.PROFILE_WORK in SearchCommandMatcher.match("tryb praca"))
    }

    @Test
    fun releaseNotesInTheRightLanguage() {
        val polish = File("src/main/res/raw-pl/changelog.md").readText()
        val english = File("src/main/res/raw/changelog.md").readText()
        val body = "versionName: 7.2.0, versionCode: 132\n\n$polish\n## English\n\n$english"
        fun notes(text: String) = OtaReleaseParsing.parseChangelog("v7.2.0", text)
        assertEquals(notes(polish), notes(OtaReleaseParsing.notesFor(polish = true, body)))
        assertEquals(notes(english), notes(OtaReleaseParsing.notesFor(polish = false, body)))
        assertEquals("starsze wydanie", polish, OtaReleaseParsing.notesFor(polish = false, polish))
        fun sizes(n: ReleaseChangelog) = listOf(n.added.size, n.updated.size, n.fixed.size)
        assertEquals("obie listy mówią o tym samym", sizes(notes(polish)), sizes(notes(english)))
    }

    private fun date(pattern: String) =
        LocalDate.of(2026, 12, 24).format(DateTimeFormatter.ofPattern(AppText.datePattern(pattern), AppText.locale))
}
