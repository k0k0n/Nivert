package app.nivert.launcher

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first

/** Tyle spokoju na pulpicie wystarczy, żeby okno nie wyskoczyło pod palcem. */
private const val NEWS_AFTER_MS = 700L

/**
 * Lista zmian pokazywana raz po podmianie wersji. Liczy się numer ostatnio opisanej wersji, a nie sposób aktualizacji,
 * więc działa też po ręcznej instalacji pliku.
 */
internal object FreshNews {
    private const val KEY = "opisana_wersja"

    private val _waits = MutableStateFlow(false)
    val waits: StateFlow<Boolean> = _waits.asStateFlow()

    /** [isNew] = świeża instalacja. Dla niej wszystko jest nowe, więc nie ma o czym opowiadać. */
    fun load(context: Context, isNew: Boolean) {
        if (isNew) done(context)
        else _waits.value = prefs(context).getInt(KEY, 0) < BuildConfig.VERSION_CODE
    }

    fun done(context: Context) {
        prefs(context).edit().putInt(KEY, BuildConfig.VERSION_CODE).apply()
        _waits.value = false
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("nivert_podpowiedzi", Context.MODE_PRIVATE)
}

internal val StartStage.isHomeQuiet: Boolean
    get() = !isLoading && !fingerOnScreen && !anyOverlayOpen && !isEditMode && !isTodayEditMode && !islandExpanded.value &&
        pendingNativeWidget == null && !pagerState.isScrollInProgress && pagerState.currentPage in 1..homePageCount

@Composable
internal fun StartStage.TellWhatChanged() {
    val waits by FreshNews.waits.collectAsState()
    if (!waits) return
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { isHomeQuiet }.collectLatest { isGoodMoment ->
                if (!isGoodMoment) return@collectLatest
                delay(NEWS_AFTER_MS)
                overlays.open(StartOverlay.WhatsNew(OtaHub.getInstalledChangelog(context), isFresh = true))
            }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { overlays.isOpen(StartOverlay.WhatsNew::class) }.dropWhile { !it }.first { !it }
        FreshNews.done(context)
    }
}
