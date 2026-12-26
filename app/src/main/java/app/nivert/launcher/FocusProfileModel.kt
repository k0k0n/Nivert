package app.nivert.launcher

// Model profili skupienia i czysta logika harmonogramu (bez Compose) — testowane w FocusProfileEngineTest.

const val FOCUS_PROFILE_NORMAL_ID = "profile_normal"
const val FOCUS_PROFILE_WORK_ID = "profile_work"
const val FOCUS_PROFILE_PRIVATE_ID = "profile_private"
const val FOCUS_PROFILE_NIGHT_ID = "profile_night"

data class FocusProfile(
    val id: String,
    val name: String,
    val visiblePages: List<Int> = emptyList(), // empty = all pages visible
    val presetId: String? = null,
    val scheduleEnabled: Boolean = false,
    val startHour: Int = 8,
    val endHour: Int = 16
)

fun defaultFocusProfiles(): List<FocusProfile> = listOf(
    FocusProfile(
        id = FOCUS_PROFILE_NORMAL_ID,
        name = "Normalny",
        visiblePages = emptyList(),
        presetId = null,
        scheduleEnabled = false,
        startHour = 7,
        endHour = 22
    ),
    FocusProfile(
        id = FOCUS_PROFILE_WORK_ID,
        name = "Praca",
        visiblePages = listOf(0),
        presetId = "preset_titanium",
        scheduleEnabled = false,
        startHour = 8,
        endHour = 16
    ),
    FocusProfile(
        id = FOCUS_PROFILE_PRIVATE_ID,
        name = "Prywatnie",
        visiblePages = emptyList(),
        presetId = "preset_pure_glass",
        scheduleEnabled = false,
        startHour = 16,
        endHour = 22
    ),
    FocusProfile(
        id = FOCUS_PROFILE_NIGHT_ID,
        name = "Noc",
        visiblePages = listOf(0),
        presetId = "preset_dark_night",
        scheduleEnabled = false,
        startHour = 22,
        endHour = 6
    )
)

object FocusProfileEngine {
    fun resolveVisiblePages(
        totalPageCount: Int,
        activeProfile: FocusProfile?,
        isEditMode: Boolean
    ): List<Int> {
        val safeTotal = totalPageCount.coerceAtLeast(1)
        val allPages = (0 until safeTotal).toList()
        if (isEditMode || activeProfile == null || activeProfile.visiblePages.isEmpty()) {
            return allPages
        }
        val filtered = activeProfile.visiblePages
            .filter { it in 0 until safeTotal }
            .distinct()
            .sorted()
        return filtered.ifEmpty { listOf(0) }
    }

    /** Strony zmieniły numery: [moved] oddaje nowy numer albo null, gdy strony już nie ma. */
    fun followPages(profiles: List<FocusProfile>, moved: (Int) -> Int?): List<FocusProfile> = profiles.map { profile ->
        // Pusta lista znaczy „wszystkie strony”, więc profil bez żadnej ze swoich stron dostaje pierwszą.
        if (profile.visiblePages.isEmpty()) profile
        else profile.copy(visiblePages = profile.visiblePages.mapNotNull(moved).distinct().sorted().ifEmpty { listOf(0) })
    }

    fun resolveScheduledProfileId(
        profiles: List<FocusProfile>,
        currentHour: Int
    ): String? {
        val hour = currentHour.coerceIn(0, 23)
        for (profile in profiles) {
            if (!profile.scheduleEnabled) continue
            val s = profile.startHour.coerceIn(0, 23)
            val e = profile.endHour.coerceIn(0, 23)
            val matches = if (s == e) {
                true
            } else if (s < e) {
                hour in s until e
            } else {
                hour >= s || hour < e
            }
            if (matches) return profile.id
        }
        return null
    }

    /**
     * Tryb ze stylem zmienia wygląd, a tryb bez stylu oddaje ten sprzed zmiany. Wygląd poprawiony ręcznie w trakcie trybu
     * uznajemy za własny i zostaje. [before] = tryby sprzed zapisania zmian w edytorze.
     */
    fun applyProfileToState(
        state: LauncherState,
        profileId: String,
        before: List<FocusProfile> = state.focusProfiles
    ): LauncherState {
        val profile = state.focusProfiles.find { it.id == profileId }
            ?: return state.copy(activeProfileId = FOCUS_PROFILE_NORMAL_ID, clockProfileId = null)
        val worn = presetOf(state, before.find { it.id == state.activeProfileId })
        val next = presetOf(state, profile)
        val settings = state.settings
        val untouched = worn != null && listOfNotNull(worn, formerBuiltInPreset(worn)).any { settings.applyPreset(it) == settings }
        val own = if (untouched) state.ownLook else settings.toAppearancePreset(id = "own", name = "own")
        return state.copy(
            activeProfileId = profile.id,
            clockProfileId = null,
            ownLook = if (next != null) own else null,
            settings = when {
                next != null -> settings.applyPreset(next)
                untouched && own != null -> settings.applyPreset(own)
                else -> settings
            }
        )
    }

    private fun presetOf(state: LauncherState, profile: FocusProfile?): AppearancePreset? =
        profile?.presetId?.let { id -> (builtInAppearancePresets() + state.customPresets).find { it.id == id } }

    /**
     * Co ma zrobić zegar o tej godzinie: tryb do włączenia albo null. [seen] = tryb pasujący przy poprzednim sprawdzeniu,
     * dzięki czemu wybór ręczny w środku godzin zostaje do ich końca.
     */
    fun clockChange(state: LauncherState, hour: Int, seen: String?): String? {
        val now = resolveScheduledProfileId(state.focusProfiles, hour)
        return when {
            now != null -> now.takeIf { it != seen && it != state.activeProfileId }
            // Koniec godzin. Tryb wybrany ręcznie zostaje.
            state.clockProfileId != null && state.clockProfileId == state.activeProfileId -> FOCUS_PROFILE_NORMAL_ID
            else -> null
        }
    }

    fun formatSchedule(profile: FocusProfile): String {
        fun hour(value: Int) = AppText.clock(value.coerceIn(0, 23).toString().padStart(2, '0') + ":00")
        return "${hour(profile.startHour)}–${hour(profile.endHour)}"
    }

    /** Co tryb zmienia, zwykłymi słowami: strony, wygląd i godziny. */
    fun describe(profile: FocusProfile, pageCount: Int, customPresets: List<AppearancePreset>): String {
        val pages = resolveVisiblePages(pageCount, profile, isEditMode = false)
        val look = profile.presetId?.let { id -> (builtInAppearancePresets() + customPresets).find { it.id == id } }
        return listOfNotNull(
            when {
                pages.size >= pageCount.coerceAtLeast(1) -> str(R.string.mode_all_pages)
                pages.size == 1 -> str(R.string.mode_only_page, pages.first() + 1)
                else -> str(R.string.mode_only_pages, pages.joinToString { "${it + 1}" })
            },
            if (look != null) str(R.string.mode_look, look.title) else str(R.string.mode_own_look),
            if (profile.scheduleEnabled) formatSchedule(profile) else null
        ).joinToString(" · ")
    }

    fun icon(profile: FocusProfile): LiquidIconKind = when (profile.id) {
        FOCUS_PROFILE_WORK_ID -> LiquidIconKind.BRIEFCASE
        FOCUS_PROFILE_PRIVATE_ID -> LiquidIconKind.PERSON
        FOCUS_PROFILE_NIGHT_ID -> LiquidIconKind.MOON
        else -> LiquidIconKind.HOME
    }
}
