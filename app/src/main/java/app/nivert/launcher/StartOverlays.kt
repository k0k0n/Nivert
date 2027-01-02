package app.nivert.launcher

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Rect
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KClass
import kotlin.reflect.KProperty

/** Cel menu haptycznego (długie przytrzymanie): kafelek, aplikacja w Docku, folder w Docku albo aplikacja z Biblioteki. */
internal sealed interface HapticMenuTarget {
    val anchorBounds: Rect?
    data class HomeTarget(val itemId: String, override val anchorBounds: Rect? = null) : HapticMenuTarget
    data class DockTarget(val packageName: String, override val anchorBounds: Rect? = null) : HapticMenuTarget
    data class DockFolderTarget(val folderId: String, override val anchorBounds: Rect? = null) : HapticMenuTarget
    data class LibraryTarget(val packageName: String, override val anchorBounds: Rect? = null) : HapticMenuTarget
    /** Widżet na stronie Dziś (lewy ekran). */
    data class TodayTarget(val entryId: String, override val anchorBounds: Rect? = null) : HapticMenuTarget
    /** Cały ekran (przytrzymanie pigułki „Szukaj”), dostępne też bez wolnego miejsca na pulpicie. */
    data class ScreenTarget(val homePage: Int, override val anchorBounds: Rect? = null) : HapticMenuTarget
    /** Przycisk „Edytuj” w trybie edycji. */
    data class EditTarget(val homePage: Int, override val anchorBounds: Rect? = null) : HapticMenuTarget
}

/**
 * Wszystkie nakładki ekranu głównego: dialogi, panele i menu.
 *
 * Naraz może być otwarta najwyżej jedna nakładka danego rodzaju, ale różne rodzaje mogą
 * leżeć jedna na drugiej (np. edytor profilu nad Ustawieniami albo menu haptyczne nad folderem).
 */
internal sealed interface StartOverlay {
    data class HapticMenu(val target: HapticMenuTarget) : StartOverlay
    data object Search : StartOverlay
    data class FocusProfileEditor(val profileId: String) : StartOverlay
    data object HabitsEditor : StartOverlay
    data object QuickContactsEditor : StartOverlay
    data object ExportBackup : StartOverlay
    class ImportBackupPassword(val encryptedBytes: ByteArray) : StartOverlay
    data object Settings : StartOverlay
    data object WidgetPicker : StartOverlay
    data class WidgetCreator(val target: CreatorTarget) : StartOverlay
    data object DockPicker : StartOverlay
    data class WhatsNew(val changelog: ReleaseChangelog) : StartOverlay
    data class CustomizeApp(val packageName: String) : StartOverlay
    data object HiddenVault : StartOverlay
    data object PageOverview : StartOverlay
    data class LibraryCategory(val category: AppLibraryCategory) : StartOverlay
    data class Folder(val folderId: String) : StartOverlay
    data class EditItem(val itemId: String) : StartOverlay
    /** Wygląd widżetu ze strony Dzisiaj, zob. [WidgetLook]. */
    data class EditTodayLook(val type: WidgetType) : StartOverlay
    /** Karta wyrastająca z widżetu, który stoi w [from]. Null = nie wiadomo skąd. */
    data class Card(val kind: CardKind, val from: Rect?) : StartOverlay
    /** Zdjęcie z ramki na całym ekranie. [turn] mówi ramce, na którym się skończyło. */
    data class Photo(val files: List<String>, val name: String, val turn: PhotoTurn, val from: Rect?) : StartOverlay
    /** Przewodnik na cały ekran. Który krok pokazuje, pamięta [app.nivert.launcher.Guide]. */
    data object Guide : StartOverlay
}

/**
 * Kolejność zamykania przyciskiem Wstecz: mniejsza liczba = zamykana wcześniej.
 * `when` jest wyczerpujący, więc nowa nakładka bez ustalonej kolejności nie skompiluje się.
 */
internal fun StartOverlay.backPriority(): Int = when (this) {
    is StartOverlay.HapticMenu -> 0
    StartOverlay.Search -> 1
    is StartOverlay.FocusProfileEditor -> 2
    StartOverlay.HabitsEditor -> 3
    StartOverlay.QuickContactsEditor -> 4
    StartOverlay.ExportBackup -> 5
    is StartOverlay.ImportBackupPassword -> 6
    is StartOverlay.WhatsNew -> 8
    StartOverlay.Settings -> 9
    is StartOverlay.WidgetCreator -> 10
    StartOverlay.WidgetPicker -> 11
    StartOverlay.DockPicker -> 12
    is StartOverlay.Card -> 13
    is StartOverlay.CustomizeApp -> 14
    StartOverlay.HiddenVault -> 15
    StartOverlay.PageOverview -> 16
    is StartOverlay.LibraryCategory -> 17
    is StartOverlay.Folder -> 18
    is StartOverlay.EditItem -> 19
    is StartOverlay.EditTodayLook -> 20
    is StartOverlay.Photo -> 21
    StartOverlay.Guide -> 22
}

/**
 * Jedno źródło prawdy o otwartych nakładkach (zamiast ~19 osobnych zmiennych `showX`).
 * Odczyty są obserwowane przez Compose (mapa stanu snapshotów).
 */
@Stable
internal class StartOverlayHost {
    private val active = mutableStateMapOf<KClass<out StartOverlay>, StartOverlay>()

    val anyOpen: Boolean get() = active.isNotEmpty()

    fun anyOpenExcept(vararg kinds: KClass<out StartOverlay>): Boolean = active.keys.any { it !in kinds }

    fun isOpen(kind: KClass<out StartOverlay>): Boolean = kind in active

    /** Czy Wstecz zamknie właśnie tę nakładkę. */
    fun isTopmost(kind: KClass<out StartOverlay>): Boolean =
        active.values.minByOrNull { it.backPriority() }?.let { it::class == kind } == true

    @Suppress("UNCHECKED_CAST")
    fun <T : StartOverlay> get(kind: KClass<T>): T? = active[kind] as T?

    /** Otwiera nakładkę; nakładka tego samego rodzaju jest zastępowana (np. inny folder). */
    fun open(overlay: StartOverlay) {
        active[overlay::class] = overlay
    }

    fun close(kind: KClass<out StartOverlay>) {
        active.remove(kind)
    }

    /** Zamyka nakładkę o najwyższym priorytecie Wstecz i ją zwraca; null, gdy nic nie było otwarte. */
    fun closeTopmost(): StartOverlay? {
        val top = active.values.minByOrNull { it.backPriority() } ?: return null
        active.remove(top::class)
        return top
    }

    /** Przycisk Home: zamyka wszystko naraz. Przewodnik zostaje, bo po ustawieniu Nivert jako ekranu głównego wraca się właśnie przyciskiem Home. */
    fun closeAll() {
        active.keys.retainAll { it == StartOverlay.Guide::class }
    }

    /** Widok „czy nakładka jest otwarta” jako zmienna Boolean (`var showX by host.flag(...)`). */
    fun flag(overlay: StartOverlay): ReadWriteProperty<Any?, Boolean> =
        object : ReadWriteProperty<Any?, Boolean> {
            override fun getValue(thisRef: Any?, property: KProperty<*>): Boolean = isOpen(overlay::class)

            override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
                if (value) open(overlay) else close(overlay::class)
            }
        }

    /** Widok parametru nakładki jako zmienna nullable: null = zamknięta (`var openFolderId by host.slot(...)`). */
    fun <T : StartOverlay, V : Any> slot(
        kind: KClass<T>,
        read: (T) -> V,
        create: (V) -> T
    ): ReadWriteProperty<Any?, V?> =
        object : ReadWriteProperty<Any?, V?> {
            override fun getValue(thisRef: Any?, property: KProperty<*>): V? = get(kind)?.let(read)

            override fun setValue(thisRef: Any?, property: KProperty<*>, value: V?) {
                if (value == null) close(kind) else open(create(value))
            }
        }
}
