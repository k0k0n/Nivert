package app.nivert.launcher

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

// Przewodnik ma własne, stałe kolory: stoi na ciemnym tle w każdym motywie, także wtedy, gdy motyw dopiero się wybiera.
private val Ink = Color.White
private val Muted = Color(0xFFCDD6EE)
private val Cyan = Color(0xFF8BE9FF)
private val Night = Color(0xFF0B1020)
private val CardFill = Color.White.copy(alpha = 0.10f)
private val CardEdge = Color.White.copy(alpha = 0.20f)

private const val KEYBOARD_PACKAGE = "app.nivert.keyboard"
private const val SITE = "https://nivert.app/"

@Composable
internal fun StartStage.GuideWindow() {
    val isOpen = overlays.isOpen(StartOverlay.Guide::class)
    AnimatedVisibility(
        visible = isOpen,
        enter = fadeIn(tween(360)),
        exit = fadeOut(tween(320)) + scaleOut(tween(320), targetScale = 1.05f)
    ) {
        GuideScreen()
    }
}

@Composable
private fun StartStage.GuideScreen() {
    val running by Guide.step.collectAsState()
    // Podczas znikania kroku już nie ma, a ostatni ekran musi jeszcze stać.
    var last by remember { mutableStateOf(running ?: GuideStep.WELCOME) }
    running?.let { last = it }
    val step = last

    val glassPhoto = settings.wantsLens(powerSaving = false) && lensWorks
    val go: (GuideStep) -> Unit = { Guide.go(context, it) }
    val forward: () -> Unit = { GuideRules.next(step, glassPhoto)?.let(go) ?: Guide.done(context) }
    val back: () -> Unit = { GuideRules.previous(step, glassPhoto)?.let(go) }
    // Wstecz cofa o krok. Na powitaniu nic nie robi, żeby jeden przypadkowy gest nie zgubił przewodnika.
    BackHandler(enabled = running != null) { back() }

    // Zgody i ustawienia zmieniają się poza launcherem, więc po powrocie sprawdzamy je od nowa.
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        visit++
        onPauseOrDispose {}
    }

    val powerSaving by rememberPowerSaveMode()
    Box(
        Modifier
            .fillMaxSize()
            // Stuknięcia nie przechodzą na pulpit pod spodem.
            .silentClick {}
            .guideSky(moving = !powerSaving)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 22.dp)
                .padding(top = 8.dp, bottom = 10.dp)
        ) {
            GuideProgress(GuideRules.number(step, glassPhoto), onSkip = { go(GuideStep.DONE) })
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val ahead = targetState.ordinal > initialState.ordinal
                    (slideInHorizontally(tween(380, easing = FastOutSlowInEasing)) { if (ahead) it / 5 else -it / 5 } + fadeIn(tween(300, delayMillis = 60))) togetherWith
                        (slideOutHorizontally(tween(240)) { if (ahead) -it / 6 else it / 6 } + fadeOut(tween(150)))
                },
                label = "guide",
                modifier = Modifier.weight(1f)
            ) { shown ->
                val canGoBack = GuideRules.previous(shown, glassPhoto) != null
                val onBack = if (canGoBack) back else null
                when (shown) {
                    GuideStep.WELCOME -> WelcomeStep(forward, onSkip = { go(GuideStep.DONE) })
                    GuideStep.HOME -> HomeStep(visit, forward, onBack)
                    GuideStep.THEME -> ThemeStep(forward, onBack)
                    GuideStep.PHOTO -> PhotoStep(forward, onBack)
                    GuideStep.WEATHER -> WeatherStep(forward, onBack)
                    GuideStep.ACCESS -> AccessStep(visit, forward, onBack)
                    GuideStep.GESTURES -> GesturesStep(forward, onBack)
                    GuideStep.WIDGETS -> WidgetsStep(powerSaving, forward, onBack)
                    GuideStep.DONE -> DoneStep(visit, onBack)
                }
            }
        }
    }
}

/** Nocne niebo z dwiema powoli krążącymi plamami światła w kolorach logo. */
@Composable
private fun Modifier.guideSky(moving: Boolean): Modifier {
    val phase = if (moving) {
        val turn = rememberInfiniteTransition(label = "sky")
        turn.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(16_000, easing = LinearEasing)), label = "sky")
    } else {
        remember { mutableFloatStateOf(0.8f) }
    }
    return drawBehind {
        drawRect(Brush.verticalGradient(listOf(Color(0xF5101736), Color(0xFA070A16))))
        val at = phase.value
        fun glow(color: Color, x: Float, y: Float, radius: Float) {
            val center = Offset(size.width * x, size.height * y)
            drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, radius), radius, center)
        }
        glow(Color(0x552E7BFF), 0.22f + 0.16f * cos(at), 0.16f + 0.06f * sin(at), size.width * 0.85f)
        glow(Color(0x4A7A4DFF), 0.80f + 0.14f * sin(at), 0.72f + 0.08f * cos(at), size.width * 0.95f)
    }
}

@Composable
private fun GuideProgress(number: Pair<Int, Int>?, onSkip: () -> Unit) {
    Column(Modifier.fillMaxWidth().height(58.dp)) {
        if (number == null) return@Column
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(str(R.string.guide_step_of, number.first, number.second), color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            GuideLink(str(R.string.guide_skip), Ink, onSkip)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            repeat(number.second) { index ->
                val fill by animateFloatAsState(if (index < number.first) 1f else 0f, tween(460, easing = FastOutSlowInEasing), label = "progress")
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(Ink))
                }
            }
        }
    }
}

/** Jeden ekran: przewijana treść, a pod nią zawsze w tym samym miejscu przyciski. */
@Composable
private fun GuidePage(
    title: String,
    lead: String,
    primary: String,
    onPrimary: () -> Unit,
    primaryEnabled: Boolean = true,
    onBack: (() -> Unit)? = null,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    head: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)
        ) {
            head?.invoke()
            Column(Modifier.rise(0), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = Ink, fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                Text(lead, color = Muted, fontSize = 15.sp, lineHeight = 23.sp)
            }
            content()
        }
        GuideButton(primary, primaryEnabled, onPrimary)
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) GuideLink(str(R.string.guide_back), Muted, onBack)
            Spacer(Modifier.weight(1f))
            if (secondary != null) GuideLink(secondary, Muted, onSecondary)
        }
    }
}

@Composable
private fun GuideButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "press")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) Ink else Color.White.copy(alpha = 0.5f))
            .clickable(interaction, indication = null, enabled = enabled, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(label, color = Night, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GuideLink(label: String, color: Color, onClick: () -> Unit) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 6.dp)) {
        Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Kolejne karty wypływają od dołu jedna po drugiej. */
@Composable
private fun Modifier.rise(order: Int): Modifier {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(80L + order * 65L)
        shown.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 320f))
    }
    return graphicsLayer {
        alpha = shown.value.coerceIn(0f, 1f)
        translationY = (1f - shown.value) * 26.dp.toPx()
    }
}

private fun Modifier.guideCard(selected: Boolean = false): Modifier {
    val shape = RoundedCornerShape(22.dp)
    return clip(shape).background(CardFill).border(if (selected) 1.5.dp else 1.dp, if (selected) Cyan else CardEdge, shape)
}

@Composable
private fun GuideRow(
    order: Int,
    icon: LiquidIconKind,
    title: String,
    text: String,
    iconModifier: Modifier = Modifier,
    selected: Boolean = false,
    end: (@Composable () -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.rise(order).fillMaxWidth().guideCard(selected).padding(horizontal = 14.dp, vertical = 12.dp).heightIn(min = 40.dp)
    ) {
        LiquidIcon(icon, iconModifier, size = 22.dp, tint = Ink)
        Column(Modifier.weight(1f)) {
            Text(title, color = Ink, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
        end?.invoke()
    }
}

@Composable
private fun GuidePill(label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.clip(CircleShape).background(Ink).clickable(onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 14.dp)
    ) {
        Text(label, color = Night, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Zgoda dana: ptaszek wskakuje w miejsce przycisku. */
@Composable
private fun GuideTick(description: String) {
    val pop = remember { Animatable(0.3f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f)) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(36.dp)
            .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .clip(CircleShape)
            .background(Cyan.copy(alpha = 0.22f))
            .semantics { contentDescription = description }
    ) {
        LiquidIcon(LiquidIconKind.CHECK, size = 18.dp, tint = Cyan, strokeWidthDp = 2.4.dp)
    }
}

@Composable
private fun GuideNote(order: Int, text: String) {
    Row(Modifier.rise(order), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LiquidIcon(LiquidIconKind.INFO, size = 18.dp, tint = Color(0xFF9FC3FF))
        Text(text, color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
    }
}

/** Ikona aplikacji, która wskakuje na ekran i potem lekko się unosi. */
@Composable
private fun GuideLogo(name: String?) {
    val pop = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 260f)) }
    val float by rememberInfiniteTransition(label = "logo").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2_600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "float"
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                    translationY = -float * 4.dp.toPx()
                }
                .size(68.dp)
                .clip(RoundedCornerShape(17.dp))
        ) {
            listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground).forEach { layer ->
                Image(painterResource(layer), contentDescription = null, modifier = Modifier.requiredSize(102.dp))
            }
        }
        if (name != null) Text(name, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun WelcomeStep(onStart: () -> Unit, onSkip: () -> Unit) {
    GuidePage(
        title = str(R.string.guide_welcome_title),
        lead = str(R.string.guide_welcome_lead),
        primary = str(R.string.guide_start),
        onPrimary = onStart,
        secondary = str(R.string.guide_skip_all),
        onSecondary = onSkip,
        head = { GuideLogo("Nivert") }
    ) {
        GuideRow(1, LiquidIconKind.CHECK, str(R.string.guide_nothing_lost), str(R.string.guide_nothing_lost_text))
        GuideRow(2, LiquidIconKind.HOME, str(R.string.guide_go_back_anytime), str(R.string.guide_go_back_anytime_text))
        GuideRow(3, LiquidIconKind.LOCK, str(R.string.guide_no_account), str(R.string.guide_no_account_text))
    }
}

@Composable
private fun StartStage.HomeStep(visit: Int, onNext: () -> Unit, onBack: (() -> Unit)?) {
    val isDefault = remember(visit) { isDefaultHome(context) }
    val current = remember(visit) { defaultHomeName(context) }
    GuidePage(
        title = str(R.string.guide_home_title),
        lead = str(R.string.guide_home_lead),
        primary = str(if (isDefault) R.string.guide_next else R.string.guide_home_set),
        onPrimary = { if (isDefault) onNext() else openSafely(context, Intent(Settings.ACTION_HOME_SETTINGS)) },
        onBack = onBack,
        secondary = if (isDefault) null else str(R.string.not_now),
        onSecondary = onNext
    ) {
        val now = when {
            isDefault -> str(R.string.guide_home_now, "Nivert")
            current != null -> str(R.string.guide_home_now, current)
            else -> str(R.string.guide_home_asks)
        }
        GuideRow(1, LiquidIconKind.HOME, str(R.string.guide_home_card), now, selected = isDefault, end = if (isDefault) ({ GuideTick(str(R.string.guide_turned_on)) }) else null)
        GuideRow(2, LiquidIconKind.INFO, str(R.string.guide_home_back), str(R.string.guide_home_back_text))
    }
}

@Composable
private fun StartStage.ThemeStep(onNext: () -> Unit, onBack: (() -> Unit)?) {
    val tonal = LocalGlassPalette.current.tonal ?: PaletteTokens.Baseline
    GuidePage(
        title = str(R.string.guide_theme_title),
        lead = str(R.string.guide_theme_lead),
        primary = str(R.string.guide_next),
        onPrimary = onNext,
        onBack = onBack
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.rise(1).fillMaxWidth().guideCard().padding(8.dp)) {
            ThemeStyle.entries.forEach { style ->
                ThemePreviewCard(
                    style = style,
                    tonalColors = tonal,
                    light = false,
                    selected = settings.themeStyle == style,
                    onClick = {
                        if (settings.themeStyle != style) launcherViewModel.updateSettings { it.copy(themeStyle = style) }
                    },
                    modifier = Modifier.weight(1f),
                    ink = Ink,
                    accent = Cyan
                )
            }
        }
        val about = when (settings.themeStyle) {
            ThemeStyle.GLASS -> R.string.guide_theme_glass
            ThemeStyle.PALETTE -> R.string.guide_theme_palette
            ThemeStyle.CLASSIC -> R.string.guide_theme_classic
        }
        GuideNote(2, str(about))
    }
}

@Composable
private fun StartStage.PhotoStep(onNext: () -> Unit, onBack: (() -> Unit)?) {
    val isOn = settings.wallpaperLensEnabled
    val isSetting by launcherViewModel.isSettingWallpaper
    val canSet = remember { WallpaperCopy.canSet(context) }
    val choose = { launchers.wallpaper.launch("image/*") }
    GuidePage(
        title = str(R.string.guide_photo_title),
        lead = str(R.string.guide_photo_lead),
        primary = str(
            when {
                isSetting -> R.string.setting_wallpaper
                isOn || !canSet -> R.string.guide_next
                else -> R.string.choose_photo
            }
        ),
        primaryEnabled = !isSetting,
        onPrimary = { if (isOn || !canSet) onNext() else choose() },
        onBack = onBack,
        secondary = when {
            !canSet -> null
            isOn -> str(R.string.guide_change_photo)
            else -> str(R.string.not_now)
        },
        onSecondary = { if (isOn) choose() else onNext() }
    ) {
        Box(Modifier.rise(1)) { GlassShow() }
        if (isOn) GuideRow(2, LiquidIconKind.CHECK, str(R.string.guide_photo_on), str(R.string.guide_photo_on_text), selected = true)
        else GuideNote(2, str(R.string.guide_photo_note))
    }
}

@Composable
private fun StartStage.WeatherStep(onNext: () -> Unit, onBack: (() -> Unit)?) {
    var city by remember { mutableStateOf("") }
    val search = {
        if (city.isNotBlank()) setWeatherCity(city.trim())
        city = ""
    }
    GuidePage(
        title = str(R.string.guide_weather_title),
        lead = str(R.string.guide_weather_lead),
        primary = str(R.string.guide_next),
        onPrimary = onNext,
        onBack = onBack
    ) {
        GuideRow(1, LiquidIconKind.PIN, str(R.string.guide_weather_gps), str(R.string.guide_weather_now, cityTitle(settings.weatherCity))) {
            GuidePill(str(R.string.guide_weather_detect)) { launchers.location.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
        }
        Column(Modifier.rise(2).fillMaxWidth().guideCard().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(str(R.string.guide_weather_type), color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val hint = str(R.string.guide_weather_hint)
                BasicTextField(
                    value = city,
                    onValueChange = { city = it.take(60) },
                    singleLine = true,
                    textStyle = TextStyle(Ink, 15.sp),
                    cursorBrush = SolidColor(Cyan),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.weight(1f),
                    decorationBox = { field ->
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.32f)).border(1.dp, CardEdge, RoundedCornerShape(14.dp)).heightIn(min = 46.dp).padding(horizontal = 14.dp)
                        ) {
                            if (city.isEmpty()) Text(hint, color = Muted.copy(alpha = 0.7f), fontSize = 15.sp)
                            field()
                        }
                    }
                )
                GuidePill(str(R.string.guide_weather_set)) { search() }
            }
        }
        GuideNote(3, str(R.string.guide_weather_note))
    }
}

@Composable
private fun StartStage.AccessStep(visit: Int, onNext: () -> Unit, onBack: (() -> Unit)?) {
    val notifications = rememberNotificationAccess()
    val calendar = remember(visit, hasCalendarAccess) { hasCalendarAccess || CalendarHub.hasPermission(context) }
    val contacts = remember(visit, hasContactsAccess) { hasContactsAccess || ContactsRepository.hasPermission(context) }
    val steps = remember(visit) { StepCounterHub.hasPermission(context) }
    val usage = remember(visit) { ScreenTimeHub.hasUsageAccess(context) }
    GuidePage(
        title = str(R.string.guide_access_title),
        lead = str(R.string.guide_access_lead),
        primary = str(R.string.guide_next),
        onPrimary = onNext,
        onBack = onBack
    ) {
        AccessRow(1, LiquidIconKind.BELL, str(R.string.notification_access), str(R.string.guide_access_notifications), notifications) {
            openSafely(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        AccessRow(2, LiquidIconKind.CALENDAR, str(R.string.guide_calendar), str(R.string.guide_access_calendar), calendar) {
            launchers.calendar.launch(Manifest.permission.READ_CALENDAR)
        }
        AccessRow(3, LiquidIconKind.PERSON, str(R.string.guide_contacts), str(R.string.guide_access_contacts), contacts) {
            launchers.contacts.launch(Manifest.permission.READ_CONTACTS)
        }
        AccessRow(4, LiquidIconKind.FLAME, str(R.string.guide_activity), str(R.string.guide_access_activity), steps) {
            launchers.steps.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        AccessRow(5, LiquidIconKind.EYE_OPEN, str(R.string.guide_usage), str(R.string.guide_access_usage), usage) {
            ScreenTimeHub.openUsageAccessSettings(context)
        }
    }
}

@Composable
private fun AccessRow(order: Int, icon: LiquidIconKind, title: String, text: String, granted: Boolean, onAllow: () -> Unit) {
    GuideRow(order, icon, title, text, selected = granted) {
        if (granted) GuideTick(str(R.string.guide_turned_on)) else GuidePill(str(R.string.guide_allow), onAllow)
    }
}

@Composable
private fun StartStage.GesturesStep(onNext: () -> Unit, onBack: (() -> Unit)?) {
    // Strzałki lekko „popychają” w swoją stronę, żeby było widać ruch.
    val nudge by rememberInfiniteTransition(label = "nudge").animateFloat(
        0f, 1f, infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "nudge"
    )
    fun towards(x: Float, y: Float, turn: Float) = Modifier.graphicsLayer {
        translationX = x * nudge * 5.dp.toPx()
        translationY = y * nudge * 5.dp.toPx()
        rotationZ = turn
    }
    GuidePage(
        title = str(R.string.guide_gestures_title),
        lead = str(R.string.guide_gestures_lead),
        primary = str(R.string.guide_next),
        onPrimary = onNext,
        onBack = onBack
    ) {
        GuideRow(1, LiquidIconKind.ARROW_UP, str(R.string.guide_swipe_up), settings.swipeUpAction.label, iconModifier = towards(0f, -1f, 0f))
        GuideRow(2, LiquidIconKind.ARROW_UP, str(R.string.guide_swipe_down), settings.swipeDownAction.label, iconModifier = towards(0f, 1f, 180f))
        GuideRow(3, LiquidIconKind.ARROW_UP, str(R.string.guide_swipe_right), str(R.string.today_page), iconModifier = towards(1f, 0f, 90f))
        GuideRow(4, LiquidIconKind.ARROW_UP, str(R.string.guide_swipe_left), str(R.string.app_library), iconModifier = towards(-1f, 0f, -90f))
        GuideRow(5, LiquidIconKind.PIN, str(R.string.guide_hold), str(R.string.edit_home_screen))
    }
}

@Composable
private fun WidgetsStep(powerSaving: Boolean, onNext: () -> Unit, onBack: (() -> Unit)?) {
    GuidePage(
        title = str(R.string.guide_widgets_title),
        lead = str(R.string.guide_widgets_lead),
        primary = str(R.string.guide_next),
        onPrimary = onNext,
        onBack = onBack
    ) {
        GuideRow(1, LiquidIconKind.PLUS, str(R.string.add_widget), str(R.string.guide_widgets_add))
        GuideRow(2, LiquidIconKind.RESIZE, str(R.string.guide_widgets_resize), str(R.string.guide_widgets_resize_text))
        GuideRow(3, LiquidIconKind.WIDGET_GRID, str(R.string.guide_widgets_move), str(R.string.guide_widgets_move_text))
        GuideRow(4, LiquidIconKind.MINUS, str(R.string.guide_widgets_remove), str(R.string.guide_widgets_remove_text))
        GuideRow(5, LiquidIconKind.CHECK, str(R.string.done), str(R.string.guide_widgets_done))
        WidgetShow(powerSaving)
    }
}

/** Mały pokaz: karta rozciąga się z 2×2 do 4×2 i wraca. */
@Composable
private fun WidgetShow(still: Boolean) {
    val stretch = if (still) {
        1f
    } else {
        val moving by rememberInfiniteTransition(label = "widget").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1_700, delayMillis = 500, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "stretch"
        )
        moving
    }
    Box(Modifier.rise(6).fillMaxWidth().height(86.dp).clearAndSetSemantics {}) {
        Box(
            contentAlignment = Alignment.BottomEnd,
            modifier = Modifier.fillMaxHeight().fillMaxWidth(0.48f + 0.52f * stretch).guideCard(selected = true).padding(8.dp)
        ) {
            Text(if (stretch > 0.5f) "4×2" else "2×2", color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun StartStage.DoneStep(visit: Int, onBack: (() -> Unit)?) {
    val keyboard = remember(visit) { context.packageManager.getLaunchIntentForPackage(KEYBOARD_PACKAGE) != null }
    val notified = remember(visit, hasPostNotificationsAccess) { OtaHub.canNotify(context) }
    GuidePage(
        title = str(R.string.guide_done_title),
        lead = str(R.string.guide_done_lead),
        primary = str(R.string.guide_finish),
        onPrimary = { Guide.done(context) },
        onBack = onBack,
        head = { GuideLogo(null) }
    ) {
        GuideRow(1, LiquidIconKind.MESSAGE, str(R.string.guide_keyboard), str(R.string.guide_keyboard_text)) {
            GuidePill(str(if (keyboard) R.string.guide_open else R.string.guide_see)) {
                if (keyboard) onLaunchApp(KEYBOARD_PACKAGE) else openSafely(context, Intent(Intent.ACTION_VIEW, Uri.parse(SITE)))
            }
        }
        GuideRow(2, LiquidIconKind.DOWNLOAD, str(R.string.updates), str(R.string.guide_updates_text), selected = notified) {
            if (notified) GuideTick(str(R.string.guide_turned_on)) else GuidePill(str(R.string.guide_turn_on)) { askForNotifications() }
        }
        GuideRow(3, LiquidIconKind.INFO, str(R.string.guide_broken), str(R.string.guide_broken_text))
    }
}

/** Nie każdy telefon ma każdy ekran ustawień. */
private fun openSafely(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
        .onFailure { LiquidToast.show(context, str(R.string.could_not_open_access_settings), android.widget.Toast.LENGTH_SHORT) }
}
