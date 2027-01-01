package app.nivert.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Widżety, które mają wygląd do wyboru. Ten sam wybór jest w edycji na pulpicie i na stronie Dzisiaj. */
internal object WidgetLook {
    private val MUSIC = setOf(WidgetType.MUSIC_SMALL, WidgetType.MUSIC_WIDE)

    fun hasClock(type: WidgetType?): Boolean = type == WidgetType.CLOCK_WIDE
    fun hasPhotos(type: WidgetType?): Boolean = type in PHOTO_WIDGETS
    fun hasCover(type: WidgetType?): Boolean = type in MUSIC
    fun has(type: WidgetType?): Boolean = hasClock(type) || hasPhotos(type) || hasCover(type)
}

@Composable
internal fun WidgetLookPickers(types: Collection<WidgetType>, settings: LauncherSettings, hasCalendarAccess: Boolean, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit) {
    val photos = types.any(WidgetLook::hasPhotos)
    val cover = types.any(WidgetLook::hasCover)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (types.any(WidgetLook::hasClock)) {
            LookHeader(str(R.string.clock_face))
            ClockFacePicker(settings.clockFace, settings.weatherLat < 0.0, hasCalendarAccess, { face -> onChange { it.copy(clockFace = face) } })
        }
        if (photos || cover) {
            LookHeader(str(if (photos) R.string.photo_change else R.string.cover_change))
            PhotoChangePicker(settings, { change -> onChange { it.copy(photoWidgetChange = change) } })
            Text(str(R.string.photo_and_cover_change), color = LiquidColors.ink(alpha = 0.66f), fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun LookHeader(text: String) = Text(text, color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

/** Okno z samym wyglądem jednego widżetu. */
@Composable
internal fun WidgetLookDialog(type: WidgetType, settings: LauncherSettings, hasCalendarAccess: Boolean, onDismiss: () -> Unit, onChange: ((LauncherSettings) -> LauncherSettings) -> Unit) {
    WindowFrame(onDismiss, PaddingValues(horizontal = 22.dp, vertical = 20.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowGlass(26.dp, settings, rememberWindowSurface(settings))
                .keepsTaps()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text(type.title, color = LiquidColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(str(R.string.today_page), color = LiquidColors.ink(alpha = 0.62f), fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
            WidgetLookPickers(listOf(type), settings, hasCalendarAccess, onChange)
        }
    }
}
