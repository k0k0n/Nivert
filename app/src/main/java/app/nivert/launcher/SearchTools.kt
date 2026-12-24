package app.nivert.launcher

import android.util.Log
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

data class ContactItem(
    val id: String,
    val name: String,
    val phoneNumber: String
)

object ContactsRepository {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

    suspend fun searchContacts(
        context: Context,
        query: String,
        limit: Int = 5
    ): List<ContactItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2 || !hasPermission(context)) return@withContext emptyList()

        val results = mutableListOf<ContactItem>()
        val seenKeys = mutableSetOf<String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?"
        val likeArg = "%$trimmed%"

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                arrayOf(likeArg, likeArg),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)

                while (cursor.moveToNext() && results.size < limit) {
                    val contactId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty().trim() else ""
                    val rawNumber = if (numIdx >= 0) cursor.getString(numIdx).orEmpty().trim() else ""
                    if (name.isEmpty() || rawNumber.isEmpty()) continue

                    val normalizedDigits = rawNumber.filter { it.isDigit() || it == '+' }
                    val dedupKey = "${name.lowercase()}_$normalizedDigits"
                    if (seenKeys.add(dedupKey)) {
                        results.add(
                            ContactItem(
                                id = "${contactId}_$normalizedDigits",
                                name = name,
                                phoneNumber = rawNumber
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("Nivert/Search", "Nieoczekiwany błąd operacji", e)
        }

        results
    }
}

object ClipboardHelper {
    fun copyText(context: Context, label: String, text: String) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText(label, text))
            LiquidToast.show(context, "Skopiowano: $text", Toast.LENGTH_SHORT)
        } catch (e: Exception) {
            Log.w("Nivert/Search", "Nieoczekiwany błąd operacji", e)
        }
    }
}

object SystemActions {
    fun dialNumber(context: Context, phone: String) {
        try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phone)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            LiquidToast.show(context, "Nie można otworzyć telefonu", Toast.LENGTH_SHORT)
        }
    }

    fun sendSms(context: Context, phone: String) {
        try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            LiquidToast.show(context, "Nie można otworzyć wiadomości", Toast.LENGTH_SHORT)
        }
    }

    fun openPage(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            LiquidToast.show(context, "Nie można otworzyć przeglądarki", Toast.LENGTH_SHORT)
        }
    }

    fun searchGoogle(context: Context, query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/search?q=$encoded")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            LiquidToast.show(context, "Nie można otworzyć przeglądarki", Toast.LENGTH_SHORT)
        }
    }
}


data class ConversionResult(
    val inputLabel: String,
    val outputValue: String,
    val categoryLabel: String
)

object NbpCurrencyHub {
    private const val PREFS_NAME = "nivert_nbp_rates_v1"
    private const val KEY_RATES_JSON = "rates_json"
    private const val KEY_EFFECTIVE_DATE = "effective_date"
    private const val KEY_FETCHED_MS = "fetched_ms"
    private const val REFRESH_INTERVAL_MS = 12L * 60L * 60L * 1000L

    val fallbackRatesToPln: Map<String, Double> = mapOf(
        "PLN" to 1.0,
        "EUR" to 4.28,
        "USD" to 3.98,
        "GBP" to 5.08,
        "CHF" to 4.54,
        "CZK" to 0.171,
        "NOK" to 0.365,
        "SEK" to 0.375,
        "DKK" to 0.574,
        "HUF" to 0.0105,
        "JPY" to 0.0262,
        "CAD" to 2.82,
        "AUD" to 2.55,
        "UAH" to 0.096,
        "TRY" to 0.114,
        "RON" to 0.860
    )

    @Volatile
    private var memoryRates: Map<String, Double>? = null

    @Volatile
    private var memoryDate: String? = null

    fun getCachedRates(context: Context): Pair<Map<String, Double>, String?> {
        memoryRates?.let { return it to memoryDate }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RATES_JSON, null)
        val date = prefs.getString(KEY_EFFECTIVE_DATE, null)
        val merged = fallbackRatesToPln.toMutableMap()
        if (!raw.isNullOrBlank()) {
            try {
                val obj = JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val code = keys.next().uppercase()
                    val v = obj.optDouble(code, -1.0)
                    if (v > 0.0) merged[code] = v
                }
            } catch (e: Exception) {
                Log.w("Nivert/Search", "Nieoczekiwany błąd operacji", e)
            }
        }
        memoryRates = merged
        memoryDate = date
        return merged to date
    }

    suspend fun refreshIfNeeded(context: Context): Pair<Map<String, Double>, String?> = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastMs = prefs.getLong(KEY_FETCHED_MS, 0L)
        if (System.currentTimeMillis() - lastMs < REFRESH_INTERVAL_MS && memoryRates != null) {
            return@withContext getCachedRates(context)
        }
        try {
            val conn = (URL("https://api.nbp.pl/api/exchangerates/tables/A/?format=json").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                val arr = JSONArray(body)
                if (arr.length() > 0) {
                    val table = arr.getJSONObject(0)
                    val effDate = table.optString("effectiveDate", "").takeIf { it.isNotBlank() }
                    val ratesArr = table.optJSONArray("rates")
                    if (ratesArr != null) {
                        val parsed = fallbackRatesToPln.toMutableMap()
                        val storeObj = JSONObject()
                        for (i in 0 until ratesArr.length()) {
                            val item = ratesArr.optJSONObject(i) ?: continue
                            val code = item.optString("code", "").uppercase()
                            val mid = item.optDouble("mid", -1.0)
                            if (code in fallbackRatesToPln && mid > 0.0) {
                                parsed[code] = mid
                                storeObj.put(code, mid)
                            }
                        }
                        prefs.edit()
                            .putString(KEY_RATES_JSON, storeObj.toString())
                            .putString(KEY_EFFECTIVE_DATE, effDate)
                            .putLong(KEY_FETCHED_MS, System.currentTimeMillis())
                            .apply()
                        memoryRates = parsed
                        memoryDate = effDate
                        return@withContext parsed to effDate
                    }
                }
            } else {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Log.w("Nivert/Search", "Nieoczekiwany błąd operacji", e)
        }
        getCachedRates(context)
    }
}

object UnitCurrencyConverter {
    private val currencyAliases = mapOf(
        "pln" to "PLN", "zl" to "PLN", "zł" to "PLN", "zloty" to "PLN", "złoty" to "PLN", "złote" to "PLN", "złotych" to "PLN",
        "eur" to "EUR", "euro" to "EUR", "€" to "EUR",
        "usd" to "USD", "$" to "USD", "dolar" to "USD", "dolary" to "USD", "dolarów" to "USD", "dolarow" to "USD",
        "gbp" to "GBP", "£" to "GBP", "funt" to "GBP", "funty" to "GBP", "funtów" to "GBP", "funtow" to "GBP",
        "chf" to "CHF", "frank" to "CHF", "franki" to "CHF", "franków" to "CHF", "frankow" to "CHF",
        "czk" to "CZK", "kc" to "CZK", "kč" to "CZK", "koron" to "CZK", "korony" to "CZK", "korona" to "CZK",
        "nok" to "NOK", "sek" to "SEK", "dkk" to "DKK",
        "huf" to "HUF", "forint" to "HUF", "forinty" to "HUF", "forintów" to "HUF",
        "jpy" to "JPY", "jen" to "JPY", "jeny" to "JPY", "¥" to "JPY",
        "cad" to "CAD", "aud" to "AUD",
        "uah" to "UAH", "hrywna" to "UAH", "hrywny" to "UAH", "hrywien" to "UAH",
        "try" to "TRY", "lira" to "TRY", "liry" to "TRY",
        "ron" to "RON", "lej" to "RON", "leje" to "RON"
    )

    private val lengthToMeters = mapOf(
        "mm" to 0.001, "cm" to 0.01,
        "m" to 1.0, "metr" to 1.0, "metry" to 1.0, "metrów" to 1.0, "metrow" to 1.0,
        "km" to 1000.0,
        "mi" to 1609.344, "mil" to 1609.344, "mile" to 1609.344,
        "yd" to 0.9144, "jard" to 0.9144, "jardy" to 0.9144,
        "ft" to 0.3048, "stopa" to 0.3048, "stopy" to 0.3048, "stóp" to 0.3048,
        "in" to 0.0254, "inch" to 0.0254, "cal" to 0.0254, "cale" to 0.0254, "cali" to 0.0254
    )

    private val weightToGrams = mapOf(
        "mg" to 0.001,
        "g" to 1.0, "gram" to 1.0, "gramy" to 1.0,
        "dag" to 10.0, "dkg" to 10.0,
        "kg" to 1000.0,
        "t" to 1_000_000.0, "tona" to 1_000_000.0, "tony" to 1_000_000.0,
        "lb" to 453.59237, "lbs" to 453.59237,
        "oz" to 28.34952, "uncja" to 28.34952, "uncje" to 28.34952
    )

    private val volumeToMl = mapOf(
        "ml" to 1.0, "cl" to 10.0, "dl" to 100.0,
        "l" to 1000.0, "litr" to 1000.0, "litry" to 1000.0, "litrów" to 1000.0, "litrow" to 1000.0,
        "gal" to 3785.41, "floz" to 29.5735,
        "cup" to 250.0, "szklanka" to 250.0, "szklanki" to 250.0, "szklanek" to 250.0,
        "tbsp" to 15.0, "łyżka" to 15.0, "lyzka" to 15.0, "łyżki" to 15.0, "lyzki" to 15.0,
        "tsp" to 5.0, "łyżeczka" to 5.0, "lyzeczka" to 5.0, "łyżeczki" to 5.0, "lyzeczki" to 5.0
    )

    private val areaToSqMeters = mapOf(
        "mm2" to 1e-6, "mm²" to 1e-6,
        "cm2" to 1e-4, "cm²" to 1e-4,
        "m2" to 1.0, "m²" to 1.0,
        "a" to 100.0, "ar" to 100.0, "ary" to 100.0, "arów" to 100.0, "arow" to 100.0,
        "ha" to 10_000.0, "hektar" to 10_000.0, "hektary" to 10_000.0, "hektarów" to 10_000.0,
        "km2" to 1_000_000.0, "km²" to 1_000_000.0,
        "ft2" to 0.092903, "ft²" to 0.092903,
        "acre" to 4046.856, "akr" to 4046.856, "akry" to 4046.856, "akrów" to 4046.856
    )

    private val dataToBytes = mapOf(
        "b" to 1.0,
        "kb" to 1024.0,
        "mb" to 1024.0 * 1024.0,
        "gb" to 1024.0 * 1024.0 * 1024.0,
        "tb" to 1024.0 * 1024.0 * 1024.0 * 1024.0
    )

    private val transferToMbps = mapOf(
        "kbps" to 0.001,
        "mbps" to 1.0,
        "gbps" to 1000.0,
        "mb/s" to 8.0,
        "mbs" to 8.0,
        "kb/s" to 0.008,
        "gb/s" to 8000.0
    )

    private val timeToSeconds = mapOf(
        "s" to 1.0, "sek" to 1.0, "sekund" to 1.0, "sekundy" to 1.0,
        "min" to 60.0, "minut" to 60.0, "minuty" to 60.0,
        "h" to 3600.0, "godz" to 3600.0, "godzin" to 3600.0, "godziny" to 3600.0,
        "d" to 86400.0, "dni" to 86400.0, "dzień" to 86400.0, "dzien" to 86400.0,
        "tyg" to 604800.0, "tydz" to 604800.0, "wk" to 604800.0
    )

    private val energyToKj = mapOf(
        "kj" to 1.0,
        "kcal" to 4.184,
        "wh" to 3.6,
        "kwh" to 3600.0
    )

    private val powerToKw = mapOf(
        "kw" to 1.0,
        "hp" to 0.74569987, "bhp" to 0.74569987,
        "ps" to 0.73549875, "konie" to 0.73549875, "koni" to 0.73549875, "km_hp" to 0.73549875
    )

    private val pressureToBar = mapOf(
        "bar" to 1.0, "bary" to 1.0,
        "psi" to 0.06894757,
        "kpa" to 0.01,
        "hpa" to 0.001,
        "atm" to 1.01325
    )

    private val speedToKmh = mapOf(
        "kmh" to 1.0, "km/h" to 1.0,
        "mph" to 1.609344,
        "m/s" to 3.6,
        "kt" to 1.852, "kn" to 1.852, "węzły" to 1.852, "wezly" to 1.852
    )

    private val pattern = Regex(
        """^\s*(-?\d+(?:[.,]\d+)?)\s*([a-zA-Z0-9ąćęłńóśźż€$£¥/°²]+)(?:\s+(?:na|to|w|in|->|=)\s+([a-zA-Z0-9ąćęłńóśźż€$£¥/°²]+))?\s*$"""
    )

    fun evaluate(
        rawQuery: String,
        ratesToPln: Map<String, Double> = NbpCurrencyHub.fallbackRatesToPln,
        nbpDate: String? = null
    ): ConversionResult? {
        val m = pattern.matchEntire(rawQuery.trim()) ?: return null
        val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val fromOrig = m.groupValues[2].removePrefix("°")
        val toOrig = m.groupValues[3].removePrefix("°")
        val fromRaw = if (fromOrig == "KM") "km_hp" else fromOrig.lowercase()
        val toRaw = if (toOrig == "KM") "km_hp" else toOrig.lowercase()

        val fromCurCode = currencyAliases[fromRaw]
        if (fromCurCode != null) {
            val fromRate = ratesToPln[fromCurCode] ?: return null
            val targetCode = when {
                toRaw.isNotEmpty() -> currencyAliases[toRaw] ?: return null
                fromCurCode == "PLN" -> "EUR"
                else -> "PLN"
            }
            val toRate = ratesToPln[targetCode] ?: return null
            if (fromCurCode == targetCode) return null
            val res = value * fromRate / toRate
            val cat = if (!nbpDate.isNullOrBlank()) "WALUTA • KURS NBP ($nbpDate)" else "WALUTA (OFFLINE)"
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromCurCode",
                outputValue = "${formatNum(res, 2)} $targetCode",
                categoryLabel = cat
            )
        }

        if (fromRaw in setOf("c", "f", "k")) {
            val target = when {
                toRaw in setOf("c", "f", "k") -> toRaw
                fromRaw == "c" -> "f"
                else -> "c"
            }
            if (fromRaw == target) return null
            val celsius = when (fromRaw) {
                "c" -> value
                "f" -> (value - 32.0) * 5.0 / 9.0
                else -> value - 273.15
            }
            val out = when (target) {
                "c" -> celsius
                "f" -> celsius * 9.0 / 5.0 + 32.0
                else -> celsius + 273.15
            }
            val unitSuffix = if (target == "k") "K" else "°${target.uppercase()}"
            return ConversionResult(
                inputLabel = "${formatNum(value)} ${if (fromRaw == "k") "K" else "°${fromRaw.uppercase()}"}",
                outputValue = "${formatNum(out, 1)} $unitSuffix",
                categoryLabel = "TEMPERATURA"
            )
        }

        val fromPow = powerToKw[fromRaw]
        if (fromPow != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in powerToKw -> toRaw
                fromRaw == "kw" -> "km_hp"
                else -> "kw"
            }
            val toPow = powerToKw[target] ?: return null
            if (fromPow == toPow) return null
            val res = value * fromPow / toPow
            val inLbl = if (fromRaw == "km_hp") "KM" else if (fromRaw == "kw") "kW" else fromRaw
            val outLbl = if (target == "km_hp") "KM" else if (target == "kw") "kW" else target
            return ConversionResult(
                inputLabel = "${formatNum(value)} $inLbl",
                outputValue = "${formatNum(res, 1)} $outLbl",
                categoryLabel = "MOC SILNIKA"
            )
        }

        val fromPres = pressureToBar[fromRaw]
        if (fromPres != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in pressureToBar -> toRaw
                fromRaw == "bar" || fromRaw == "bary" -> "psi"
                else -> "bar"
            }
            val toPres = pressureToBar[target] ?: return null
            if (fromPres == toPres) return null
            val res = value * fromPres / toPres
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = "CIŚNIENIE"
            )
        }

        val fromArea = areaToSqMeters[fromRaw]
        if (fromArea != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in areaToSqMeters -> toRaw
                fromRaw in setOf("ha", "hektar", "hektary", "hektarów") -> "m²"
                fromRaw in setOf("a", "ar", "ary", "arów", "arow") -> "m²"
                fromRaw in setOf("m2", "m²") -> "ft²"
                else -> "m²"
            }
            val toArea = areaToSqMeters[target] ?: return null
            if (fromArea == toArea) return null
            val res = value * fromArea / toArea
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = "POWIERZCHNIA"
            )
        }

        val fromTr = transferToMbps[fromRaw]
        if (fromTr != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in transferToMbps -> toRaw
                fromRaw in setOf("mbps", "gbps", "kbps") -> "MB/s"
                else -> "Mbps"
            }
            val toTr = transferToMbps[target.lowercase()] ?: return null
            if (fromTr == toTr) return null
            val res = value * fromTr / toTr
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromOrig",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = "TRANSFER DANYCH"
            )
        }

        val fromData = dataToBytes[fromRaw]
        if (fromData != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in dataToBytes -> toRaw
                fromRaw == "tb" -> "gb"
                fromRaw == "gb" -> "mb"
                fromRaw == "mb" -> "gb"
                fromRaw == "kb" -> "mb"
                else -> "kb"
            }
            val toData = dataToBytes[target] ?: return null
            if (fromData == toData) return null
            val res = value * fromData / toData
            return ConversionResult(
                inputLabel = "${formatNum(value)} ${fromRaw.uppercase()}",
                outputValue = "${formatNum(res, 2)} ${target.uppercase()}",
                categoryLabel = "DANE"
            )
        }

        val fromTime = timeToSeconds[fromRaw]
        if (fromTime != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in timeToSeconds -> toRaw
                fromRaw in setOf("h", "godz", "godzin", "godziny") -> "min"
                fromRaw in setOf("min", "minut", "minuty") -> "h"
                fromRaw in setOf("d", "dni", "dzień", "dzien") -> "h"
                fromRaw in setOf("tyg", "tydz", "wk") -> "dni"
                else -> "min"
            }
            val toTime = timeToSeconds[target] ?: return null
            if (fromTime == toTime) return null
            val res = value * fromTime / toTime
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = "CZAS"
            )
        }

        val fromEn = energyToKj[fromRaw]
        if (fromEn != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in energyToKj -> toRaw
                fromRaw == "kcal" -> "kJ"
                fromRaw == "kj" -> "kcal"
                fromRaw == "kwh" -> "kcal"
                else -> "kWh"
            }
            val toEn = energyToKj[target.lowercase()] ?: return null
            if (fromEn == toEn) return null
            val res = value * fromEn / toEn
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromOrig",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = "ENERGIA"
            )
        }

        val fromLen = lengthToMeters[fromRaw]
        if (fromLen != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in lengthToMeters -> toRaw
                fromRaw == "km" -> "mi"
                fromRaw in setOf("mi", "mil", "mile") -> "km"
                fromRaw in setOf("in", "inch", "cal", "cale", "cali") -> "cm"
                fromRaw == "cm" -> "in"
                fromRaw in setOf("ft", "stopa", "stopy", "stóp", "yd", "jard", "jardy") -> "m"
                else -> "ft"
            }
            val toLen = lengthToMeters[target] ?: return null
            if (fromLen == toLen) return null
            val res = value * fromLen / toLen
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = "DŁUGOŚĆ"
            )
        }

        val fromW = weightToGrams[fromRaw]
        if (fromW != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in weightToGrams -> toRaw
                fromRaw == "kg" -> "lb"
                fromRaw in setOf("lb", "lbs") -> "kg"
                fromRaw in setOf("t", "tona", "tony") -> "kg"
                fromRaw in setOf("dag", "dkg") -> "g"
                fromRaw in setOf("g", "gram", "gramy") -> "oz"
                else -> "g"
            }
            val toW = weightToGrams[target] ?: return null
            if (fromW == toW) return null
            val res = value * fromW / toW
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = "MASA"
            )
        }

        val fromVol = volumeToMl[fromRaw]
        if (fromVol != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in volumeToMl -> toRaw
                fromRaw in setOf("l", "litr", "litry", "litrów", "litrow") -> "gal"
                fromRaw == "gal" -> "l"
                fromRaw in setOf("cup", "szklanka", "szklanki", "szklanek", "tbsp", "łyżka", "lyzka", "łyżki", "lyzki", "tsp", "łyżeczka", "lyzeczka", "łyżeczki", "lyzeczki") -> "ml"
                fromRaw == "ml" -> "floz"
                else -> "ml"
            }
            val toVol = volumeToMl[target] ?: return null
            if (fromVol == toVol) return null
            val res = value * fromVol / toVol
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = "OBJĘTOŚĆ / KUCHNIA"
            )
        }

        val fromSpd = speedToKmh[fromRaw]
        if (fromSpd != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in speedToKmh -> toRaw
                fromRaw == "mph" || fromRaw in setOf("kt", "kn", "węzły", "wezly") -> "km/h"
                else -> "mph"
            }
            val toSpd = speedToKmh[target] ?: return null
            if (fromSpd == toSpd) return null
            val res = value * fromSpd / toSpd
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 1)} $target",
                categoryLabel = "PRĘDKOŚĆ"
            )
        }

        return null
    }

    private fun formatNum(value: Double, scale: Int = 2): String {
        val cleaned = if (abs(value) < 1e-9) 0.0 else value
        return try {
            BigDecimal.valueOf(cleaned)
                .setScale(scale, RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString()
        } catch (_: Exception) {
            cleaned.toString()
        }
    }
}

enum class SearchSystemCommand(
    val title: String,
    val subtitle: String,
    val icon: LiquidIconKind,
    val keywords: List<String>
) {
    FLASHLIGHT("Przełącz latarkę", "Szybka akcja systemowa", LiquidIconKind.FLASHLIGHT, listOf("latarka", "flashlight", "torch")),
    WIFI("Panel Wi-Fi / Internet", "Otwórz szybkie połączenia", LiquidIconKind.WIFI, listOf("wifi", "wi-fi", "internet", "sieć", "siec")),
    BLUETOOTH("Ustawienia Bluetooth", "Połącz słuchawki lub auto", LiquidIconKind.BLUETOOTH, listOf("bluetooth", "bt", "słuchawki")),
    RINGER("Przełącz tryb dźwięku", "Dźwięk / Wibracje / Wyciszenie", LiquidIconKind.SOUND_ON, listOf("dźwięk", "dzwiek", "wycisz", "wibracje", "mute")),
    BACKUP("Pełna kopia (.nivertbackup)", "Eksport z opcjonalnym szyfrowaniem AES-256", LiquidIconKind.UPLOAD, listOf("backup", "kopia", "eksport")),
    PROFILE_NORMAL("Tryb pulpitu: Normalny", "Pokaż wszystkie strony pulpitu", LiquidIconKind.WIDGET_GRID, listOf("tryb normalny", "profil normalny", "normalny")),
    PROFILE_WORK("Tryb pulpitu: Praca", "Przełącz pulpit na profil Praca", LiquidIconKind.LAYERS, listOf("tryb praca", "profil praca", "praca")),
    PROFILE_PRIVATE("Tryb pulpitu: Prywatnie", "Przełącz pulpit na profil Prywatnie", LiquidIconKind.HOME, listOf("tryb prywatny", "tryb prywatnie", "profil prywatny", "prywatnie")),
    PROFILE_NIGHT("Tryb pulpitu: Noc", "Przełącz pulpit na profil Noc", LiquidIconKind.SPARKLES, listOf("tryb noc", "profil noc", "nocny")),
    SETTINGS("Ustawienia Nivert", "Wygląd, szkło, ikony, gesty i OTA", LiquidIconKind.SETTINGS, listOf("ustawienia", "nivert", "launcher", "szkło", "szklo", "motyw", "ota", "pulpit", "siatka"))
}

object SearchCommandMatcher {
    fun match(rawQuery: String): List<SearchSystemCommand> {
        val q = rawQuery.trim().lowercase()
        if (q.length < 2) return emptyList()
        return SearchSystemCommand.entries.filter { cmd ->
            cmd.keywords.any { kw -> kw.contains(q) || q.contains(kw) }
        }.take(3)
    }
}

object SearchHistory {
    private const val PREFS_NAME = "nivert_search_history"
    private const val KEY_RECENT = "recent_queries_v1"

    fun load(context: Context): List<String> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RECENT, "")
            .orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(5)
    }

    fun record(context: Context, query: String): List<String> {
        val clean = query.trim()
        if (clean.length < 2) return load(context)
        val updated = (listOf(clean) + load(context).filterNot { it.equals(clean, ignoreCase = true) }).take(5)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECENT, updated.joinToString("\n"))
            .apply()
        return updated
    }

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_RECENT)
            .apply()
    }
}
