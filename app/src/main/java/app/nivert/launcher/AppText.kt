package app.nivert.launcher

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import android.widget.Toast
import androidx.annotation.PluralsRes
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Istnieje po to, żeby napisy były dostępne wszędzie, także poza ekranem: w powiadomieniach, komunikatach i nazwach z enumów. */
class NivertApp : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        AppText.app = this
    }
}

/** Język aplikacji. Po polsku mówi do telefonów po polsku, do wszystkich innych po angielsku. */
internal object AppText {
    /** Testy samej logiki działają bez aplikacji i widzą wtedy polski. */
    @Volatile
    var app: Application? = null

    val resources: Resources get() = checkNotNull(app) { "Napisy są dostępne dopiero w działającej aplikacji" }.resources

    val isPolish: Boolean get() = app?.resources?.getString(R.string.language_tag).let { it == null || it == POLISH.language }

    /** Nazwy dni i miesięcy w języku napisów, a nie telefonu: po niemiecku nie pasowałyby do reszty ekranu. */
    val locale: Locale
        get() {
            if (isPolish) return POLISH
            val phone = resources.configuration.locales[0]
            return if (phone.language == Locale.ENGLISH.language) phone else Locale.UK
        }

    /** Kolejność dnia i miesiąca zależy od kraju. Polskie wzory są ułożone ręcznie, a inne dobiera system. */
    fun datePattern(polish: String): String =
        if (isPolish) polish
        else DateFormat.getBestDateTimePattern(locale, polish.filter { it.isLetter() }.replace("LLLL", "MMMM").replace(Regex("(?<!M)MM(?!M)"), "MMM"))

    /** Godzina po angielsku tak, jak ustawiono w telefonie. [short] pomija „AM/PM”, gdy brakuje miejsca. */
    fun timePattern(short: Boolean = false): String = when {
        isPolish || DateFormat.is24HourFormat(app) -> "HH:mm"
        short -> "h:mm"
        else -> "h:mm a"
    }

    /** Zamienia „14:00” z serwera pogody na zapis używany w telefonie. */
    fun clock(hhmm: String): String {
        val pattern = timePattern()
        if (pattern == "HH:mm") return hhmm
        val time = runCatching { LocalTime.parse(hhmm) }.getOrNull() ?: return hhmm
        return time.format(DateTimeFormatter.ofPattern(if (time.minute == 0) "h a" else pattern, locale))
    }

    /** Wybór języka tylko dla Niverta. Android ma na to własny ekran od wersji 13. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun openLanguageSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: ActivityNotFoundException) {
            Log.w("Nivert/AppText", "Brak ekranu wyboru języka", e)
            LiquidToast.show(context, str(R.string.could_not_open_access_settings), Toast.LENGTH_SHORT)
        }
    }

    private val POLISH: Locale = Locale.forLanguageTag("pl-PL")
}

internal fun str(@StringRes id: Int, vararg args: Any?): String =
    if (args.isEmpty()) AppText.resources.getString(id) else AppText.resources.getString(id, *args)

/** Tekst z liczbą jako pierwszym miejscem do wstawienia: „1 aplikacja”, „2 aplikacje”, „5 aplikacji”. */
internal fun strCount(@PluralsRes id: Int, count: Int): String = AppText.resources.getQuantityString(id, count, count)

/**
 * Nazwy zapisane w układzie pulpitu i w kopiach są polskie i służą za identyfikatory.
 * Zostają bez zmian, a na ekranie pokazujemy je w języku aplikacji.
 */
internal fun categoryTitle(id: String): String = when (id) {
    "Komunikacja" -> str(R.string.category_communication)
    "Finanse i Zakupy" -> str(R.string.category_finance)
    "Mapy i Podróże" -> str(R.string.category_travel)
    "Foto i Wideo" -> str(R.string.category_photo)
    "Media i Audio" -> str(R.string.category_media)
    "Społeczność" -> str(R.string.category_social)
    "Narzędzia" -> str(R.string.category_tools)
    "Gry" -> str(R.string.category_games)
    "Inne", "" -> str(R.string.category_other)
    else -> id
}

internal fun folderTitle(label: String): String = categoryTitle(label.ifBlank { "Folder" })

internal val FocusProfile.title: String
    get() = when (name) {
        "Normalny" -> str(R.string.normal)
        "Praca" -> str(R.string.work_2)
        "Prywatnie" -> str(R.string.private_2)
        "Noc" -> str(R.string.night)
        else -> name
    }

internal val AppearancePreset.title: String
    get() = when (name) {
        "Czyste szkło" -> str(R.string.clear_glass)
        "Tytan" -> str(R.string.titanium)
        "Ciemna noc" -> str(R.string.dark_night)
        "Kolor 3D" -> str(R.string.colour_3d)
        else -> name
    }

/** Nawyki na start mają polskie nazwy w zapisie. Zmieniona przez kogoś nazwa zostaje taka, jaką wpisano. */
internal val HabitItem.shownTitle: String
    get() = when {
        AppText.isPolish -> title
        title == "Woda 2L" -> str(R.string.water_2l)
        title == "Trening" -> str(R.string.workout)
        title == "Czytanie" -> str(R.string.reading)
        else -> title
    }

internal fun habitUnit(unit: String): String = when {
    AppText.isPolish -> unit
    unit == "szkl." -> str(R.string.habit_unit_glasses)
    unit == "str." -> str(R.string.habit_unit_pages)
    else -> unit
}

/** Miasto na start, zanim ktoś wybierze swoje. */
internal fun cityTitle(city: String): String = if (city == "Warszawa") str(R.string.city_warsaw) else city
