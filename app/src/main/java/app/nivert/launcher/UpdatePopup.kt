package app.nivert.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** „12,4 MB”. */
internal fun megabytes(bytes: Long): String = String.format(AppText.locale, "%.1f MB", bytes / 1_048_576.0)

/** Co mówi popup na danym etapie. */
private class PopupWords(ota: OtaUiState) {
    private val release = ota.availableRelease
    private val size = release?.assetSizeBytes ?: 0L
    val title: String = when (ota.status) {
        OtaStatus.CHECKING, OtaStatus.IDLE -> str(R.string.looking_for_updates)
        OtaStatus.DOWNLOADING -> str(R.string.downloading_percent, (ota.downloadProgress * 100).toInt())
        OtaStatus.INSTALLING -> str(R.string.installing)
        OtaStatus.UP_TO_DATE -> str(R.string.you_have_the_latest_version)
        OtaStatus.ERROR -> str(R.string.something_went_wrong)
        OtaStatus.UPDATE_AVAILABLE, OtaStatus.READY_TO_INSTALL -> "Nivert ${release?.versionName.orEmpty()}"
    }
    val subtitle: String = when (ota.status) {
        OtaStatus.UPDATE_AVAILABLE -> if (size > 0L) str(R.string.new_version_size, megabytes(size)) else str(R.string.new_version)
        OtaStatus.READY_TO_INSTALL -> str(R.string.downloaded_and_ready)
        OtaStatus.DOWNLOADING ->
            if (size > 0L) str(R.string.downloaded_of, megabytes((size * ota.downloadProgress).toLong()), megabytes(size))
            else "Nivert ${release?.versionName.orEmpty()}"
        OtaStatus.INSTALLING -> str(R.string.nivert_will_disappear_for_a_moment)
        else -> str(R.string.version_2, release?.versionName ?: ota.currentVersionName)
    }
    val button: String? = when (ota.status) {
        OtaStatus.UPDATE_AVAILABLE -> str(R.string.update)
        OtaStatus.READY_TO_INSTALL -> str(R.string.install_2)
        OtaStatus.DOWNLOADING -> str(R.string.cancel)
        OtaStatus.ERROR -> str(R.string.retry)
        else -> null
    }
    /** Dlaczego coś nie wyszło. */
    val note: String = when (ota.status) {
        OtaStatus.ERROR -> ota.message
        OtaStatus.READY_TO_INSTALL -> ota.installNote
        else -> ""
    }
}

private val OFFERS = setOf(OtaStatus.UPDATE_AVAILABLE, OtaStatus.READY_TO_INSTALL)

/**
 * Aktualizacja w małym popupie u góry. Sam pojawia się na chwilę na pulpicie, gdy jest nowa wersja.
 * [StartStage.showUpdate] = ktoś otworzył go z Ustawień albo z powiadomienia, więc zostaje do końca.
 */
@Composable
internal fun StartStage.UpdatePopupHost() {
    val ota by OtaHub.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    var offered by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var hushed by hushedOffer
    var held by remember { mutableStateOf(false) }
    val key = "${ota.availableRelease?.tagName}_${ota.status}"
    val hasReason = PopupWords(ota).note.isNotEmpty()
    val homeIsFree = !isLoading && !isEditMode && !isTodayEditMode && !overlays.anyOpenExcept(StartOverlay.Update::class)

    LaunchedEffect(key, hushed, homeIsFree, expanded) {
        offered = offered && homeIsFree && ota.status in OFFERS && hushed != key
        if (ota.status !in OFFERS || hushed == key || !homeIsFree) return@LaunchedEffect
        owner.whileOnTop {
            // Pobieranie w tle rusza zaraz po znalezieniu wersji, więc krótkie „jest nowa” tylko by mignęło.
            if (!offered) delay(OFFER_AFTER_MS)
            offered = true
            if (!expanded) {
                delay(OFFER_STAYS_MS)
                hushed = key
            }
            awaitCancellation()
        }
    }
    LaunchedEffect(showUpdate, ota.status, hasReason) {
        if (showUpdate) {
            held = true
            // Powód, dla którego coś nie wyszło, ma być widać bez stukania.
            expanded = hasReason
            if (ota.status == OtaStatus.UP_TO_DATE) {
                delay(LATEST_STAYS_MS)
                showUpdate = false
            }
        } else {
            OtaHub.onUpdateWindowClosed()
            expanded = false
            // Zamknięty przyciskiem Wstecz ma zniknąć, a nie zmienić się w propozycję na pulpicie.
            if (held && ota.status in OFFERS) hushed = key
            held = false
        }
    }

    val shown = showUpdate || offered
    LaunchedEffect(shown) { updatePopupShown = shown }
    fun close() {
        if (ota.status in OFFERS) hushed = key
        offered = false
        showUpdate = false
    }
    UpdatePopup(
        shown = shown,
        ota = ota,
        settings = settings,
        expanded = expanded,
        onTap = {
            if (expanded) expanded = false
            else if (hasReason || ota.status in OFFERS) {
                // Stuknięta propozycja już sama nie znika.
                showUpdate = true
                expanded = hasReason
            }
        },
        onButton = {
            if (ota.status == OtaStatus.DOWNLOADING) OtaHub.cancelActiveOperation(context)
            else {
                expanded = false
                OtaHub.runAvailableUpdate(context)
                showUpdate = true
            }
        },
        onClose = ::close
    )
}

/** Wersja i etap, o których popup już powiedział. Żyje tyle co proces, żeby obrót ekranu nie pokazywał go drugi raz. */
private val hushedOffer = mutableStateOf("")

private const val OFFER_AFTER_MS = 900L
private const val OFFER_STAYS_MS = 10_000L
private const val LATEST_STAYS_MS = 2_800L
private val PILL = 60.dp

/** Widoczny kawałek karty. Nowy przy każdej zmianie, bo ten sam obiekt zostawiałby stary obrys. */
private class SeenShape(val seen: Rect, val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(seen, CornerRadius(corner)))
}

/**
 * Pigułka zjeżdża z góry od razu cała. Pobieranie wypełnia ją wodą, a gdy coś nie wyjdzie, rozwija się i mówi dlaczego.
 * O zmianach nie opowiada, bo to robi [TellWhatChanged] już po aktualizacji.
 * Karta ma od razu pełny rozmiar, a ruch zmienia tylko to, ile z niej widać, więc nic nie układa się od nowa.
 */
@Composable
private fun UpdatePopup(
    shown: Boolean,
    ota: OtaUiState,
    settings: LauncherSettings,
    expanded: Boolean,
    onTap: () -> Unit,
    onButton: () -> Unit,
    onClose: () -> Unit
) {
    /** 0 = nad ekranem, 1 = na miejscu. */
    val drop = remember { Animatable(0f) }
    val tall = remember { Animatable(0f) }
    val pulled = remember { Animatable(0f) }
    var present by remember { mutableStateOf(false) }
    // Znikający popup dalej mówi to, co mówił, choć stan zdążył się już zmienić.
    var last by remember { mutableStateOf(ota) }
    if (shown) last = ota

    LaunchedEffect(shown) {
        if (shown) {
            present = true
            pulled.snapTo(0f)
            drop.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow))
        } else if (present) {
            drop.animateTo(0f, tween(260, easing = FastOutLinearInEasing))
            tall.snapTo(0f)
            present = false
        }
    }
    if (!present) return

    LaunchedEffect(expanded) {
        val goal = if (expanded) 1f else 0f
        // Jeszcze nad ekranem: wjeżdża już rozwinięta, zamiast robić dwa ruchy naraz.
        if (drop.value < 0.1f) tall.snapTo(goal)
        else tall.animateTo(goal, spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow))
    }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val words = PopupWords(last)
    var full by remember { mutableStateOf(Size.Zero) }
    val pillPx = with(density) { PILL.toPx() }
    fun seen() = Rect(0f, 0f, full.width, pillPx + (full.height - pillPx).coerceAtLeast(0f) * tall.value)
    fun corner() = pillPx / 2f

    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 14.dp, top = 6.dp, end = 14.dp), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .graphicsLayer { translationY = (drop.value - 1f) * (full.height * tall.value + 160.dp.toPx()) + pulled.value }
                .onSizeChanged { full = it.toSize() }
                .popupGlass(settings, ::seen, ::corner)
                .graphicsLayer {
                    clip = true
                    shape = SeenShape(seen(), corner())
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (pulled.value < -26.dp.toPx()) onClose()
                            else scope.launch { pulled.animateTo(0f) }
                        },
                        onDragCancel = { scope.launch { pulled.animateTo(0f) } }
                    ) { change, amount ->
                        change.consume()
                        scope.launch { pulled.snapTo((pulled.value + amount).coerceAtMost(0f)) }
                    }
                }
                .silentClick(onTap)
        ) {
            if (last.status == OtaStatus.DOWNLOADING || last.status == OtaStatus.INSTALLING) PopupWater(last)
            Column(Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(PILL)
                        .padding(start = 6.dp, end = 11.dp)
                ) {
                    NivertMark(Modifier.size(44.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        PopupText(words.title, 15f, FontWeight.SemiBold, LiquidColors.Ink)
                        PopupText(words.subtitle, 12.5f, FontWeight.Medium, LiquidColors.ink(alpha = 0.78f))
                    }
                    words.button?.let { label ->
                        Spacer(Modifier.width(10.dp))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(LiquidColors.ink(alpha = 0.20f))
                                .clickable(onClick = onButton)
                                .padding(horizontal = 15.dp)
                        ) { PopupText(label, 14f, FontWeight.SemiBold, LiquidColors.Ink) }
                    }
                }
                val opens = expanded || tall.value > 0f
                if (opens) PopupReason(words.note) { ((tall.value - 0.3f) / 0.7f).coerceIn(0f, 1f) }
            }
        }
    }
}

@Composable
private fun PopupText(text: String, size: Float, weight: FontWeight, color: Color) =
    Text(text = text, color = color, fontSize = size.sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Dlaczego coś nie wyszło. */
@Composable
private fun PopupReason(note: String, shown: () -> Float) {
    if (note.isEmpty()) return
    Text(
        text = note,
        color = LiquidColors.ink(alpha = 0.9f),
        fontSize = 14.sp,
        lineHeight = 19.sp,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = shown() }
            .padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 18.dp)
    )
}

/** Woda pod napisami podnosi się razem z pobieraniem, a przy instalacji pigułka jest pełna. */
@Composable
private fun PopupWater(ota: OtaUiState) {
    val level by animateFloatAsState(
        if (ota.status == OtaStatus.DOWNLOADING) ota.downloadProgress else 1f,
        tween(700, easing = LinearOutSlowInEasing), label = "updateWater"
    )
    val water = rememberCardWater(PILL / 2, POPUP_FLOW, active = true) { level }
    Box(Modifier.fillMaxWidth().height(PILL).cardWater(water, ActiveTheme.tonal?.primary ?: WATER_BLUE))
}

/** Tak spokojnie jak w minutniku. */
private const val POPUP_FLOW = 0.42f

/** Znak Nivert: dwa lodowe słupki i wstęga między nimi. */
@Composable
private fun NivertMark(modifier: Modifier) {
    Canvas(modifier) {
        val k = size.width / 108f
        fun p(x: Float, y: Float) = Offset(x * k, y * k)
        drawCircle(Color(0xFF10142B))
        val ice = Brush.linearGradient(0f to Color(0xFFC9F6FF), 0.45f to Color(0xFF8BE9FF), 1f to Color(0xFF1D7BFF), start = p(34f, 30f), end = p(56f, 78f))
        val ribbon = Brush.linearGradient(listOf(Color(0xF2F0B8FF), Color(0xD97A4DFF)), start = p(76f, 30f), end = p(50f, 78f))
        fun bar(brush: Brush, from: Offset, to: Offset) = drawLine(brush, from, to, 13f * k, StrokeCap.Round)
        bar(ice, p(39.5f, 70f), p(39.5f, 38f))
        bar(ice, p(68.5f, 70f), p(68.5f, 38f))
        bar(ribbon, p(39.5f, 38f), p(68.5f, 70f))
    }
}
