package app.nivert.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sin

/** Nowy użytkownik najpierw ma zobaczyć swój pulpit, a dopiero potem podpowiedź. */
private const val TIP_AFTER_MS = 1_500L

/**
 * Jednorazowa podpowiedź o „Tapecie w szkle”. Dostaje ją tylko świeża instalacja, a pamięć o niej leży na dysku,
 * bo telefon może zamknąć launcher, zanim karta zdąży się pokazać.
 */
internal object GlassTip {
    private const val KEY = "podpowiedz"

    private val _waits = MutableStateFlow(false)
    val waits: StateFlow<Boolean> = _waits.asStateFlow()

    /** [isNew] = na dysku nie było jeszcze żadnego pulpitu. */
    fun load(context: Context, isNew: Boolean) {
        if (isNew) save(context, true)
        _waits.value = prefs(context).getBoolean(KEY, false)
    }

    fun done(context: Context) {
        save(context, false)
        _waits.value = false
    }

    private fun save(context: Context, waits: Boolean) = prefs(context).edit().putBoolean(KEY, waits).apply()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("nivert_podpowiedzi", Context.MODE_PRIVATE)
}

/** Pokazuje podpowiedź, gdy na pulpicie nic się nie dzieje, a po zamknięciu już do niej nie wraca. */
@Composable
internal fun StartStage.OfferGlassWallpaper() {
    val waits by GlassTip.waits.collectAsState()
    if (!waits) return
    val powerSaving by rememberPowerSaveMode()
    val latestPowerSaving by rememberUpdatedState(powerSaving)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { isHomeQuiet && settings.wantsLens(latestPowerSaving) && !settings.wallpaperLensEnabled }.collectLatest { isGoodMoment ->
                if (!isGoodMoment || !lensWorks) return@collectLatest
                delay(TIP_AFTER_MS)
                if (withContext(Dispatchers.IO) { WallpaperCopy.canSet(context) }) overlays.open(StartOverlay.GlassTip)
            }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { overlays.isOpen(StartOverlay.GlassTip::class) }.dropWhile { !it }.first { !it }
        GlassTip.done(context)
    }
    // Zdjęcie już jest w szkle: wybrane z tej karty albo wcześniej w Ustawieniach.
    val isOn = settings.wallpaperLensEnabled
    LaunchedEffect(isOn, isLoading) {
        if (!isOn || isLoading) return@LaunchedEffect
        overlays.close(StartOverlay.GlassTip::class)
        GlassTip.done(context)
    }
}

internal val StartStage.isHomeQuiet: Boolean
    get() = !isLoading && !fingerOnScreen && !anyOverlayOpen && !isEditMode && !isTodayEditMode && !islandExpanded.value &&
        homeRemoval == null && pendingNativeWidget == null && !pagerState.isScrollInProgress && pagerState.currentPage in 1..homePageCount

@Composable
internal fun StartStage.GlassTipWindow() {
    val isOpen = overlays.isOpen(StartOverlay.GlassTip::class)
    val close = { overlays.close(StartOverlay.GlassTip::class) }
    AnimatedVisibility(visible = isOpen, enter = sheetEnter, exit = sheetExit) {
        SwipeDownToDismissContainer(isVisible = isOpen, onDismiss = close) {
            val isSetting by launcherViewModel.isSettingWallpaper
            GlassTipCard(settings, isSetting, onChoose = { launchers.wallpaper.launch("image/*") }, onDismiss = close)
        }
    }
}

@Composable
private fun GlassTipCard(settings: LauncherSettings, isSetting: Boolean, onChoose: () -> Unit, onDismiss: () -> Unit) {
    val surface = rememberWindowSurface(settings, densityBoost = 0.06f)
    WindowFrame(onDismiss, PaddingValues(18.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowGlass(30.dp, settings, surface)
                .keepsTaps()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            GlassShow()
            Spacer(Modifier.height(18.dp))
            Text(str(R.string.wallpaper_in_glass), color = LiquidColors.Ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(str(R.string.glass_tip_what), color = LiquidColors.ink(alpha = 0.92f), fontSize = 15.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(8.dp))
            Text(str(R.string.glass_tip_how), color = LiquidColors.ink(alpha = 0.72f), fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                WideButton(str(R.string.not_now), Modifier.weight(1f), onClick = onDismiss)
                WideButton(
                    str(if (isSetting) R.string.setting_wallpaper else R.string.choose_photo),
                    Modifier.weight(1.35f), strong = true, enabled = !isSetting, onClick = onChoose
                )
            }
        }
    }
}

private const val SHOW_RATIO = 1.75f
private const val SHOW_WIDTH = 840
private const val DRIFT_MS = 5_600

/** Żywy pokaz: szklany widżet płynie powoli nad obrazkiem i widać, jak go powiększa i wygina. To samo szkło co na pulpicie. */
@Composable
private fun GlassShow() {
    val pen by produceState<RimPen?>(null) { value = withContext(Dispatchers.Default) { rimPenOf(GlassShowPicture.paint(SHOW_WIDTH, (SHOW_WIDTH / SHOW_RATIO).roundToInt())) } }
    val shown by animateFloatAsState(if (pen == null) 0f else 1f, tween(220), label = "glassShow")
    val drift by rememberInfiniteTransition(label = "glassShow").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(DRIFT_MS, easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)), RepeatMode.Reverse),
        label = "drift"
    )
    val measurer = rememberTextMeasurer()
    val now = remember { LocalTime.now().let { clockText(it.hour * 60 + it.minute) } }
    val today = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern(AppText.datePattern("EEEE, d MMM"), AppText.locale)).replaceFirstChar { it.uppercase() }
    }
    // Obrazek jest zawsze ten sam, więc napisy też są białe w obu trybach.
    val shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 1f), 8f)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(SHOW_RATIO)
            .clip(RoundedCornerShape(20.dp))
            .clearAndSetSemantics {}
            .graphicsLayer { alpha = shown }
            .drawBehind {
                val glass = pen ?: return@drawBehind
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@drawBehind
                drawPicture(glass.photo)
                val card = Size(minOf(172.dp.toPx(), size.width * 0.58f), 98.dp.toPx())
                val side = 18.dp.toPx()
                val left = side + (size.width - card.width - side * 2f) * drift
                val top = (size.height - card.height) * 0.62f - sin(drift * Math.PI.toFloat()) * 8.dp.toPx()
                val rect = Rect(Offset(left, top), card)
                val corner = 24.dp.toPx()
                glass.under(this, rect, corner, 1f, RimZone.Everywhere)
                // Węższy brzeg niż na pulpicie, bo i widżet jest mniejszy. Szeroki zostawiał w środku strzępy obrazu.
                glass.draw(this, rect, corner, 1f, RimZone.Everywhere, toned = 1f, deep = 15.dp.toPx(), water = false)
                val time = measurer.measure(now, TextStyle(Color.White, 30.sp, FontWeight.Light, shadow = shadow))
                val date = measurer.measure(today, TextStyle(Color.White, 12.sp, FontWeight.Medium, shadow = shadow))
                val gap = 1.dp.toPx()
                val textTop = rect.center.y - (time.size.height + date.size.height + gap) / 2f
                drawText(time, topLeft = Offset(rect.center.x - time.size.width / 2f, textTop))
                drawText(date, topLeft = Offset(rect.center.x - date.size.width / 2f, textTop + time.size.height + gap))
            }
    )
}

/** Tak samo powiększony jak tapeta w telefonie, bo tak liczy go szkło. */
private fun DrawScope.drawPicture(picture: Bitmap) = scale(WallpaperCopy.systemZoom) {
    drawImage(picture.asImageBitmap(), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
}

/** Obrazek do pokazu: zachód słońca nad wzgórzami. Rysowany w kodzie, więc nic nie waży i nie jest niczyim zdjęciem. */
private object GlassShowPicture {
    fun paint(width: Int, height: Int): Bitmap {
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(picture)
        val w = width.toFloat()
        val h = height.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun fade(top: Float, bottom: Float, vararg colors: Long) {
            paint.shader = LinearGradient(0f, top, 0f, bottom, IntArray(colors.size) { colors[it].toInt() }, null, Shader.TileMode.CLAMP)
        }
        fade(0f, h * 0.72f, 0xFF22346B, 0xFF6C4F97, 0xFFE07A7E, 0xFFFFC27A)
        canvas.drawRect(0f, 0f, w, h, paint)
        fade(h * 0.16f, h * 0.48f, 0xFFFFE3A6, 0xFFFFA65E)
        canvas.drawCircle(w * 0.70f, h * 0.31f, h * 0.14f, paint)
        fun hills(level: Float, tall: Float, waves: Float, shift: Float, top: Long, bottom: Long) {
            val line = Path().apply {
                moveTo(0f, h)
                for (x in 0..width step 4) {
                    val t = x / w * Math.PI.toFloat() * 2f
                    lineTo(x.toFloat(), h * (level - tall * (sin(t * waves + shift) * 0.65f + sin(t * waves * 2.3f + shift * 1.7f) * 0.35f)))
                }
                lineTo(w, h)
                close()
            }
            fade(h * (level - tall), h, top, bottom)
            canvas.drawPath(line, paint)
        }
        hills(0.60f, 0.10f, 1.1f, 0.6f, 0xFFA85C8C, 0xFF6A3F7C)
        hills(0.72f, 0.09f, 1.5f, 2.4f, 0xFF5B3E80, 0xFF352A63)
        hills(0.86f, 0.08f, 1.2f, 4.4f, 0xFF27315F, 0xFF121A3A)
        return picture
    }
}
