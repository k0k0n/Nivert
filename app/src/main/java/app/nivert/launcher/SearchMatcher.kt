package app.nivert.launcher

import java.text.Normalizer
import java.util.Locale

/**
 * Wyszukiwanie aplikacji w Search odporne na literówki i brak polskich znaków.
 *
 * Obsługuje kolejno (od najwyższego priorytetu):
 * 1. dokładny prefiks nazwy („chr” → Chrome),
 * 2. prefiks jednego ze słów („map” → Google Maps),
 * 3. podciąg w nazwie („tube” → YouTube),
 * 4. inicjały/akronim („gm” → Google Maps),
 * 5. podsekwencję z brakującymi literami w jednym słowie („chrme” → Chrome, „sptfy” → Spotify),
 * 6. literówki i przestawione litery przez odległość Damerau–Levenshteina („chorme” → Chrome, „gamil” → Gmail),
 * 7. dopasowanie po kategorii („gry”, „finanse”).
 *
 * Punkty 5 i 6 to domysły: [results] pokazuje je tylko wtedy, gdy żadna nazwa nie zawiera wpisanego tekstu.
 *
 * Czysty Kotlin bez zależności Androida — testowane w SearchMatcherTest.
 */
object SearchMatcher {
    private val COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val WORD_SPLIT = Regex("[\\s._\\-/]+")

    /** Wyniki domysłów: niżej niż każde prawdziwe trafienie w nazwę, wyżej niż kategoria. */
    private val GUESS = 241..569

    /** Pasujące pozycje, najlepsze na początku, a przy równym wyniku te częściej używane. */
    fun <T> results(items: List<T>, score: (T) -> Int, usage: (T) -> Int): List<T> {
        val found = items.map { it to score(it) }.filter { it.second > 0 }
        val isSure = found.any { it.second > GUESS.last }
        return found
            .filterNot { isSure && it.second in GUESS }
            .sortedWith(compareByDescending<Pair<T, Int>> { it.second }.thenByDescending { usage(it.first) })
            .map { it.first }
    }

    fun normalize(raw: String): String {
        if (raw.isEmpty()) return ""
        val lower = raw.trim().lowercase(Locale.ROOT)
            .replace('ł', 'l')
        val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
        return COMBINING_MARKS.replace(decomposed, "")
    }

    /**
     * Zwraca wynik dopasowania > 0 albo 0, gdy brak trafienia.
     * Wyższy wynik = lepsze dopasowanie.
     */
    fun scoreMatch(
        rawQuery: String,
        label: String,
        category: String = "",
        systemLabel: String = ""
    ): Int {
        val q = normalize(rawQuery)
        if (q.isEmpty()) return 1

        val labelScore = scoreSingleText(q, normalize(label))
        val sysScore = if (systemLabel.isNotBlank() && !systemLabel.equals(label, ignoreCase = true)) {
            val s = scoreSingleText(q, normalize(systemLabel))
            if (s > 0) (s - 40).coerceAtLeast(1) else 0
        } else {
            0
        }
        val bestNameScore = maxOf(labelScore, sysScore)
        if (bestNameScore > 0) return bestNameScore

        val normCat = normalize(category)
        if (normCat.isNotEmpty()) {
            if (normCat.startsWith(q)) return 230
            if (normCat.contains(q)) return 180
        }
        return 0
    }

    private fun scoreSingleText(q: String, text: String): Int {
        if (text.isEmpty()) return 0

        if (text.startsWith(q)) {
            val lenBonus = (30 - (text.length - q.length)).coerceIn(0, 30)
            return 1000 + lenBonus
        }

        val words = text.split(WORD_SPLIT).filter { it.isNotEmpty() }

        if (words.any { it.startsWith(q) }) {
            return 850
        }

        val subIdx = text.indexOf(q)
        if (subIdx >= 0) {
            return (720 - subIdx * 4).coerceAtLeast(660)
        }

        if (q.length >= 2 && words.size >= q.length) {
            val initials = words.map { it[0] }.joinToString("")
            if (initials.startsWith(q)) return 620
        }

        if (q.length >= 3) {
            // Tylko w jednym słowie i od jego początku. Inaczej „tik” trafiało w „noTatkI Keep”.
            val subseqScore = words.withIndex().maxOfOrNull { (i, word) -> scoreSubsequence(q, word, isFirst = i == 0) } ?: 0
            if (subseqScore > 0) return subseqScore
        }

        val maxDist = when {
            q.length in 3..5 -> 1
            q.length >= 6 -> 2
            else -> 0
        }
        if (maxDist > 0) {
            var bestDist = maxDist + 1
            val candidates = buildList {
                add(text)
                addAll(words)
                if (text.length > q.length) add(text.substring(0, q.length))
                words.forEach { w -> if (w.length > q.length) add(w.substring(0, q.length)) }
            }
            for (cand in candidates) {
                if (kotlin.math.abs(cand.length - q.length) > maxDist) continue
                val d = damerauLevenshtein(q, cand, maxDist)
                if (d < bestDist) bestDist = d
                if (bestDist == 1) break
            }
            if (bestDist <= maxDist) {
                return 420 - bestDist * 70
            }
        }

        return 0
    }

    private fun scoreSubsequence(q: String, text: String, isFirst: Boolean): Int {
        if (text[0] != q[0]) return 0
        var qi = 0
        var firstPos = -1
        var lastPos = -1
        var maxGap = 0
        for (ti in text.indices) {
            if (text[ti] == q[qi]) {
                if (firstPos < 0) firstPos = ti
                if (lastPos >= 0) {
                    val gap = ti - lastPos - 1
                    if (gap > maxGap) maxGap = gap
                }
                lastPos = ti
                qi++
                if (qi == q.length) break
            }
        }
        if (qi < q.length) return 0
        val span = lastPos - firstPos + 1
        if (maxGap > 3 || span > q.length * 2 + 1) return 0
        val startBonus = if (isFirst) 40 else 0
        return (520 + startBonus - (span - q.length) * 14).coerceAtLeast(440)
    }

    internal fun damerauLevenshtein(a: String, b: String, limit: Int): Int {
        val m = a.length
        val n = b.length
        if (kotlin.math.abs(m - n) > limit) return limit + 1
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in 0..m) dp[i][0] = i
        for (j in 0..n) dp[0][j] = j

        for (i in 1..m) {
            var rowMin = Int.MAX_VALUE
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var best = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    best = minOf(best, dp[i - 2][j - 2] + 1)
                }
                dp[i][j] = best
                if (best < rowMin) rowMin = best
            }
            if (rowMin > limit) return limit + 1
        }
        return dp[m][n]
    }
}
