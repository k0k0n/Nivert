package app.nivert.launcher

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Tyle bez ruchu strony wystarczy, żeby kropki zamieniły się w „Szukaj”. */
internal const val PILL_REST_MS = 200L
private const val TO_SEARCH_MS = 240
private const val TO_DOTS_MS = 180

/**
 * Końcówka ruchu strony to kilka pikseli, które dociągają się jeszcze długo po tym, jak oko widzi już postój.
 * Czekanie na jej koniec zostawiało kropki na ekranie prawie dwie sekundy.
 */
private const val PAGE_STILL = 0.01f

/** Jedna szklana pigułka nad dockiem: „Szukaj” w spoczynku i kropki stron w ruchu. Płynnie zmienia szerokość. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SearchPillOrPageDots(
    pagerState: PagerState,
    isEditMode: Boolean,
    homePageCount: Int,
    settings: LauncherSettings,
    onOpenSearch: () -> Unit,
    onOpenPageOverview: () -> Unit,
    onOpenScreenMenu: (Rect?) -> Unit,
    onJumpToPage: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val anchor = rememberLayoutAnchor()
    val palette = LocalGlassPalette.current
    val showDots = isEditMode || rememberPageMoves(pagerState, homePageCount)
    // 0 = „Szukaj”, 1 = kropki.
    val morph = animateFloatAsState(
        if (showDots) 1f else 0f, tween(if (showDots) TO_DOTS_MS else TO_SEARCH_MS, easing = FastOutSlowInEasing), label = "pagePill"
    )
    // W Palecie wyszukiwanie jest w pasku pod dockiem, więc tu pojawiają się tylko kropki.
    val hasSearch = palette.tonal == null
    val glass = cardGlass(settings)
    val shape = RoundedCornerShape(50)
    val backdrop = palette.classic?.dock ?: rememberWidgetBackdropColor(settings, palette)
    val fill = rememberGlassFillBrush(glass, palette)
    val rim = remember(glass, palette) { palette.cardRimBrush(glass) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(bottom = 8.dp)
            .height(24.dp)
            .then(anchor.modifier)
    ) {
        val touch = when {
            isEditMode -> Modifier.clickable(onClick = onOpenPageOverview)
            showDots || !hasSearch -> Modifier
            // Przed clip(): obszar dotyku może być wtedy wyższy niż sama pigułka (24 dp).
            else -> Modifier.combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = str(R.string.search),
                onLongClickLabel = str(R.string.screen_menu),
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onOpenScreenMenu(anchor.bounds)
                },
                onClick = onOpenSearch
            )
        }
        val look = if (hasSearch) {
            Modifier
                .height(24.dp)
                .wallpaperRim(12.dp)
                .clip(shape)
                .background(backdrop)
                .background(fill)
                .liquidFrostGlassSurface(glass.glassFrost)
                .lightGlassEdge(shape, glass)
                .border(0.85.dp, rim, shape)
        } else {
            Modifier
                .height(24.dp)
                .graphicsLayer { alpha = morph.value }
                .clip(shape)
                .background(backdrop.copy(alpha = if (isEditMode) 0.42f else 0.26f))
                .border(0.7.dp, LiquidColors.inkLine(alpha = 0.22f), shape)
        }
        PillMorph(
            morph = morph,
            modifier = touch.then(look).then(if (isEditMode) Modifier.border(1.dp, LiquidColors.inkLine(alpha = 0.52f), shape) else Modifier),
            search = if (hasSearch) ({ SearchLabel() }) else null,
            dots = {
                PageDots(pagerState, homePageCount) { page ->
                    if (isEditMode && page in 1..homePageCount) onOpenPageOverview() else onJumpToPage(page)
                }
            }
        )
    }
}

/** Czy strona się rusza albo ruszała się przed chwilą. */
@Composable
private fun rememberPageMoves(pagerState: PagerState, homePageCount: Int): Boolean {
    val isDragged = pagerState.interactionSource.collectIsDraggedAsState()
    val isMoving by remember(pagerState) { derivedStateOf { isDragged.value || pagerState.currentPageOffsetFraction.absoluteValue > PAGE_STILL } }
    // Obok pulpitu docka nie widać. Kropki czekają tam gotowe, żeby po powrocie zamiana była jedna, a nie dwie.
    val isAway by remember(pagerState, homePageCount) { derivedStateOf { pagerState.currentPage !in 1..homePageCount } }
    var isResting by remember { mutableStateOf(true) }
    LaunchedEffect(isMoving || isAway) {
        if (isMoving || isAway) {
            isResting = false
        } else if (!isResting) {
            delay(PILL_REST_MS)
            isResting = true
        }
    }
    return isMoving || isAway || !isResting
}

/** Stara treść gaśnie, zanim nowa się pokaże. Mijają się ledwo widoczne, żeby szkło ani na chwilę nie było puste. */
@Composable
private fun PillMorph(morph: State<Float>, modifier: Modifier, search: (@Composable () -> Unit)?, dots: @Composable () -> Unit) {
    val seesDots by remember(morph) { derivedStateOf { morph.value > 0f } }
    val seesSearch by remember(morph) { derivedStateOf { morph.value < 1f } }
    fun Modifier.fades(seen: () -> Float) = graphicsLayer {
        val shown = ((seen() - 0.42f) / 0.58f).coerceIn(0f, 1f)
        alpha = shown
        scaleX = lerp(0.92f, 1f, shown)
        scaleY = scaleX
    }
    Layout(
        contents = listOf(
            { if (search != null && seesSearch) Box(Modifier.fades { 1f - morph.value }) { search() } },
            // Bez napisu gaśnie cała pigułka naraz. Kropki gaszone drugi raz mrugały na początku.
            { if (seesDots) Box(if (search == null) Modifier else Modifier.fades { morph.value }) { dots() } }
        ),
        modifier = modifier
    ) { (searches, pages), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val label = searches.firstOrNull()?.measure(loose)
        val row = pages.firstOrNull()?.measure(loose)
        val from = label?.width ?: row?.width ?: 0
        val to = row?.width ?: from
        // Zawsze o parzystą liczbę pikseli, bo inaczej wyśrodkowana treść drżałaby o piksel w bok.
        val width = from + ((to - from) * morph.value / 2f).roundToInt() * 2
        val height = maxOf(constraints.minHeight, label?.height ?: 0, row?.height ?: 0)
        layout(width, height) {
            label?.place((width - label.width) / 2, (height - label.height) / 2)
            row?.place((width - row.width) / 2, (height - row.height) / 2)
        }
    }
}

@Composable
private fun SearchLabel() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.height(24.dp).padding(horizontal = 11.dp)
    ) {
        LiquidIcon(LiquidIconKind.SEARCH, size = 10.dp, tint = LiquidColors.ink(alpha = 0.88f), strokeWidthDp = 1.5.dp)
        Text(text = str(R.string.search), color = LiquidColors.ink(alpha = 0.90f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

/** Widok Dzisiaj, strony pulpitu i Biblioteka. Światło przechodzi między nimi razem z palcem. */
@Composable
private fun PageDots(pagerState: PagerState, homePageCount: Int, onOpen: (Int) -> Unit) {
    fun Modifier.lit(page: Int, dim: Float, small: Float) = graphicsLayer {
        val near = 1f - (pagerState.currentPage + pagerState.currentPageOffsetFraction - page).absoluteValue.coerceIn(0f, 1f)
        alpha = lerp(dim, 1f, near)
        scaleX = lerp(small, 1f, near)
        scaleY = scaleX
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(24.dp).padding(horizontal = 10.dp)
    ) {
        Box(Modifier.padding(end = 2.dp).clickable { onOpen(0) }.lit(0, dim = 0.64f, small = 1f)) {
            LiquidIcon(LiquidIconKind.COMPASS, size = 10.dp, tint = LiquidColors.Ink, strokeWidthDp = 1.25.dp)
        }
        repeat(homePageCount) { index ->
            Box(
                Modifier
                    .size(6.dp)
                    .lit(index + 1, dim = 0.40f, small = 0.75f)
                    .clip(CircleShape)
                    .background(LiquidColors.Ink)
                    .clickable { onOpen(index + 1) }
            )
        }
        Box(Modifier.padding(start = 2.dp).clickable { onOpen(homePageCount + 1) }.lit(homePageCount + 1, dim = 0.64f, small = 1f)) {
            LiquidIcon(LiquidIconKind.WIDGET_GRID, size = 10.dp, tint = LiquidColors.Ink, strokeWidthDp = 1.25.dp)
        }
    }
}
