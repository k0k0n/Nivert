package app.nivert.launcher

import android.graphics.Matrix
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

// Szkło, rozmycie, przyciemnienie i pochylenie pulpitu.

private const val OVERLAY_BLUR_ANIM_MS = 200
private val HOME_CONTENT_BLUR_MAX = 18.dp
private const val OVERLAY_SCRIM_MAX_ALPHA = 0.38f
private const val GLASS_SCRIM_MAX_ALPHA = 0.26f

/** „Paleta” przyciemnia pulpit pod oknami bez rozmycia, w motywie „Klasyczny” to opcja. */
internal val WallpaperGlassPalette.blursBehindWindows: Boolean get() = tonal == null && classic?.blurBehind != false

/** Wszystko, od czego zależy wygląd pulpitu jako całości: kolory, zdjęcie pod szkłem, rozmycie, cofnięcie i pochylenie. */
internal class StartScenery(
    val palette: WallpaperGlassPalette,
    val photoTone: PhotoTone?,
    /** Trwa oszczędzanie baterii, a użytkownik chce wtedy lżejszego wyglądu. */
    val isLight: Boolean,
    /** Działa soczewka szkła, a nie sama przezroczystość. */
    val lens: Boolean,
    val tilt: State<TiltState>,
    val rims: WallpaperRims,
    val panes: WindowPanes,
    val rimPen: RimPen?,
    // Rozmyta kopia zdjęcia jest pod oknami pełnymi tekstu, a ostra pod widżetami, dockiem i kartami.
    val softPen: RimPen?,
    val clearPen: RimPen?,
    /** Czytane dopiero przy rysowaniu, bo zmieniają się w każdej klatce ruchu. */
    val blur: State<Float>,
    val islandBlur: State<Float>,
    val depthScale: State<Float>,
    val rimEditing: State<Float>,
    val underCard: State<Float>,
    val depth: DepthMotion,
    val veil: SceneryVeil,
    /** Postać z tapety w szkle kart: ostra i w kolorach kart. */
    val frontPens: Pair<RimPen, RimPen>?
)

@Composable
internal fun StartStage.rememberStartScenery(): StartScenery {
    val powerSaving by rememberPowerSaveMode()
    val isLight = settings.isLight(powerSaving)
    val tiltState = rememberDepthTiltState(
        enabled = (settings.depth3DMode != Depth3DMode.OFF || settings.wallpaperDepth != WallpaperDepth.STILL) && !isLight && !isEditMode && !isTodayEditMode && !anyOverlayOpen,
        // Przy rozwiniętej wyspie efekt 3D stoi: pulpit jest rozmyty, a każdy ruch telefonu liczyłby go od nowa.
        isPausedProvider = { pagerState.isScrollInProgress || islandExpanded.value },
        isRestingProvider = { screenRest.resting }
    )
    val systemPalette = rememberWallpaperGlassPalette(
        adaptiveEnabled = settings.adaptiveWallpaperTint,
        // Zawsze czytamy kolory tapety: jasność tapety steruje czytelnością szkła i paska stanu.
        readWallpaperColors = true
    )
    val homeLens = settings.wantsLens(powerSaving) && lensWorks
    // Szkło załamuje kopię tapety wybranej w Nivert.
    val wantsWallpaperLens = homeLens && settings.wallpaperLensEnabled
    val wallpaperPhoto by WallpaperCopy.photo.collectAsStateWithLifecycle()
    val photoChecked by WallpaperCopy.checked.collectAsStateWithLifecycle()
    val photoSaved = remember { WallpaperCopy.loadTone(context); WallpaperCopy.saved(context) }
    val ownPhoto = wantsWallpaperLens && if (photoChecked) wallpaperPhoto != null else photoSaved
    val measuredTone by WallpaperCopy.tone.collectAsStateWithLifecycle()
    // Własne zdjęcie mierzymy sami. System potrafił dalej podawać jasność poprzedniej tapety i podpisy były czarne na czarnym.
    val photoTone = measuredTone.takeIf { ownPhoto }
    val wallpaperPalette = remember(systemPalette, photoTone) {
        if (photoTone == null) systemPalette else systemPalette.copy(isLightWallpaper = photoTone.lightBody)
    }
    val glassPalette = rememberThemedPalette(wallpaperPalette, settings, ownPhoto)

    // Jedna wartość 0..1 steruje naraz płynnym przyciemnieniem tapety i rozmyciem GPU ikon/widżetów
    // (zero rozmycia okna w WindowManagerService). Przeciąganie nakładki w dół
    // (SwipeDownToDismissContainer) zmniejsza oba efekty razem z palcem w 120 FPS.
    val overlayBlurAnim = animateFloatAsState(
        targetValue = if (nonSearchOverlayOpen) 1f else 0f,
        animationSpec = tween(durationMillis = OVERLAY_BLUR_ANIM_MS),
        label = "overlayBlur"
    )
    // Numer tapety sprawdzamy po każdym powrocie i zmianie jej kolorów.
    val lensOwner = LocalLifecycleOwner.current
    LaunchedEffect(wantsWallpaperLens, systemPalette, lensOwner) {
        lensOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) { WallpaperCopy.refresh(context, wantsWallpaperLens) }
    }
    val depthMode = if (isLight || !motionAllowed()) WallpaperDepth.STILL else settings.wallpaperDepth
    LaunchedEffect(depthMode, systemPalette, lensOwner) {
        lensOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) { DepthWallpaper.load(context, depthMode) }
    }
    LaunchedEffect(settings.wallpaperDepth) { DepthWallpaper.choose(context, settings.wallpaperDepth) }
    val depthStatus by DepthWallpaper.status.collectAsStateWithLifecycle()
    val depthPhoto = (depthStatus as? DepthWallpaper.Status.Ready)?.photo.takeIf { depthMode != WallpaperDepth.STILL }
    // Pod szkłem kart musi być to samo tło co obok nich, czyli już bez postaci.
    val glassPhoto = if (depthPhoto?.front != null) depthPhoto.smallBack else wallpaperPhoto
    val rimPen = remember(glassPhoto, wallpaperPhoto, wantsWallpaperLens) { if (wantsWallpaperLens && wallpaperPhoto != null) rimPenOf(glassPhoto) else null }
    val homeMotion = settings.homeMotion.playable(isLight)
    SideEffect { if (homeEntrance.motion != homeMotion) homeEntrance.motion = homeMotion }
    val wallpaperRims = remember { WallpaperRims() }
    val blurAmountState = remember {
        derivedStateOf { maxOf(overlayBlurAnim.value, searchPull.progress) * (1f - overlayMotion.homeRelease) }
    }
    // Karta wyspy w Płynnym szkle jest przezroczysta: bez rozmycia mieszałaby się z napisami widżetów.
    val islandIsGlass = glassPalette.lightGlass != null || homeLens
    val islandBlurAnim = remember { Animatable(0f) }
    LaunchedEffect(islandIsGlass) {
        // W tempie karty, żeby pulpit rozmywał się razem z nią, a nie przed nią.
        snapshotFlow { islandExpanded.value && islandIsGlass }.collectLatest { open ->
            islandBlurAnim.animateTo(if (open) 1f else 0f, tween(if (open) ISLAND_OPEN_MS else ISLAND_CLOSE_MS))
        }
    }
    val windowPanes = remember { WindowPanes() }
    // Rozmyta kopia jest pod oknami pełnymi tekstu, a ostra pod widżetami, dockiem i kartami.
    var softPen by remember { mutableStateOf<RimPen?>(null) }
    var clearPen by remember { mutableStateOf<RimPen?>(null) }
    val softForLight = glassPalette.lightGlass != null
    LaunchedEffect(wallpaperPhoto, wantsWallpaperLens, softForLight) {
        val photo = wallpaperPhoto?.takeIf { wantsWallpaperLens }
        softPen = if (photo == null) null else withContext(Dispatchers.Default) { rimPenOf(softPhoto(photo, softForLight)) }
    }
    val cardTone = GlassTone.photo(settings, softForLight, glassPalette.isLightWallpaper)
    var frontPens by remember { mutableStateOf<Pair<RimPen, RimPen>?>(null) }
    LaunchedEffect(depthPhoto, wantsWallpaperLens, softForLight, cardTone) {
        val subject = depthPhoto?.smallFront?.takeIf { wantsWallpaperLens }
        frontPens = if (subject == null) null else withContext(Dispatchers.Default) {
            val sharp = rimPenOf(subject)
            val toned = rimPenOf(clearPhoto(subject, softForLight, cardTone))
            if (sharp != null && toned != null) sharp to toned else null
        }
    }
    LaunchedEffect(glassPhoto, wallpaperPhoto, wantsWallpaperLens, softForLight, cardTone) {
        val photo = glassPhoto?.takeIf { wantsWallpaperLens && wallpaperPhoto != null }
        clearPen = if (photo == null) null else withContext(Dispatchers.Default) { rimPenOf(clearPhoto(photo, softForLight, cardTone)) }
    }
    // Ostra jak pod kartami, ale w kolorach okna. Pełna jasność robiła z brzegu kart w Ustawieniach jasną ramkę.
    var windowEdgePen by remember { mutableStateOf<RimPen?>(null) }
    LaunchedEffect(wallpaperPhoto, wantsWallpaperLens, softForLight) {
        val photo = wallpaperPhoto?.takeIf { wantsWallpaperLens }
        windowEdgePen = if (photo == null) null else withContext(Dispatchers.Default) { rimPenOf(clearPhoto(photo, softForLight, 1f)) }
    }
    // Czytane tutaj, a nie w SideEffect: odczytu stamtąd Compose nie śledzi, więc zdjęcie gotowe chwilę po starcie
    // zostawiałoby na kartach mleczne warstwy aż do następnego złożenia pulpitu.
    val windowsOverPhoto = softPen != null
    val cardsOverPhoto = clearPen != null && !isTodayEditMode
    SideEffect {
        windowPanes.hasPhoto = windowsOverPhoto
        wallpaperRims.clear = cardsOverPhoto
        wallpaperRims.pagePen = clearPen
        wallpaperRims.windowPen = windowEdgePen
        ActiveTheme.glassOverPhoto = wallpaperRims.clear
    }
    val homeDepthScaleState = animateFloatAsState(
        // Ustawienia to karta: pulpit pod nią cofa się mocniej niż pod innymi nakładkami.
        targetValue = when {
            showSettings -> 0.92f
            nonSearchOverlayOpen -> 0.965f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "homeDepthScale"
    )
    LaunchedEffect(anyOverlayOpen) {
        // Dopiero gdy rozmycie i skala zejdą do zera, inaczej pulpit mignąłby na końcu zamykania.
        if (!anyOverlayOpen) {
            snapshotFlow { overlayBlurAnim.value <= 0f && homeDepthScaleState.value > 0.999f && searchPull.progress <= 0f }.first { it }
            overlayMotion.homeRelease = 0f
        }
    }
    val rimEditing = animateFloatAsState(
        // Na pulpicie szkło jedzie za palcem, ale na liście Dzisiaj karty w edycji kołyszą się i mijają nagłówek.
        targetValue = if (isTodayEditMode) 1f else 0f,
        animationSpec = tween(220),
        label = "rimEditing"
    )
    // Otwarta karta widżetu jest przezroczysta i niemal pełna, więc rozmyte widżety i dock świeciłyby plamami wokół niej.
    // Pulpit znika w jej tempie i wraca, zanim karta schowa się w swój widżet.
    val cardOpen = overlays.get(StartOverlay.Card::class) != null
    val underCard = animateFloatAsState(
        targetValue = if (cardOpen) 1f else 0f,
        animationSpec = tween(if (cardOpen) CARD_GROW_MS else CARD_SHRINK_MS),
        label = "underCard"
    )
    val depth = remember(tiltState) {
        DepthMotion(tiltState) { homeEntrance.alpha * (1f - maxOf(blurAmountState.value, islandBlurAnim.value)) }
    }
    val isClear = clearPen != null
    val veil = remember(glassPalette, isClear, ActiveTheme.isFlat) {
        SceneryVeil(glassPalette, isClear, dim = { blurAmountState.value }, aside = {
            val at = pagerState.currentPage + pagerState.currentPageOffsetFraction
            if (at < 1f) (1f - at).coerceIn(0f, 1f) else (at - homePageCount).coerceIn(0f, 1f)
        })
    }
    val plainSubject: DrawScope.(Float) -> Unit = remember(depth) { val pen = Matrix(); { alpha -> plainSubject(depth, pen, alpha) } }
    SideEffect {
        if (depth.photo !== depthPhoto) depth.photo = depthPhoto
        if (depth.veil !== veil) depth.veil = veil
        wallpaperRims.plainSubject = plainSubject
    }
    return StartScenery(
        palette = glassPalette,
        photoTone = photoTone,
        isLight = isLight,
        lens = homeLens,
        tilt = tiltState,
        rims = wallpaperRims,
        panes = windowPanes,
        rimPen = rimPen,
        softPen = softPen,
        clearPen = clearPen,
        blur = blurAmountState,
        islandBlur = islandBlurAnim.asState(),
        depthScale = homeDepthScaleState,
        rimEditing = rimEditing,
        underCard = underCard,
        depth = depth,
        veil = veil,
        frontPens = frontPens
    )
}

/** Ile widać pulpitu pod kartą pogody. Ściągana palcem oddaje go razem z ruchem. */
internal fun homeShown(stage: StartStage, scenery: StartScenery): Float =
    1f - scenery.underCard.value * (1f - stage.overlayMotion.homeRelease)

/** Szkła nad pulpitem. Czytane przy rysowaniu: ich miejsce i siła zmieniają się w każdej klatce otwierania. */
private fun Density.homeGlasses(stage: StartStage, scenery: StartScenery): List<HomeGlass> {
    stage.overlayMotion.glassShift
    return if (!scenery.lens) emptyList() else scenery.panes.glasses(
        SearchFlowRules.fadeAlpha(scenery.blur.value), stage.searchFlow.glass(this), null
    )
}

/** Tło pod całym pulpitem: zdjęcie w brzegach szkła, przyciemnienie pod oknami i zasłona stron bocznych. */
internal fun Modifier.sceneryBackdrop(stage: StartStage, scenery: StartScenery): Modifier = with(stage) {
    this@sceneryBackdrop
        .depthWallpaper(scenery.depth, { listOf(scenery.rimPen, scenery.clearPen) }, { scenery.frontPens })
        // Przed przyciemnieniem stron Dzisiaj i Biblioteka, żeby ściemniało kopię tak samo jak tapetę.
        .wallpaperRims(
            scenery.rims, scenery.rimPen, scenery.clearPen,
            front = { scenery.frontPens },
            body = { (1f - scenery.rimEditing.value) * homeEntrance.alpha * homeShown(stage, scenery) }
        ) {
            // Karty jadą ze stronami, a przy efekcie 3D lekko za żyroskopem, więc brzeg musi jechać z nimi.
            pagerState.currentPageOffsetFraction
            accordion.at(0f)
            if (settings.depth3DMode != Depth3DMode.OFF) scenery.tilt.value
            if (scenery.depth.photo != null) scenery.tilt.value
            WallpaperFit.strength(
                homeScale = scenery.depthScale.value,
                blur = maxOf(scenery.blur.value, scenery.islandBlur.value),
                editing = scenery.rimEditing.value
            )
        }
        .drawBehind {
            scenery.veil.draw(this)
            if (scenery.softPen != null) windowPhotos(scenery.softPen, homeGlasses(stage, scenery))
        }
}

/** Przyciemnienie tapety pod oknami i zasłona stron bocznych. Tak samo gaśnie postać z tapety, która stoi przed zegarem. */
internal class SceneryVeil(palette: WallpaperGlassPalette, isClear: Boolean, private val dim: () -> Float, private val aside: () -> Float) {
    private val overlay = if (palette.lightGlass?.hasLightScrim == true) LightGlassTokens.Scrim.copy(alpha = 0.6f) else Color.Black
    // Ciemne Szkło ma przepuszczać tapetę, więc pulpit gaśnie pod nim słabiej.
    private val most = if (ActiveTheme.isFlat || palette.lightGlass != null) OVERLAY_SCRIM_MAX_ALPHA else GLASS_SCRIM_MAX_ALPHA
    private val side: Brush = run {
        val lightSide = palette.tonal?.takeIf { it.isLight }?.surface
            ?: palette.classic?.takeIf { it.isLight }?.page
            ?: palette.lightGlass?.let { LightGlassTokens.Sheet }
        if (lightSide != null) Brush.verticalGradient(
            colors = if (palette.lightGlass != null) LightGlassTokens.sidePage(isClear)
            else listOf(0.86f, 0.80f, 0.88f).map { lightSide.copy(alpha = it) }
        ) else {
            val base = if (palette.adaptiveEnabled) lerp(Color(0xFF060910), palette.primaryTint, 0.14f) else Color(0xFF060910)
            Brush.verticalGradient(0.00f to base.copy(alpha = 0.44f), 0.45f to base.copy(alpha = 0.30f), 1.00f to base.copy(alpha = 0.48f))
        }
    }

    val isDrawn: Boolean get() = dim() > 0.01f || aside() > 0.005f

    fun draw(scope: DrawScope, screen: Size = scope.size, blend: BlendMode = BlendMode.SrcOver) = with(scope) {
        if (dim() > 0.01f) drawRect(overlay, size = screen, alpha = most * dim(), blendMode = blend)
        if (aside() > 0.005f) drawRect(side, size = screen, alpha = aside(), blendMode = blend)
    }
}

/** Pulpit cofa się i rozmywa pod oknami, a w szkle okien załamuje się jego obraz. */
internal fun Modifier.sceneryDepth(stage: StartStage, scenery: StartScenery): Modifier = with(stage) {
    this@sceneryDepth
        .graphicsLayer {
            // Przeciąganie nakładki w dół oddaje pulpitowi skalę razem z palcem (jak rozmycie).
            val depth = maxOf(1f - scenery.depthScale.value, 0.035f * searchPull.progress)
            val depthScale = 1f - depth * (1f - overlayMotion.homeRelease)
            scaleX = depthScale
            scaleY = scaleX
            alpha = homeEntrance.alpha * homeShown(stage, scenery)
            val blurPx = HOME_CONTENT_BLUR_MAX.toPx() * maxOf(scenery.blur.value, scenery.islandBlur.value)
            renderEffect = homeEffect(if (scenery.palette.blursBehindWindows) blurPx else 0f, scaleX, homeGlasses(stage, scenery))
        }
}
