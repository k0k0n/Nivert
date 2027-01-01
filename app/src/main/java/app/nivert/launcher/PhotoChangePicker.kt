package app.nivert.launcher

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal val PHOTO_WIDGETS = setOf(WidgetType.PHOTO_SMALL, WidgetType.PHOTO_WIDE, WidgetType.PHOTO_LARGE)

/** Wybór efektu z podglądami na zdjęciach z ramki. Każdy pokazuje się raz po otwarciu i przy stuknięciu, a potem stoi. */
@Composable
internal fun PhotoChangePicker(settings: LauncherSettings, onChoose: (PhotoChange) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptics = rememberLiquidHaptics()
    val inFolder by PhotoFolder.content.collectAsState()
    val files = settings.photoWidgetFolder?.let { tree -> inFolder?.takeIf { it.tree == tree }?.files }?.takeIf { it.isNotEmpty() } ?: settings.photoWidgetFiles
    val some = files.take(SAMPLES)
    val samples = remember { PhotoSamples.pair }
    var photos by remember { mutableStateOf(samples) }
    LaunchedEffect(some) { photos = loaded(context, some).let { own -> if (own.size >= 2) own else if (own.size == 1) own + samples[1] else samples } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        PhotoChange.entries.chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                pair.forEachIndexed { column, change ->
                    PhotoChangeTile(change, change == settings.photoWidgetChange, photos, order = row * 2 + column, modifier = Modifier.weight(1f)) {
                        haptics.tick()
                        onChoose(change)
                    }
                }
            }
        }
    }
}

private suspend fun loaded(context: Context, files: List<String>): List<ImageBitmap> = files.mapNotNull { PhotoWidgetHub.loadPreview(context, it) }

@Composable
private fun PhotoChangeTile(change: PhotoChange, isChosen: Boolean, photos: List<ImageBitmap>, order: Int, modifier: Modifier, onChoose: () -> Unit) {
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(photos) {
        // Jeden po drugim, a nie wszystkie naraz: łatwiej je porównać i lżej dla telefonu.
        delay(FIRST_MS + order * NEXT_MS)
        shown++
    }
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(LiquidColors.ink(alpha = if (isChosen) 0.20f else 0.08f))
            .border(if (isChosen) 1.6.dp else 0.8.dp, if (isChosen) LiquidColors.Accent else LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(18.dp))
            .clickable(role = Role.RadioButton) { shown++; onChoose() }
            .semantics { selected = isChosen }
            .padding(7.dp)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(12.dp)).clearAndSetSemantics {}) {
            PhotoDrop(photos[shown % photos.size], "", from = { null }, Modifier.matchParentSize(), change)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 5.dp, end = 3.dp, top = 7.dp, bottom = 2.dp)) {
            Text(change.label, color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (isChosen) LiquidIcon(LiquidIconKind.CHECK, size = 15.dp, tint = LiquidColors.Accent, strokeWidthDp = 2.4.dp)
        }
    }
}

private const val SAMPLES = 3
private const val FIRST_MS = 500L
private const val NEXT_MS = 650L

/** Dwa narysowane widoki na czas, gdy ramka nie ma jeszcze własnych zdjęć. */
private object PhotoSamples {
    val pair: List<ImageBitmap> by lazy {
        listOf(
            view(listOf(Color(0xFF274070), Color(0xFFB87088), Color(0xFFFFB882)), Color(0xFFFFE6B4), Color(0xFF4C4A78), Color(0xFF1B2444), 0.68f),
            view(listOf(Color(0xFF2E7FB8), Color(0xFF8CC9E8), Color(0xFFE2F4F8)), Color(0xFFFFFFFF), Color(0xFF3E8F7A), Color(0xFF17564D), 0.30f)
        )
    }

    private fun view(sky: List<Color>, sun: Color, far: Color, near: Color, sunAt: Float): ImageBitmap {
        val image = ImageBitmap(480, 300)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(480f, 300f)) {
            drawRect(Brush.verticalGradient(sky))
            drawCircle(sun, 30f, Offset(480f * sunAt, 118f))
            fun ridge(color: Color, vararg y: Float) = drawPath(Path().apply {
                moveTo(0f, 300f)
                y.forEachIndexed { i, high -> lineTo(480f * i / (y.size - 1), high) }
                lineTo(480f, 300f)
                close()
            }, color)
            ridge(far, 210f, 130f, 190f, 110f, 200f, 160f, 215f)
            ridge(near, 250f, 215f, 245f, 200f, 255f, 220f, 240f)
        }
        return image
    }
}
