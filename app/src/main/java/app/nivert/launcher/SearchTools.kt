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
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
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
            LiquidToast.show(context, str(R.string.copied, text), Toast.LENGTH_SHORT)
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
            LiquidToast.show(context, str(R.string.could_not_open_the_phone_app), Toast.LENGTH_SHORT)
        }
    }

    fun sendSms(context: Context, phone: String) {
        try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(phone)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            LiquidToast.show(context, str(R.string.could_not_open_messages), Toast.LENGTH_SHORT)
        }
    }

    fun openNotificationSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            LiquidToast.show(context, str(R.string.turn_on_nivert_notifications_in_android), Toast.LENGTH_LONG)
        }
    }

    fun openPage(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            LiquidToast.show(context, str(R.string.could_not_open_the_browser), Toast.LENGTH_SHORT)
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
            LiquidToast.show(context, str(R.string.could_not_open_the_browser), Toast.LENGTH_SHORT)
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
        "eur" to "EUR", "euro" to "EUR", "euros" to "EUR", "€" to "EUR",
        "usd" to "USD", "$" to "USD", "dolar" to "USD", "dolary" to "USD", "dolarów" to "USD", "dolarow" to "USD", "dollar" to "USD", "dollars" to "USD",
        "gbp" to "GBP", "£" to "GBP", "funt" to "GBP", "funty" to "GBP", "funtów" to "GBP", "funtow" to "GBP", "pound" to "GBP", "pounds" to "GBP",
        "chf" to "CHF", "frank" to "CHF", "franki" to "CHF", "franków" to "CHF", "frankow" to "CHF", "franc" to "CHF", "francs" to "CHF",
        "czk" to "CZK", "kc" to "CZK", "kč" to "CZK", "koron" to "CZK", "korony" to "CZK", "korona" to "CZK",
        "nok" to "NOK", "sek" to "SEK", "dkk" to "DKK",
        "huf" to "HUF", "forint" to "HUF", "forinty" to "HUF", "forintów" to "HUF",
        "jpy" to "JPY", "jen" to "JPY", "jeny" to "JPY", "yen" to "JPY", "¥" to "JPY",
        "cad" to "CAD", "aud" to "AUD",
        "uah" to "UAH", "hrywna" to "UAH", "hrywny" to "UAH", "hrywien" to "UAH", "hryvnia" to "UAH",
        "try" to "TRY", "lira" to "TRY", "liry" to "TRY",
        "ron" to "RON", "lej" to "RON", "leje" to "RON"
    )

    private val lengthToMeters = mapOf(
        "mm" to 0.001, "cm" to 0.01,
        "m" to 1.0, "metr" to 1.0, "metry" to 1.0, "metrów" to 1.0, "metrow" to 1.0, "meter" to 1.0, "meters" to 1.0, "metre" to 1.0, "metres" to 1.0,
        "km" to 1000.0,
        "mi" to 1609.344, "mil" to 1609.344, "mile" to 1609.344, "miles" to 1609.344,
        "yd" to 0.9144, "jard" to 0.9144, "jardy" to 0.9144, "yard" to 0.9144, "yards" to 0.9144,
        "ft" to 0.3048, "stopa" to 0.3048, "stopy" to 0.3048, "stóp" to 0.3048, "foot" to 0.3048, "feet" to 0.3048,
        "in" to 0.0254, "inch" to 0.0254, "inches" to 0.0254, "cal" to 0.0254, "cale" to 0.0254, "cali" to 0.0254
    )

    private val weightToGrams = mapOf(
        "mg" to 0.001,
        "g" to 1.0, "gram" to 1.0, "gramy" to 1.0, "grams" to 1.0,
        "dag" to 10.0, "dkg" to 10.0,
        "kg" to 1000.0,
        "t" to 1_000_000.0, "tona" to 1_000_000.0, "tony" to 1_000_000.0, "ton" to 1_000_000.0, "tonne" to 1_000_000.0, "tonnes" to 1_000_000.0,
        "lb" to 453.59237, "lbs" to 453.59237,
        "oz" to 28.34952, "uncja" to 28.34952, "uncje" to 28.34952, "ounce" to 28.34952, "ounces" to 28.34952
    )

    private val volumeToMl = mapOf(
        "ml" to 1.0, "cl" to 10.0, "dl" to 100.0,
        "l" to 1000.0, "litr" to 1000.0, "litry" to 1000.0, "litrów" to 1000.0, "litrow" to 1000.0, "liter" to 1000.0, "liters" to 1000.0, "litre" to 1000.0, "litres" to 1000.0,
        "gal" to 3785.41, "gallon" to 3785.41, "gallons" to 3785.41, "floz" to 29.5735,
        "cup" to 250.0, "szklanka" to 250.0, "szklanki" to 250.0, "szklanek" to 250.0, "cups" to 250.0,
        "tbsp" to 15.0, "łyżka" to 15.0, "lyzka" to 15.0, "łyżki" to 15.0, "lyzki" to 15.0,
        "tsp" to 5.0, "łyżeczka" to 5.0, "lyzeczka" to 5.0, "łyżeczki" to 5.0, "lyzeczki" to 5.0
    )

    private val areaToSqMeters = mapOf(
        "mm2" to 1e-6, "mm²" to 1e-6,
        "cm2" to 1e-4, "cm²" to 1e-4,
        "m2" to 1.0, "m²" to 1.0,
        "a" to 100.0, "ar" to 100.0, "ary" to 100.0, "arów" to 100.0, "arow" to 100.0,
        "ha" to 10_000.0, "hektar" to 10_000.0, "hektary" to 10_000.0, "hektarów" to 10_000.0, "hectare" to 10_000.0, "hectares" to 10_000.0,
        "km2" to 1_000_000.0, "km²" to 1_000_000.0,
        "ft2" to 0.092903, "ft²" to 0.092903,
        "acre" to 4046.856, "akr" to 4046.856, "akry" to 4046.856, "akrów" to 4046.856, "acres" to 4046.856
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
        "s" to 1.0, "sek" to 1.0, "sekund" to 1.0, "sekundy" to 1.0, "sec" to 1.0, "second" to 1.0, "seconds" to 1.0,
        "min" to 60.0, "minut" to 60.0, "minuty" to 60.0, "minute" to 60.0, "minutes" to 60.0,
        "h" to 3600.0, "godz" to 3600.0, "godzin" to 3600.0, "godziny" to 3600.0, "hour" to 3600.0, "hours" to 3600.0,
        "d" to 86400.0, "dni" to 86400.0, "dzień" to 86400.0, "dzien" to 86400.0, "day" to 86400.0, "days" to 86400.0,
        "tyg" to 604800.0, "tydz" to 604800.0, "wk" to 604800.0, "week" to 604800.0, "weeks" to 604800.0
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
        "kt" to 1.852, "kn" to 1.852, "węzły" to 1.852, "wezly" to 1.852, "knot" to 1.852, "knots" to 1.852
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
        val fromRaw = if (fromOrig == "KM" && AppText.isPolish) "km_hp" else fromOrig.lowercase()
        val toRaw = if (toOrig == "KM" && AppText.isPolish) "km_hp" else toOrig.lowercase()

        val fromCurCode = currencyAliases[fromRaw]
        if (fromCurCode != null) {
            val fromRate = ratesToPln[fromCurCode] ?: return null
            val targetCode = when {
                toRaw.isNotEmpty() -> currencyAliases[toRaw] ?: return null
                AppText.isPolish -> if (fromCurCode == "PLN") "EUR" else "PLN"
                else -> if (fromCurCode == "EUR") "USD" else "EUR"
            }
            val toRate = ratesToPln[targetCode] ?: return null
            if (fromCurCode == targetCode) return null
            val res = value * fromRate / toRate
            val cat = if (!nbpDate.isNullOrBlank()) str(R.string.currency_nbp_rate, nbpDate) else str(R.string.currency_offline)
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
                categoryLabel = str(R.string.temperature)
            )
        }

        val fromPow = powerToKw[fromRaw]
        if (fromPow != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in powerToKw -> toRaw
                fromRaw == "kw" -> if (AppText.isPolish) "km_hp" else "hp"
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
                categoryLabel = str(R.string.engine_power)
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
                categoryLabel = str(R.string.pressure)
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
                categoryLabel = str(R.string.area)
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
                categoryLabel = str(R.string.data_transfer)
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
                categoryLabel = str(R.string.data)
            )
        }

        val fromTime = timeToSeconds[fromRaw]
        if (fromTime != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in timeToSeconds -> toRaw
                fromRaw in setOf("h", "godz", "godzin", "godziny", "hour", "hours") -> "min"
                fromRaw in setOf("min", "minut", "minuty", "minute", "minutes") -> "h"
                fromRaw in setOf("d", "dni", "dzień", "dzien", "day", "days") -> "h"
                fromRaw in setOf("tyg", "tydz", "wk", "week", "weeks") -> if (AppText.isPolish) "dni" else str(R.string.unit_days)
                else -> "min"
            }
            val toTime = timeToSeconds[target] ?: return null
            if (fromTime == toTime) return null
            val res = value * fromTime / toTime
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = str(R.string.time)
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
                categoryLabel = str(R.string.energy)
            )
        }

        val fromLen = lengthToMeters[fromRaw]
        if (fromLen != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in lengthToMeters -> toRaw
                fromRaw == "km" -> "mi"
                fromRaw in setOf("mi", "mil", "mile", "miles") -> "km"
                fromRaw in setOf("in", "inch", "inches", "cal", "cale", "cali") -> "cm"
                fromRaw == "cm" -> "in"
                fromRaw in setOf("ft", "stopa", "stopy", "stóp", "yd", "jard", "jardy", "foot", "feet", "yard", "yards") -> "m"
                else -> "ft"
            }
            val toLen = lengthToMeters[target] ?: return null
            if (fromLen == toLen) return null
            val res = value * fromLen / toLen
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = str(R.string.length)
            )
        }

        val fromW = weightToGrams[fromRaw]
        if (fromW != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in weightToGrams -> toRaw
                fromRaw == "kg" -> "lb"
                fromRaw in setOf("lb", "lbs") -> "kg"
                fromRaw in setOf("t", "tona", "tony", "ton", "tonne", "tonnes") -> "kg"
                fromRaw in setOf("dag", "dkg") -> "g"
                fromRaw in setOf("g", "gram", "gramy", "grams") -> "oz"
                else -> "g"
            }
            val toW = weightToGrams[target] ?: return null
            if (fromW == toW) return null
            val res = value * fromW / toW
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 2)} $target",
                categoryLabel = str(R.string.mass)
            )
        }

        val fromVol = volumeToMl[fromRaw]
        if (fromVol != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in volumeToMl -> toRaw
                fromRaw in setOf("l", "litr", "litry", "litrów", "litrow", "liter", "liters", "litre", "litres") -> "gal"
                fromRaw in setOf("gal", "gallon", "gallons") -> "l"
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
                categoryLabel = str(R.string.volume_kitchen)
            )
        }

        val fromSpd = speedToKmh[fromRaw]
        if (fromSpd != null) {
            val target = when {
                toRaw.isNotEmpty() && toRaw in speedToKmh -> toRaw
                fromRaw == "mph" || fromRaw in setOf("kt", "kn", "węzły", "wezly", "knot", "knots") -> "km/h"
                else -> "mph"
            }
            val toSpd = speedToKmh[target] ?: return null
            if (fromSpd == toSpd) return null
            val res = value * fromSpd / toSpd
            return ConversionResult(
                inputLabel = "${formatNum(value)} $fromRaw",
                outputValue = "${formatNum(res, 1)} $target",
                categoryLabel = str(R.string.speed)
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
    @StringRes private val titleRes: Int,
    @StringRes private val subtitleRes: Int,
    val icon: LiquidIconKind,
    val keywords: List<String>
) {
    FLASHLIGHT(R.string.toggle_flashlight, R.string.quick_system_action, LiquidIconKind.FLASHLIGHT, listOf("latarka", "flashlight", "torch")),
    WIFI(R.string.wi_fi_internet_panel, R.string.open_quick_connections, LiquidIconKind.WIFI, listOf("wifi", "wi-fi", "internet", "sieć", "siec", "network")),
    BLUETOOTH(R.string.bluetooth_settings, R.string.connect_headphones_or_a_car, LiquidIconKind.BLUETOOTH, listOf("bluetooth", "bt", "słuchawki", "headphones")),
    RINGER(R.string.change_sound_mode, R.string.sound_vibration_silent, LiquidIconKind.SOUND_ON, listOf("dźwięk", "dzwiek", "wycisz", "wibracje", "mute", "sound", "vibrat", "silent")),
    BACKUP(R.string.full_backup_nivertbackup, R.string.export_with_optional_aes_256_encryption, LiquidIconKind.UPLOAD, listOf("backup", "kopia", "eksport", "export")),
    PROFILE_NORMAL(R.string.home_screen_mode_normal, R.string.show_all_home_screen_pages, LiquidIconKind.WIDGET_GRID, listOf("tryb normalny", "profil normalny", "normalny", "normal mode", "normal profile")),
    PROFILE_WORK(R.string.home_screen_mode_work, R.string.switch_the_home_screen_to_the, LiquidIconKind.LAYERS, listOf("tryb praca", "profil praca", "praca", "work mode", "work profile")),
    PROFILE_PRIVATE(R.string.home_screen_mode_private, R.string.switch_the_home_screen_to_the_2, LiquidIconKind.HOME, listOf("tryb prywatny", "tryb prywatnie", "profil prywatny", "prywatnie", "private mode", "private profile")),
    PROFILE_NIGHT(R.string.home_screen_mode_night, R.string.switch_the_home_screen_to_the_3, LiquidIconKind.SPARKLES, listOf("tryb noc", "profil noc", "nocny", "night mode", "night profile")),
    SETTINGS(R.string.nivert_settings, R.string.appearance_glass_icons_gestures_and_updates, LiquidIconKind.SETTINGS, listOf("ustawienia", "nivert", "launcher", "szkło", "szklo", "motyw", "ota", "pulpit", "siatka", "settings", "glass", "theme", "home screen", "grid"));

    val title: String get() = str(titleRes)
    val subtitle: String get() = str(subtitleRes)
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
