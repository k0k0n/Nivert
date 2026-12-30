package app.nivert.launcher

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalTime

// Ustawienia: tapeta pulpitu i ekranu blokady. Jedno zdjęcie, a pod nim wszystko, co się z nim dzieje.

@Composable
internal fun WallpaperPage(dialogState: SettingsDialogState, actions: SettingsDialogActions) {
    val settings = dialogState.settings
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val changes by WallpaperCopy.changes.collectAsStateWithLifecycle()
    var shown by remember { mutableStateOf<WallpaperCopy.Shown?>(null) }
    // Tapetę można zmienić także poza Nivert, więc po każdym powrocie sprawdzamy ją od nowa.
    LaunchedEffect(changes, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { shown = WallpaperCopy.look(context) }
    }
    val now = shown
    val same = now?.sameOnLock ?: true

    SettingsGroup(footer = str(if (same) R.string.wallpaper_same_on else R.string.wallpaper_same_off)) {
        SettingsCustomRow {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                PhoneScreen(str(R.string.wallpaper_home_screen), now?.photo, actions.onPickWallpaper) { HomeSketch() }
                PhoneScreen(str(R.string.wallpaper_lock_screen), now?.photo.takeIf { same }, actions.onPickWallpaper, isOther = !same) { LockSketch() }
            }
        }
        SettingsNavRow(
            label = str(R.string.wallpaper_photo),
            value = str(
                when {
                    dialogState.isSettingWallpaper -> R.string.setting_wallpaper
                    now?.photo != null -> R.string.change
                    else -> R.string.choose
                }
            ),
            onClick = actions.onPickWallpaper
        )
        SettingsToggleRow(
            label = str(R.string.wallpaper_same_on_lock),
            checked = same,
            onCheckedChange = actions.onWallpaperOnLock
        )
    }
    MotionGroup(settings, actions.onUpdateSettings, onLock = now?.movesOnLock.takeIf { now?.photo != null && same })
    if (settings.themeStyle == ThemeStyle.GLASS && settings.liquidLensEnabled) {
        val isLight = settings.isLight(rememberPowerSaveMode().value)
        SettingsGroup(header = str(R.string.wallpaper_in_glass), footer = str(R.string.nivert_sets_the_chosen_photo_as)) {
            SettingsToggleRow(
                label = str(R.string.refracted_wallpaper_in_glass),
                subtitle = str(if (isLight) R.string.glass_off_battery_saver else R.string.full_glass_in_widgets_the_dock),
                checked = settings.wallpaperLensEnabled,
                onCheckedChange = { actions.onUpdateSettings(settings.withWallpaperInGlass(it)) }
            )
        }
    }
}

/** [onLock] null = na ekranie blokady jest inna tapeta, więc nie ma tam czym ruszać. */
@Composable
private fun MotionGroup(settings: LauncherSettings, onUpdateSettings: (LauncherSettings) -> Unit, onLock: Boolean?) {
    val status by DepthWallpaper.status.collectAsStateWithLifecycle()
    val isLight = settings.isLight(rememberPowerSaveMode().value)
    val context = LocalContext.current
    val mode = settings.wallpaperDepth
    val now = status
    SettingsGroup(
        header = str(R.string.wallpaper_depth),
        footer = when {
            mode == WallpaperDepth.STILL -> mode.about
            isLight || !motionAllowed() -> str(R.string.wallpaper_depth_paused)
            now is DepthWallpaper.Status.NeedsPhoto -> str(R.string.wallpaper_depth_needs_photo)
            now is DepthWallpaper.Status.Preparing -> str(R.string.wallpaper_depth_preparing)
            mode == WallpaperDepth.FULL && now is DepthWallpaper.Status.Ready && now.photo.front == null -> str(R.string.wallpaper_depth_no_subject)
            else -> mode.about
        }
    ) {
        SettingsSegmentedRow(
            options = WallpaperDepth.entries.map { it.label },
            selectedIndex = mode.ordinal,
            onSelect = { index -> onUpdateSettings(settings.copy(wallpaperDepth = WallpaperDepth.entries[index])) }
        )
        if (mode != WallpaperDepth.STILL && now is DepthWallpaper.Status.Ready && onLock != null) {
            SettingsNavRow(
                label = str(R.string.lock_wallpaper),
                subtitle = when {
                    onLock -> null
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> str(R.string.lock_wallpaper_how)
                    else -> str(R.string.lock_wallpaper_how_both)
                },
                value = str(if (onLock) R.string.lock_wallpaper_on else R.string.lock_wallpaper_set),
                onClick = { LockWallpaper.openPreview(context) }
            )
        }
    }
}

private val EmptyScreen = Brush.verticalGradient(listOf(Color(0xFF5B6B8C), Color(0xFF2B3347)))
private val ScreenShape = RoundedCornerShape(20.dp)

/** Mały ekran telefonu ze zdjęciem i szkicem tego, co na nim leży. */
@Composable
private fun PhoneScreen(name: String, photo: Bitmap?, onClick: () -> Unit, isOther: Boolean = false, sketch: @Composable BoxScope.() -> Unit) {
    val haptics = rememberLiquidHaptics()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.clip(ScreenShape).clickable(role = Role.Button) { haptics.tap(); onClick() }
    ) {
        Box(
            Modifier
                .size(width = 116.dp, height = 238.dp)
                .clip(ScreenShape)
                .background(EmptyScreen)
                .border(1.dp, Color.White.copy(alpha = 0.28f), ScreenShape)
        ) {
            if (photo != null) Image(remember(photo) { photo.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            sketch()
            if (photo == null) Text(
                text = str(if (isOther) R.string.wallpaper_own_on_lock else R.string.choose_photo),
                color = Color.White,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 10.dp)
            )
        }
        Text(text = name, color = SettingsTokens.Secondary, fontSize = 13.sp, modifier = Modifier.padding(bottom = 2.dp))
    }
}

private val Veil = Color.White.copy(alpha = 0.34f)

@Composable
private fun BoxScope.HomeSketch() {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.align(Alignment.TopCenter).padding(start = 10.dp, end = 10.dp, top = 18.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp)).background(Veil))
        IconRow()
    }
    Box(
        Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color.White.copy(alpha = 0.22f)).padding(6.dp)
    ) { IconRow() }
}

@Composable
private fun IconRow() = Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
    repeat(4) { Box(Modifier.size(18.dp).clip(RoundedCornerShape(6.dp)).background(Veil)) }
}

@Composable
private fun BoxScope.LockSketch() {
    val time = remember { LocalTime.now().let { clockText(it.hour * 60 + it.minute, short = true) } }
    Text(
        text = time,
        color = Color.White.copy(alpha = 0.94f),
        fontSize = 31.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 26.dp).clearAndSetSemantics {}
    )
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)
    ) {
        repeat(2) { Box(Modifier.size(22.dp).clip(CircleShape).background(Veil)) }
    }
}
