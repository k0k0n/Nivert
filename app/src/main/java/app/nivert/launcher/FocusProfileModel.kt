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

    fun applyProfileToState(
        state: LauncherState,
        profileId: String
    ): LauncherState {
        val profile = state.focusProfiles.find { it.id == profileId }
            ?: return state.copy(activeProfileId = FOCUS_PROFILE_NORMAL_ID)
        val allPresets = builtInAppearancePresets() + state.customPresets
        val linkedPreset = profile.presetId?.let { pid -> allPresets.find { it.id == pid } }
        val updatedSettings = if (linkedPreset != null) {
            state.settings.applyPreset(linkedPreset)
        } else {
            state.settings
        }
        return state.copy(
            activeProfileId = profile.id,
            settings = updatedSettings
        )
    }

    fun formatSchedule(profile: FocusProfile): String {
        val s = profile.startHour.coerceIn(0, 23).toString().padStart(2, '0')
        val e = profile.endHour.coerceIn(0, 23).toString().padStart(2, '0')
        return "$s:00–$e:00"
    }
}
