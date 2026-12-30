package app.nivert.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Zdjęcie z ramki na cały ekran: wyrasta z widżetu, a przy zamknięciu do niego wraca.

/** Miejsce zdjęcia o wymiarach [photo] w polu [room]. [covers] = wypełnia pole jak w ramce, inaczej widać je całe. */
internal fun photoRect(photo: Size, room: Rect, covers: Boolean): Rect {
    val across = room.width / photo.width
    val down = room.height / photo.height
    val s = if (covers) maxOf(across, down) else minOf(across, down)
    val w = photo.width * s
    val h = photo.height * s
    return Rect(Offset(room.center.x - w / 2f, room.center.y - h / 2f), Size(w, h))
}

/** Powiększenie palcami. Zdjęcie nie odjeżdża poza ekran i nie robi się mniejsze niż całe. */
@Stable
internal class PhotoZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var move by mutableStateOf(Offset.Zero)
        private set
    /** Całe zdjęcie w środku ekranu [room]. */
    private var fit = Size.Zero
    private var room = Size.Zero

    val isZoomed: Boolean get() = scale > 1.01f

    fun measured(fit: Size, room: Size) {
        this.fit = fit
        this.room = room
    }

    /** [at] zostaje pod palcami. */
    fun by(zoom: Float, pan: Offset, at: Offset) {
        val next = (scale * zoom).coerceIn(1f, MOST)
        val from = at - Offset(room.width / 2f, room.height / 2f)
        set(next, from - (from - move) * (next / scale) + pan)
    }

    private fun set(next: Float, to: Offset) {
        scale = next
        val x = ((fit.width * next - room.width) / 2f).coerceAtLeast(0f)
        val y = ((fit.height * next - room.height) / 2f).coerceAtLeast(0f)
        move = Offset(to.x.coerceIn(-x, x), to.y.coerceIn(-y, y))
    }

    suspend fun toggle(at: Offset) {
        val goal = if (isZoomed) 1f else DOUBLE_TAP
        glide(goal, at)
    }

    suspend fun reset() = if (scale != 1f) glide(1f, Offset(room.width / 2f, room.height / 2f)) else Unit

    private suspend fun glide(goal: Float, at: Offset) {
        val from = scale
        Animatable(0f).animateTo(1f, tween(260, easing = FastOutSlowInEasing)) { by(lerp(from, goal, value) / scale, Offset.Zero, at) }
    }

    fun rect(photo: Rect): Rect {
        val middle = photo.center + move
        return Rect(middle - Offset(photo.width * scale / 2f, photo.height * scale / 2f), Size(photo.width * scale, photo.height * scale))
    }

    companion object {
        const val MOST = 5f
        const val DOUBLE_TAP = 2.5f
    }
}

@Composable
internal fun StartStage.PhotoWindow() {
    val overlay = overlays.get(StartOverlay.Photo::class)
    var last by remember { mutableStateOf(overlay) }
    LaunchedEffect(overlay) { if (overlay != null) last = overlay }
    AnimatedVisibility(
        visible = overlay != null,
        enter = EnterTransition.None,
        exit = fadeOut(tween(60, delayMillis = CARD_SHRINK_MS - 60))
    ) {
        val open = overlay ?: last ?: return@AnimatedVisibility
        val grow = remember { Animatable(0f) }
        LaunchedEffect(overlay != null) {
            if (overlay != null) grow.animateTo(1f, tween(CARD_GROW_MS, easing = FastOutSlowInEasing))
            else grow.animateTo(0f, tween(CARD_SHRINK_MS, easing = FastOutSlowInEasing))
        }
        // Ramka czeka, żeby zdjęcie wróciło dokładnie na siebie.
        DisposableEffect(open.turn) {
            open.turn.isOpen = true
            onDispose { open.turn.isOpen = false }
        }
        val close = { overlays.close(StartOverlay.Photo::class) }
        var pulled by remember { mutableFloatStateOf(0f) }
        SwipeDownToDismissContainer(isVisible = overlay != null, small = true, returnsToStart = true, scrimAlpha = { grow.value }, onPulled = { pulled = it }, onDismiss = close) {
            PhotoViewer(open, { grow.value }, { pulled }, close)
        }
    }
}

@Composable
private fun PhotoViewer(open: StartOverlay.Photo, grow: () -> Float, pulled: () -> Float, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pages = rememberPagerState(open.files.indexOf(open.name).coerceAtLeast(0)) { open.files.size }
    val zoom = remember { PhotoZoom() }
    val isGrown by remember { derivedStateOf { grow() == 1f } }
    val loaded = remember { mutableStateMapOf<String, ImageBitmap>() }
    LaunchedEffect(pages.settledPage) {
        zoom.reset()
        open.turn.show(open.files[pages.settledPage])
    }
    // Najpierw to samo zdjęcie co w ramce, więc widać je od razu, a potem dokładniejsze.
    LaunchedEffect(pages.currentPage) {
        val name = open.files[pages.currentPage]
        for (near in listOf(name, open.files.getOrNull(pages.currentPage + 1), open.files.getOrNull(pages.currentPage - 1))) {
            if (near != null && near !in loaded) PhotoWidgetHub.loadPhoto(context, near)?.let { loaded[near] = it }
        }
        PhotoWidgetHub.loadLarge(context, name)?.let { loaded[name] = it }
        // Duże zdjęcia zajmują sporo pamięci, więc zostaje tylko to na ekranie i jego sąsiedzi.
        loaded.keys.retainAll { open.files.indexOf(it) in pages.currentPage - 1..pages.currentPage + 1 }
    }
    Box(
        Modifier
            .fillMaxSize()
            // Czerń sięga poza okno, bo razem z nim zjeżdża za palcem.
            .drawBehind {
                val left = 1f - (pulled() / size.height * 1.6f).coerceIn(0f, 0.7f)
                drawRect(Color.Black, Offset(0f, -size.height), Size(size.width, size.height * 3f), alpha = 0.92f * grow().coerceIn(0f, 1f) * left)
            }
    ) {
        if (isGrown) HorizontalPager(state = pages, userScrollEnabled = !zoom.isZoomed, pageSpacing = 18.dp, modifier = Modifier.fillMaxSize()) { page ->
            val photo = loaded[open.files[page]] ?: return@HorizontalPager
            PhotoPage(photo, zoom.takeIf { page == pages.currentPage }, scope)
        } else loaded[open.files[pages.currentPage]]?.let { GrowingPhoto(it, open.from, zoom, grow) }

        val fade = Modifier.graphicsLayer { alpha = ((grow() - 0.6f) / 0.4f).coerceIn(0f, 1f) }
        val spoken = str(R.string.tour_close)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(14.dp)
                .then(fade)
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f))
                .clickable(role = Role.Button, onClick = onClose)
                .semantics { contentDescription = spoken }
        ) { LiquidIcon(LiquidIconKind.CLOSE, size = 17.dp, tint = Color.White, strokeWidthDp = 2.dp) }
        if (open.files.size > 1) Text(
            text = "${pages.currentPage + 1}/${open.files.size}",
            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(18.dp)
                .then(fade)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.46f))
                .padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun PhotoPage(photo: ImageBitmap, zoom: PhotoZoom?, scope: CoroutineScope) {
    val spoken = str(R.string.photo_in_the_widget)
    Image(
        bitmap = photo,
        contentDescription = spoken,
        contentScale = ContentScale.Fit,
        filterQuality = FilterQuality.High,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (zoom == null) Modifier else Modifier
                    .pointerInput(zoom, photo) {
                        val room = size.toSize()
                        zoom.measured(photoRect(Size(photo.width.toFloat(), photo.height.toFloat()), Rect(Offset.Zero, room), covers = false).size, room)
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                // Jednym palcem przewija się zdjęcia i zamyka okno, dopóki nic nie jest powiększone.
                                if (event.changes.count { it.pressed } > 1 || zoom.isZoomed) {
                                    zoom.by(event.calculateZoom(), event.calculatePan(), event.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: Offset(room.width / 2f, room.height / 2f))
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                    .pointerInput(zoom) { detectTapGestures(onDoubleTap = { at -> scope.launch { zoom.toggle(at) } }) }
            )
            .graphicsLayer {
                if (zoom == null) return@graphicsLayer
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.move.x
                translationY = zoom.move.y
            }
    )
}

/** Droga między ramką a całym ekranem. Zdjęcie rośnie i odsłania boki, które ramka przycinała. */
@Composable
private fun GrowingPhoto(photo: ImageBitmap, from: Rect?, zoom: PhotoZoom, grow: () -> Float) {
    val window = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val p = grow().coerceIn(0f, 1f)
        val screen = Rect(Offset.Zero, size)
        val whole = Size(photo.width.toFloat(), photo.height.toFloat())
        val frame = from ?: Rect(size.width * 0.1f, size.height * 0.1f, size.width * 0.9f, size.height * 0.9f)
        val end = zoom.rect(photoRect(whole, screen, covers = false))
        val at = lerp(photoRect(whole, frame, covers = true), end, p)
        window.rewind()
        window.addRoundRect(RoundRect(lerp(frame, end.intersect(screen), p), CornerRadius(widgetCorner() * (1f - p))))
        clipPath(window) {
            drawImage(
                photo,
                dstOffset = IntOffset(at.left.roundToInt(), at.top.roundToInt()),
                dstSize = IntSize(at.width.roundToInt().coerceAtLeast(1), at.height.roundToInt().coerceAtLeast(1)),
                alpha = if (from == null) p else 1f, filterQuality = FilterQuality.Medium
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.widgetCorner(): Float = widgetCornerRadius(WidgetType.PHOTO_WIDE).toPx()
