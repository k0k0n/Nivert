package app.nivert.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Kroki przewodnika w kolejności pokazywania. */
internal enum class GuideStep { WELCOME, HOME, THEME, PHOTO, WEATHER, ACCESS, DONE }

internal object GuideRules {
    /** Zdjęcie w szkle ma sens tylko tam, gdzie szkło je załamie, więc poza tym przypadkiem kroku nie ma. */
    fun steps(glassPhoto: Boolean): List<GuideStep> = GuideStep.entries.filter { it != GuideStep.PHOTO || glassPhoto }

    fun next(step: GuideStep, glassPhoto: Boolean): GuideStep? =
        steps(glassPhoto).firstOrNull { it.ordinal > step.ordinal }

    fun previous(step: GuideStep, glassPhoto: Boolean): GuideStep? =
        steps(glassPhoto).lastOrNull { it.ordinal < step.ordinal }

    /** „Krok 2 z 7”: powitanie i zakończenie się nie liczą. Null = ten krok nie ma numeru. */
    fun number(step: GuideStep, glassPhoto: Boolean): Pair<Int, Int>? {
        val numbered = steps(glassPhoto).filter { it != GuideStep.WELCOME && it != GuideStep.DONE }
        val at = numbered.indexOf(step)
        return if (at < 0) null else at + 1 to numbered.size
    }
}

/**
 * Przewodnik pierwszego uruchomienia. Krok leży na dysku, bo po drodze wychodzi się do ustawień telefonu,
 * a system może w tym czasie zamknąć launcher. Świeża instalacja dostaje go sama, reszta z Ustawień.
 */
internal object Guide {
    private const val KEY = "przewodnik"

    private val _step = MutableStateFlow<GuideStep?>(null)
    /** Null = przewodnik nie trwa. */
    val step: StateFlow<GuideStep?> = _step.asStateFlow()

    /** [isNew] = na dysku nie było jeszcze żadnego pulpitu. */
    fun load(context: Context, isNew: Boolean) {
        Tour.load(context)
        if (isNew) go(context, GuideStep.WELCOME)
        else _step.value = prefs(context).getString(KEY, null)?.let { saved -> GuideStep.entries.firstOrNull { it.name == saved } }
    }

    fun start(context: Context) = go(context, GuideStep.WELCOME)

    fun go(context: Context, step: GuideStep) {
        prefs(context).edit().putString(KEY, step.name).apply()
        _step.value = step
    }

    fun done(context: Context) {
        prefs(context).edit().remove(KEY).apply()
        _step.value = null
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("nivert_podpowiedzi", Context.MODE_PRIVATE)
}

/** Czy przycisk domu otwiera dziś Nivert. */
internal fun isDefaultHome(context: Context): Boolean = defaultHome(context) == context.packageName

/** Nazwa obecnego ekranu głównego. Null = nie ma domyślnego (telefon pyta za każdym razem). */
internal fun defaultHomeName(context: Context): String? {
    val info = resolveHome(context) ?: return null
    if (info.packageName == "android") return null
    return info.applicationInfo.loadLabel(context.packageManager).toString()
}

private fun defaultHome(context: Context): String? = resolveHome(context)?.packageName

private fun resolveHome(context: Context) = context.packageManager
    .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
    ?.activityInfo

/** Otwiera przewodnik, gdy tylko pulpit jest wczytany, i trzyma go, dopóki nie zostanie zamknięty. */
@Composable
internal fun StartStage.ShowGuide() {
    val step by Guide.step.collectAsState()
    val running = step != null
    LaunchedEffect(running, isLoading) {
        if (running && !isLoading) overlays.open(StartOverlay.Guide)
        if (!running) overlays.close(StartOverlay.Guide::class)
    }
}
