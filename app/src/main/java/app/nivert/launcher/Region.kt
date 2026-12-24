package app.nivert.launcher

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import androidx.core.text.util.LocalePreferences
import java.time.DayOfWeek
import java.time.YearMonth
import java.util.Currency
import java.util.Locale

/**
 * Zwyczaje kraju ustawionego w telefonie. Język samego Niverta nic o nich nie mówi:
 * po angielsku czytają i Amerykanie z milami, i Niemcy z kilometrami.
 */
internal object Region {
    fun locale(context: Context): Locale {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)?.systemLocales?.get(0)?.let { return it }
        }
        return Resources.getSystem().configuration.locales[0] ?: Locale.getDefault()
    }

    fun firstDay(locale: Locale): DayOfWeek = when (LocalePreferences.getFirstDayOfWeek(locale)) {
        LocalePreferences.FirstDayOfWeek.SUNDAY -> DayOfWeek.SUNDAY
        LocalePreferences.FirstDayOfWeek.SATURDAY -> DayOfWeek.SATURDAY
        LocalePreferences.FirstDayOfWeek.FRIDAY -> DayOfWeek.FRIDAY
        else -> DayOfWeek.MONDAY
    }

    fun usesMiles(locale: Locale): Boolean = locale.country in setOf("US", "GB", "LR", "MM")

    /** Waluta kraju. Telefon bez wybranego kraju dostaje złotówki po polsku, a poza tym euro. */
    fun currency(locale: Locale): String =
        try {
            Currency.getInstance(locale).currencyCode.takeIf { it.length == 3 && it != "XXX" }
        } catch (_: Exception) {
            null
        } ?: if (locale.language == "pl") "PLN" else "EUR"

    fun distance(km: Float, locale: Locale, decimals: Int): String {
        val miles = usesMiles(locale)
        val shown = if (miles) km * 0.621371f else km
        return "%.${decimals}f".format(AppText.locale, shown) + if (miles) " mi" else " km"
    }
}

/** Siatka miesiąca od dnia, od którego w danym kraju zaczyna się tydzień. */
internal object MonthGrid {
    fun offset(month: YearMonth, first: DayOfWeek): Int =
        (month.atDay(1).dayOfWeek.value - first.value + 7) % 7

    fun names(first: DayOfWeek): List<String> {
        val days = listOf(R.string.mo, R.string.tu, R.string.we, R.string.th, R.string.fr, R.string.sa, R.string.su)
        return List(7) { str(days[(first.value - 1 + it) % 7]) }
    }
}
