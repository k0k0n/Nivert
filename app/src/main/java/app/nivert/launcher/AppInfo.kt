package app.nivert.launcher

import androidx.compose.ui.graphics.ImageBitmap

/** Zainstalowana aplikacja z wyrenderowanymi wariantami ikony (kolor / ciemny / glif). */
data class AppInfo(
    val packageName: String,
    val label: String,
    val colorIcon: ImageBitmap,
    val darkIcon: ImageBitmap,
    val monoIcon: ImageBitmap,
    val isMonoGlyph: Boolean,
    val isAlphaMaskGlyph: Boolean = false,
    val category: String,
    val firstInstallTime: Long = 0L,
    val systemLabel: String = label,
    /** Ikona ustawiona ręcznie: motyw jej nie przebarwia. */
    val keepsOwnIcon: Boolean = false
)

/** Grupa aplikacji w Bibliotece (kategoria, propozycje albo ukryte). */
data class AppLibraryCategory(
    val id: String,
    val title: String,
    val apps: List<AppInfo>,
    val isSuggestions: Boolean = false
) {
    /** Sugestie, ostatnio dodane i ukryte układają się same. */
    val canReorderApps: Boolean get() = !isSuggestions && id != "cat_recent" && id != "cat_hidden_plain"
}
