package app.nivert.launcher

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Currency

/** Kursy przeliczone na złotówki, wspólne dla widżetu i wyszukiwarki. Bez [date] to tylko zgrubne wartości wpisane w kod. */
internal data class CurrencyRates(val toPln: Map<String, Double>, val date: String?)

/** Tyle [value] waluty domowej kosztuje [per] jednostek obcej. */
internal data class CurrencyQuote(val code: String, val per: Int, val value: Double)

internal enum class RateSource(val title: String, val url: String) {
    NBP("NBP", "https://api.nbp.pl/api/exchangerates/tables/A/?format=json"),
    WORLD("exchangerate-api.com", "https://open.er-api.com/v6/latest/PLN");

    companion object {
        /** W Polsce liczy się kurs NBP. Reszta świata dostaje średnie kursy rynkowe, ok. 160 walut. */
        fun of(homeCurrency: String): RateSource = if (homeCurrency == "PLN") NBP else WORLD
    }
}

/** Waluty wybrane do widżetu i przelicznika. */
internal object CurrencyList {
    const val MOST = 8
    private const val USUAL = 5
    private val CODE = Regex("[A-Z]{3}")

    fun clean(codes: List<String>): List<String> = codes.map { it.trim().uppercase() }.filter { CODE.matches(it) }.distinct().take(MOST)

    /** Bez własnego wyboru: najczęściej szukane. Waluta domowa stoi zawsze osobno. */
    fun shown(chosen: List<String>, home: String): List<String> =
        chosen.filter { it != home }.ifEmpty { CurrencyHub.shownCodes(home, USUAL) }

    /** Ostatnia zostaje, bo pusty wybór znaczy „pokaż najczęstsze” i usunięte waluty by wróciły. */
    fun without(shown: List<String>, code: String): List<String> = if (shown.size > 1) shown - code else shown

    fun with(shown: List<String>, code: String): List<String> = clean(shown + code)

    fun higher(shown: List<String>, code: String): List<String> {
        val at = shown.indexOf(code)
        return if (at <= 0) shown else shown.toMutableList().apply { add(at - 1, removeAt(at)) }
    }
}

internal object CurrencyHub {
    private const val PREFS_NAME = "nivert_nbp_rates_v1"
    private const val KEY_RATES_JSON = "rates_json"
    private const val KEY_EFFECTIVE_DATE = "effective_date"
    private const val KEY_FETCHED_MS = "fetched_ms"
    private const val KEY_SOURCE = "source"
    private const val REFRESH_INTERVAL_MS = 12L * 60L * 60L * 1000L

    val roughRatesToPln: Map<String, Double> = mapOf(
        "PLN" to 1.0, "EUR" to 4.28, "USD" to 3.98, "GBP" to 5.08, "CHF" to 4.54, "CZK" to 0.171,
        "NOK" to 0.365, "SEK" to 0.375, "DKK" to 0.574, "HUF" to 0.0105, "JPY" to 0.0262, "CAD" to 2.82,
        "AUD" to 2.55, "UAH" to 0.096, "TRY" to 0.114, "RON" to 0.860
    )

    @Volatile
    private var memory: CurrencyRates? = null

    fun home(context: Context): String = Region.currency(Region.locale(context))

    fun cached(context: Context): CurrencyRates {
        memory?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = try {
            prefs.getString(KEY_RATES_JSON, null)?.let { ratesOf(JSONObject(it)) }.orEmpty()
        } catch (e: Exception) {
            Log.w("Nivert/Currency", "Nie udało się odczytać zapisanych kursów", e)
            emptyMap()
        }
        val date = prefs.getString(KEY_EFFECTIVE_DATE, null).takeIf { stored.isNotEmpty() }
        return CurrencyRates(roughRatesToPln + stored, date).also { memory = it }
    }

    suspend fun refreshIfNeeded(context: Context): CurrencyRates = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val source = RateSource.of(home(context))
        val fresh = System.currentTimeMillis() - prefs.getLong(KEY_FETCHED_MS, 0L) in 0 until REFRESH_INTERVAL_MS
        if (fresh && prefs.getString(KEY_SOURCE, RateSource.NBP.name) == source.name) return@withContext cached(context)
        try {
            val parsed = parse(source, download(source.url))
            if (parsed != null) {
                prefs.edit()
                    .putString(KEY_RATES_JSON, JSONObject(parsed.toPln).toString())
                    .putString(KEY_EFFECTIVE_DATE, parsed.date)
                    .putString(KEY_SOURCE, source.name)
                    .putLong(KEY_FETCHED_MS, System.currentTimeMillis())
                    .apply()
                memory = parsed.copy(toPln = roughRatesToPln + parsed.toPln)
            }
        } catch (e: Exception) {
            Log.w("Nivert/Currency", "Nie udało się pobrać kursów", e)
        }
        cached(context)
    }

    private fun download(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/json")
        }
        return try {
            check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
            BackupLimits.readText(conn.inputStream, BackupLimits.MAX_RATES_BYTES)
        } finally {
            conn.disconnect()
        }
    }

    fun parse(source: RateSource, body: String): CurrencyRates? = when (source) {
        RateSource.NBP -> {
            val table = JSONArray(body).optJSONObject(0)
            val rows = table?.optJSONArray("rates")
            val rates = buildMap {
                for (i in 0 until (rows?.length() ?: 0)) {
                    val row = rows?.optJSONObject(i) ?: continue
                    val mid = row.optDouble("mid", -1.0)
                    if (mid > 0.0) put(row.optString("code").uppercase(), mid)
                }
            }
            if (rates.isEmpty()) null else CurrencyRates(rates + ("PLN" to 1.0), table?.optString("effectiveDate")?.ifBlank { null })
        }
        RateSource.WORLD -> {
            val root = JSONObject(body)
            // Tabela mówi, ile obcej waluty jest warta złotówka, a my trzymamy odwrotność.
            val rates = root.optJSONObject("rates")?.let(::ratesOf).orEmpty().mapValues { 1.0 / it.value }
            val updated = root.optLong("time_last_update_unix", 0L)
            if (root.optString("result") != "success" || rates.isEmpty() || updated <= 0L) null
            else CurrencyRates(rates, Instant.ofEpochSecond(updated).atZone(ZoneOffset.UTC).toLocalDate().toString())
        }
    }

    private fun ratesOf(json: JSONObject): Map<String, Double> = buildMap {
        for (code in json.keys()) {
            val rate = json.optDouble(code, -1.0)
            if (rate > 0.0) put(code.uppercase(), rate)
        }
    }

    /** Waluty na widżecie: najczęściej szukane, bez własnej. */
    fun shownCodes(home: String, count: Int): List<String> {
        val order = if (home == "PLN") listOf("EUR", "USD", "CHF", "GBP", "CZK")
        else listOf("USD", "EUR", "GBP", "JPY", "CHF", "CAD")
        return order.filter { it != home }.take(count)
    }

    /** null, gdy nie ma prawdziwego kursu. Zgrubne liczby z kodu na widżecie wyglądałyby jak dzisiejsze. */
    fun quote(code: String, home: String, rates: CurrencyRates): CurrencyQuote? {
        if (rates.date == null) return null
        val from = rates.toPln[code] ?: return null
        val to = rates.toPln[home] ?: return null
        val one = from / to
        return if (one < 0.05) CurrencyQuote(code, 100, one * 100.0) else CurrencyQuote(code, 1, one)
    }

    /** Null bez prawdziwego kursu. */
    fun convert(amount: Double, from: String, to: String, rates: CurrencyRates): Double? {
        if (from == to) return amount
        if (rates.date == null) return null
        return amount * (rates.toPln[from] ?: return null) / (rates.toPln[to] ?: return null)
    }

    /** Kwota w przeliczniku. [grouped] rozdziela tysiące, a do pola wpisywania idzie bez nich. */
    fun amount(value: Double, grouped: Boolean = true): String {
        val decimals = if (value != 0.0 && value < 0.1) 4 else 2
        return "%${if (grouped) "," else ""}.${decimals}f".format(AppText.locale, value)
    }

    /** Same cyfry i jeden przecinek albo kropka. */
    fun cleanAmount(typed: String): String {
        var point = false
        return typed.filter { c -> c.isDigit() || (c == ',' || c == '.') && !point.also { point = true } }.take(12)
    }

    fun numberOf(typed: String): Double = typed.replace(',', '.').toDoubleOrNull() ?: 0.0

    fun nameOf(code: String): String = try {
        Currency.getInstance(code).getDisplayName(AppText.locale).replaceFirstChar { it.uppercase(AppText.locale) }
    } catch (_: IllegalArgumentException) {
        code
    }

    /** Waluty do dodania. Bez wpisanego słowa: te, o które pyta się najczęściej. */
    fun toAdd(typed: String, taken: List<String>, rates: CurrencyRates, most: Int = 6): List<String> {
        val word = typed.trim()
        val free = rates.toPln.keys.filter { it !in taken }
        if (word.isEmpty()) return roughRatesToPln.keys.filter { it in free }.take(most)
        return free.map { it to nameOf(it) }
            .filter { (code, name) -> code.startsWith(word, ignoreCase = true) || name.split(' ').any { it.startsWith(word, ignoreCase = true) } }
            .sortedWith(compareBy({ !it.first.startsWith(word, ignoreCase = true) }, { it.first !in roughRatesToPln }, { it.second }))
            .take(most).map { it.first }
    }

    fun format(value: Double): String {
        val decimals = when {
            value >= 1000.0 -> 0
            value >= 100.0 -> 1
            value >= 1.0 -> 2
            else -> 3
        }
        return "%.${decimals}f".format(AppText.locale, value)
    }

    fun dateLabel(iso: String): String = try {
        LocalDate.parse(iso).format(DateTimeFormatter.ofPattern(AppText.datePattern("d MMM"), AppText.locale))
    } catch (_: Exception) {
        iso
    }
}
