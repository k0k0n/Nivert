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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.DisposableEffect

/** „12,4 MB”. */
internal fun megabytes(bytes: Long): String = String.format(AppText.locale, "%.1f MB", bytes / 1_048_576.0)

/** Co mówią karta i popup na danym etapie. */
private class UpdateWords(ota: OtaUiState) {
    private val release = ota.availableRelease
    private val size = release?.assetSizeBytes ?: 0L
    private val installed = str(R.string.version_2, ota.currentVersionName)
    val title: String = when (ota.status) {
        OtaStatus.IDLE -> "Nivert"
        OtaStatus.CHECKING -> str(R.string.looking_for_updates)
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
        else -> installed
    }
    val button: String? = when (ota.status) {
        OtaStatus.IDLE, OtaStatus.UP_TO_DATE -> str(R.string.check_for_updates)
        OtaStatus.UPDATE_AVAILABLE -> str(R.string.update)
        OtaStatus.READY_TO_INSTALL -> str(R.string.install_2)
        OtaStatus.DOWNLOADING -> str(R.string.cancel)
        OtaStatus.ERROR -> str(R.string.retry)
        OtaStatus.CHECKING, OtaStatus.INSTALLING -> null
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
 * Karta na ekranie aktualizacji: stan, postęp i jedyny przycisk. Pobieranie wypełnia ją wodą.
 * Wyjście z ekranu nie przerywa pobierania, ale launcher nie zniknie już nikomu spod palca, żeby się zainstalować.
 */
@Composable
internal fun UpdateCard(ota: OtaUiState) {
    val context = LocalContext.current
    DisposableEffect(Unit) { onDispose { OtaHub.onUpdateWindowClosed() } }
    val words = UpdateWords(ota)
    SettingsGroup {
        Box {
            if (ota.status == OtaStatus.DOWNLOADING || ota.status == OtaStatus.INSTALLING) UpdateWater(ota, Modifier.matchParentSize())
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NivertMark(Modifier.size(46.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        CardText(words.title, 17f, FontWeight.SemiBold, LiquidColors.Ink)
                        CardText(words.subtitle, 13f, FontWeight.Medium, LiquidColors.ink(alpha = 0.78f))
                    }
                }
                if (words.note.isNotEmpty()) {
                    Text(
                        text = words.note,
                        color = LiquidColors.ink(alpha = 0.9f),
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(start = 2.dp, top = 10.dp, end = 2.dp)
                    )
                }
                words.button?.let { label ->
                    Spacer(Modifier.height(12.dp))
                    WideButton(label, Modifier.fillMaxWidth(), strong = true, primary = ota.status != OtaStatus.DOWNLOADING) {
                        when (ota.status) {
                            OtaStatus.IDLE, OtaStatus.UP_TO_DATE -> OtaHub.startCheckForUpdate(context)
                            OtaStatus.DOWNLOADING -> OtaHub.cancelActiveOperation(context)
                            else -> OtaHub.runAvailableUpdate(context)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Zaproszenie do aktualizacji na pulpicie, gdy Nivert nie może wysłać powiadomienia. Zjeżdża z góry, a stuknięte prowadzi do karty w Ustawieniach:
 * tam dzieje się cała aktualizacja. Zostawione w spokoju samo odjeżdża.
 */
@Composable
internal fun StartStage.UpdatePopupHost() {
    val ota by OtaHub.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    var offered by remember { mutableStateOf(false) }
    var hushed by hushedOffer
    val key = "${ota.availableRelease?.tagName}_${ota.status}"
    val homeIsFree = !hasPostNotificationsAccess && !isLoading && !isEditMode && !isTodayEditMode && !anyOverlayOpen

    LaunchedEffect(key, hushed, homeIsFree) {
        offered = offered && homeIsFree && ota.status in OFFERS && hushed != key
        if (ota.status !in OFFERS || hushed == key || !homeIsFree) return@LaunchedEffect
        owner.whileOnTop {
            // Pobieranie w tle rusza zaraz po znalezieniu wersji, więc krótkie „jest nowa” tylko by mignęło.
            if (!offered) delay(OFFER_AFTER_MS)
            offered = true
            delay(OFFER_STAYS_MS)
            hushed = key
            awaitCancellation()
        }
    }
    LaunchedEffect(offered) { updatePopupShown = offered }
    fun close() {
        hushed = key
        offered = false
    }
    UpdatePopup(
        shown = offered,
        ota = ota,
        settings = settings,
        onOpen = {
            close()
            openUpdates()
        },
        onClose = ::close
    )
}

/** Wersja i etap, o których popup już powiedział. Żyje tyle co proces, żeby obrót ekranu nie pokazywał go drugi raz. */
private val hushedOffer = mutableStateOf("")

private const val OFFER_AFTER_MS = 900L
private const val OFFER_STAYS_MS = 10_000L
private val PILL = 60.dp

/** Pigułka zjeżdża z góry od razu cała. Przesunięta palcem w górę znika. */
@Composable
private fun UpdatePopup(shown: Boolean, ota: OtaUiState, settings: LauncherSettings, onOpen: () -> Unit, onClose: () -> Unit) {
    /** 0 = nad ekranem, 1 = na miejscu. */
    val drop = remember { Animatable(0f) }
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
            present = false
        }
    }
    if (!present) return

    val scope = rememberCoroutineScope()
    val words = UpdateWords(last)
    var full by remember { mutableStateOf(Size.Zero) }
    val corner = with(LocalDensity.current) { PILL.toPx() / 2f }

    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 14.dp, top = 6.dp, end = 14.dp), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .graphicsLayer { translationY = (drop.value - 1f) * 160.dp.toPx() + pulled.value }
                .onSizeChanged { full = it.toSize() }
                .popupGlass(settings, { Rect(0f, 0f, full.width, full.height) }, { corner })
                .clip(RoundedCornerShape(PILL / 2))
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
                .silentClick(onOpen)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().height(PILL).padding(start = 6.dp, end = 11.dp)
            ) {
                NivertMark(Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    CardText(words.title, 15f, FontWeight.SemiBold, LiquidColors.Ink)
                    CardText(words.subtitle, 12.5f, FontWeight.Medium, LiquidColors.ink(alpha = 0.78f))
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(LiquidColors.ink(alpha = 0.20f))
                        .clickable(onClick = onOpen)
                        .padding(horizontal = 15.dp)
                ) { CardText(str(R.string.see), 14f, FontWeight.SemiBold, LiquidColors.Ink) }
            }
        }
    }
}

@Composable
private fun CardText(text: String, size: Float, weight: FontWeight, color: Color) =
    Text(text = text, color = color, fontSize = size.sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Woda pod napisami podnosi się razem z pobieraniem, a przy instalacji karta jest pełna. */
@Composable
private fun UpdateWater(ota: OtaUiState, modifier: Modifier) {
    val level by animateFloatAsState(
        if (ota.status == OtaStatus.DOWNLOADING) ota.downloadProgress else 1f,
        tween(700, easing = LinearOutSlowInEasing), label = "updateWater"
    )
    val water = rememberCardWater(22.dp, UPDATE_FLOW, active = true) { level }
    Box(modifier.cardWater(water, ActiveTheme.tonal?.primary ?: WATER_BLUE))
}

/** Tak spokojnie jak w minutniku. */
private const val UPDATE_FLOW = 0.42f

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
