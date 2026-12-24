package app.nivert.launcher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BaselineProfileTest {
    private val classRuleRegex = Regex("""^L[A-Za-z0-9_/$*]+;$""")
    private val methodRuleRegex = Regex("""^[HSP]+L[A-Za-z0-9_/$*]+;->[A-Za-z0-9_<>$*]+\([A-Za-z0-9_/;$\[*]*\)[A-Za-z0-9_/;$\[*]+$""")

    @Test
    fun baselineProfileHasValidArtHrfRules() {
        val file = File("src/main/baseline-prof.txt")
        assertTrue("Brak pliku ${file.absolutePath}", file.exists())
        val rules = file.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        assertTrue("Profil musi obejmować cały launcher", rules.any { it == "HSPLapp/nivert/launcher/**;->**(**)**" })
        rules.forEach { rule ->
            val valid = classRuleRegex.matches(rule) || methodRuleRegex.matches(rule)
            assertTrue("Niepoprawna reguła HRF w baseline-prof.txt: $rule", valid)
        }
    }
}
