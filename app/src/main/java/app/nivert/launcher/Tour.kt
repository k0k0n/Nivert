package app.nivert.launcher

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ćwiczenia na prawdziwym pulpicie, w kolejności. Nowa osoba ma na nim od razu wszystkie aplikacje, więc najpierw
 * jedną usuwa, a potem znajduje ją w Bibliotece i dodaje z powrotem. Zostaje też wolne miejsce do przytrzymania.
 */
internal enum class TourStep { REMOVE, LIBRARY, ADD_APP, HOME, EDIT, WIDGET, MOVE, FINISH, SEARCH, END }

/** Co trzeba zrobić palcem: taki rysunek stoi obok polecenia. */
internal enum class TourMove { LEFT, RIGHT, HOLD, TAP, DRAG }

internal enum class TourPlace { HOME, LIBRARY, OTHER }

internal enum class TourMenu { NONE, LIBRARY, ICON, OTHER }

/** To, co widać na pulpicie i po czym poznać, że ćwiczenie się udało. */
internal data class TourView(
    val place: TourPlace = TourPlace.HOME,
    val menu: TourMenu = TourMenu.NONE,
    /** Ikona jest już przytrzymana, a menu otworzy się dopiero po puszczeniu. */
    val held: Boolean = false,
    val editing: Boolean = false,
    val picking: Boolean = false,
    val searching: Boolean = false,
    val apps: Set<String> = emptySet(),
    /** Czy jest aplikacja, której na pulpicie jeszcze nie ma. */
    val canAdd: Boolean = true,
    val widgets: Set<String> = emptySet(),
    /** Gdzie stoi który element. */
    val spots: Map<String, Triple<Int, Int, Int>> = emptyMap()
)

/** Jedno polecenie. [text] zależy od tego, gdzie ktoś teraz jest, więc po zabłądzeniu mówi, jak wrócić. */
internal data class TourHint(val title: Int, val text: Int, val move: TourMove?)

internal object TourRules {
    fun next(step: TourStep): TourStep? = TourStep.entries.getOrNull(step.ordinal + 1)

    /** „Ćwiczenie 2 z 9”. Zakończenie się nie liczy. */
    fun number(step: TourStep): Pair<Int, Int>? =
        if (step == TourStep.END) null else step.ordinal + 1 to TourStep.entries.size - 1

    /** [from] = pulpit z początku kroku. */
    fun isDone(step: TourStep, from: TourView, now: TourView): Boolean = when (step) {
        TourStep.REMOVE -> (from.apps - now.apps).isNotEmpty()
        TourStep.LIBRARY -> now.place == TourPlace.LIBRARY
        // Kto pominął usuwanie, może nie mieć czego dodać.
        TourStep.ADD_APP -> (now.apps - from.apps).isNotEmpty() || !from.canAdd
        TourStep.HOME -> now.place == TourPlace.HOME && now.menu == TourMenu.NONE
        TourStep.EDIT -> now.editing
        TourStep.WIDGET -> (now.widgets - from.widgets).isNotEmpty() && !now.picking
        TourStep.MOVE -> now.spots.any { (id, spot) -> from.spots[id].let { it != null && it != spot } }
        TourStep.FINISH -> !now.editing
        TourStep.SEARCH -> now.searching
        TourStep.END -> false
    }

    fun hint(step: TourStep, now: TourView): TourHint = when (step) {
        TourStep.REMOVE -> when {
            now.held -> TourHint(R.string.tour_remove, R.string.tour_let_go, TourMove.HOLD)
            now.menu != TourMenu.NONE -> TourHint(R.string.tour_remove, R.string.tour_remove_menu, TourMove.TAP)
            now.place != TourPlace.HOME -> returnHome(R.string.tour_remove, now)
            else -> TourHint(R.string.tour_remove, R.string.tour_remove_text, TourMove.HOLD)
        }
        TourStep.LIBRARY -> TourHint(R.string.tour_library, R.string.tour_library_text, TourMove.LEFT)
        TourStep.ADD_APP -> TourHint(
            R.string.tour_add_app,
            when {
                now.held -> R.string.tour_let_go
                now.menu == TourMenu.LIBRARY -> R.string.tour_add_app_menu
                now.place == TourPlace.LIBRARY -> R.string.tour_add_app_text
                else -> R.string.tour_library_text
            },
            when {
                now.menu == TourMenu.LIBRARY -> TourMove.TAP
                now.place == TourPlace.LIBRARY -> TourMove.HOLD
                else -> TourMove.LEFT
            }
        )
        TourStep.HOME -> TourHint(R.string.tour_home, if (now.place == TourPlace.OTHER) R.string.tour_home_from_today else R.string.tour_home_text, if (now.place == TourPlace.OTHER) TourMove.LEFT else TourMove.RIGHT)
        TourStep.EDIT -> edit(R.string.tour_edit, now)
        TourStep.WIDGET -> when {
            now.picking -> TourHint(R.string.tour_widget, R.string.tour_widget_pick, TourMove.TAP)
            now.editing -> TourHint(R.string.tour_widget, R.string.tour_widget_text, TourMove.TAP)
            else -> edit(R.string.tour_widget, now)
        }
        TourStep.MOVE ->
            if (now.editing) TourHint(R.string.tour_move, R.string.tour_move_text, TourMove.DRAG) else edit(R.string.tour_move, now)
        TourStep.FINISH -> TourHint(R.string.tour_finish, R.string.tour_finish_text, TourMove.TAP)
        TourStep.SEARCH ->
            if (now.place == TourPlace.HOME) TourHint(R.string.tour_search, R.string.tour_search_text, TourMove.TAP)
            else returnHome(R.string.tour_search, now)
        TourStep.END -> TourHint(R.string.tour_end, R.string.tour_end_text, null)
    }

    private fun edit(title: Int, now: TourView): TourHint = when {
        now.place != TourPlace.HOME -> returnHome(title, now)
        now.menu != TourMenu.NONE -> TourHint(title, R.string.tour_edit_menu, TourMove.TAP)
        else -> TourHint(title, R.string.tour_edit_text, TourMove.HOLD)
    }

    private fun returnHome(title: Int, now: TourView): TourHint =
        if (now.place == TourPlace.LIBRARY) TourHint(title, R.string.tour_home_text, TourMove.RIGHT)
        else TourHint(title, R.string.tour_home_from_today, TourMove.LEFT)
}

/** Nauka pulpitu. Ćwiczenie leży na dysku, bo po drodze można trafić do innej aplikacji i wrócić. */
internal object Tour {
    private const val KEY = "nauka"

    /** Ktoś właśnie trzyma palec na ikonie: nauka mówi wtedy, żeby go puścić. */
    var iconHeld by mutableStateOf(false)

    private val _step = MutableStateFlow<TourStep?>(null)
    /** Null = nikt się teraz nie uczy. */
    val step: StateFlow<TourStep?> = _step.asStateFlow()

    fun load(context: Context) {
        _step.value = prefs(context).getString(KEY, null)?.let { saved -> TourStep.entries.firstOrNull { it.name == saved } }
    }

    fun go(context: Context, step: TourStep?) {
        prefs(context).edit().apply { if (step == null) remove(KEY) else putString(KEY, step.name) }.apply()
        _step.value = step
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("nivert_podpowiedzi", Context.MODE_PRIVATE)
}
