package app.nivert.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMatcherTest {
    @Test
    fun normalizeStripsPolishDiacritics() {
        assertEquals("zdjecia", SearchMatcher.normalize("Zdjęcia"))
        assertEquals("zolty", SearchMatcher.normalize("Żółty"))
        assertEquals("lacznosc", SearchMatcher.normalize("Łączność"))
    }

    @Test
    fun missingLettersMatchSubsequence() {
        assertTrue(SearchMatcher.scoreMatch("chrme", "Chrome") > 0)
        assertTrue(SearchMatcher.scoreMatch("sptfy", "Spotify") > 0)
        assertTrue(SearchMatcher.scoreMatch("whtsp", "WhatsApp") > 0)
    }

    @Test
    fun transposedLettersAndTyposMatch() {
        assertTrue(SearchMatcher.scoreMatch("chorme", "Chrome") > 0)
        assertTrue(SearchMatcher.scoreMatch("gamil", "Gmail") > 0)
        assertTrue(SearchMatcher.scoreMatch("spotyfi", "Spotify") > 0)
        assertTrue(SearchMatcher.scoreMatch("whatsap", "WhatsApp") > 0)
    }

    @Test
    fun polishDiacriticFreeQueryMatchesLabel() {
        assertTrue(SearchMatcher.scoreMatch("zdjecia", "Zdjęcia") > 0)
        assertTrue(SearchMatcher.scoreMatch("wiadomosci", "Wiadomości") > 0)
    }

    @Test
    fun prefixRanksHigherThanSubstringAndTypo() {
        val prefix = SearchMatcher.scoreMatch("chr", "Chrome")
        val typo = SearchMatcher.scoreMatch("chrme", "Chrome")
        val cat = SearchMatcher.scoreMatch("narz", "Kalkulator", category = "Narzędzia")
        assertTrue(prefix > typo)
        assertTrue(typo > cat)
        assertTrue(cat > 0)
    }

    @Test
    fun acronymMatchesMultiWordApp() {
        assertTrue(SearchMatcher.scoreMatch("gm", "Google Maps") > 0)
    }

    @Test
    fun systemLabelFallbackWorksForRenamedApps() {
        assertTrue(SearchMatcher.scoreMatch("chrome", "Przeglądarka", systemLabel = "Chrome") > 0)
    }

    private fun found(query: String, vararg names: String) =
        SearchMatcher.results(names.toList(), score = { SearchMatcher.scoreMatch(query, it) }, usage = { 0 })

    @Test
    fun lettersScatteredAcrossWordsDoNotMatch() {
        assertEquals(0, SearchMatcher.scoreMatch("tik", "Notatki Keep"))
        assertEquals(listOf("TikTok"), found("tik", "Notatki Keep", "TikTok"))
    }

    /** Domysły pomagają przy literówce, a przy zwykłym trafieniu tylko zaśmiecają listę. */
    @Test
    fun guessesShowOnlyWithoutARealMatch() {
        assertEquals(listOf("Mapy"), found("map", "Mail", "Mapy", "Mlapka"))
        assertEquals(listOf("Mapy", "Google Maps"), found("map", "Google Maps", "Mapy", "Mail"))
        assertEquals(listOf("Chrome"), found("chorme", "Chrome", "Zegar"))
        assertEquals(listOf("Gmail"), found("gml", "Gmail", "Zegar"))
        assertEquals(listOf("Google Maps"), found("gm", "Google Maps", "Zegar"))
    }

    @Test
    fun guessInTheSystemNameIsStillAGuess() {
        val score = { name: String -> if (name == "Zapiski") SearchMatcher.scoreMatch("spotyfy", name, systemLabel = "Spotify") else SearchMatcher.scoreMatch("spotyfy", name) }
        assertEquals(listOf("Zapiski"), SearchMatcher.results(listOf("Zapiski", "Zegar"), score) { 0 })
        assertEquals(listOf("Spotyfy"), SearchMatcher.results(listOf("Zapiski", "Spotyfy"), score) { 0 })
    }

    @Test
    fun unrelatedQueryDoesNotMatch() {
        assertEquals(0, SearchMatcher.scoreMatch("xyz", "Spotify"))
        assertEquals("nazwa z samych znaków", 0, SearchMatcher.scoreMatch("tik", "..."))
        assertEquals(0, SearchMatcher.scoreMatch("chrme", "Kalkulator"))
        assertEquals(0, SearchMatcher.scoreMatch("zzzzzz", "Chrome"))
    }
}
