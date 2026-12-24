package app.nivert.launcher

/**
 * Układ Biblioteki aplikacji ustawiany przez użytkownika: kolejność i ukrywanie kart kategorii.
 * Czysta logika bez Androida (testowana w LibraryLayoutTest).
 */
object LibraryLayout {

    /**
     * Ustawia kategorie według zapisanej kolejności. Kategorie spoza listy (np. nowa kategoria
     * po instalacji aplikacji) zostają na końcu w swojej kolejności automatycznej.
     * Ukryte są pomijane, chyba że [includeHidden] (tryb edycji pokazuje wszystkie).
     */
    fun <T> arrange(
        categories: List<T>,
        idOf: (T) -> String,
        order: List<String>,
        hidden: Set<String>,
        includeHidden: Boolean
    ): List<T> {
        val rank = order.withIndex().associate { (i, id) -> id to i }
        val arranged = categories
            .withIndex()
            .sortedWith(
                compareBy<IndexedValue<T>> { rank[idOf(it.value)] ?: Int.MAX_VALUE }
                    .thenBy { it.index }
            )
            .map { it.value }
        return if (includeHidden) arranged else arranged.filterNot { idOf(it) in hidden }
    }

    /**
     * Przesuwa kategorię o [delta] pozycji (−1 w górę, +1 w dół) w aktualnie widocznej kolejności
     * [currentIds] i zwraca pełną nową kolejność do zapisania.
     */
    fun move(currentIds: List<String>, id: String, delta: Int): List<String> {
        val from = currentIds.indexOf(id)
        if (from < 0) return currentIds
        val to = (from + delta).coerceIn(0, currentIds.lastIndex)
        if (to == from) return currentIds
        val mutable = currentIds.toMutableList()
        mutable.removeAt(from)
        mutable.add(to, id)
        return mutable
    }

    /** Przenosi [id] na pozycję [index]; reszta zachowuje swoją kolejność. */
    fun moveTo(currentIds: List<String>, id: String, index: Int): List<String> =
        move(currentIds, id, index - currentIds.indexOf(id))

    /** Nowa kolejność widocznych kart wpisana w pełną listę: ukryte zostają na swoich miejscach. */
    fun mergeVisible(all: List<String>, visible: List<String>): List<String> {
        val moved = visible.toSet()
        val next = visible.iterator()
        return all.map { if (it in moved) next.next() else it }
    }

    fun toggleHidden(hidden: Set<String>, id: String): Set<String> =
        if (id in hidden) hidden - id else hidden + id

    /**
     * Nazwy kategorii do wyboru przy przenoszeniu aplikacji: wszystkie istniejące (systemowe
     * i nadane ręcznie), bez duplikatów, alfabetycznie.
     */
    fun categoryChoices(effectiveCategories: Collection<String>): List<String> =
        effectiveCategories
            .map { it.ifBlank { "Inne" } }
            .distinct()
            .sortedBy { it.lowercase() }
}
