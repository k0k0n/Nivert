package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AppCustomizationDialog(
    app: AppInfo,
    allApps: List<AppInfo>,
    initialCustomization: AppCustomization,
    installedIconPacks: List<InstalledIconPack>,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onSave: (AppCustomization) -> Unit,
    onPickGalleryIcon: () -> Unit,
    onResetDefault: () -> Unit
) {
    val context = LocalContext.current
    val surface = rememberWindowSurface(settings, densityBoost = 0.06f)
    val iconShape = settings.iconShape.toComposeShape()

    var labelInput by remember(app.packageName, initialCustomization.customLabel) {
        mutableStateOf(initialCustomization.customLabel.ifBlank { app.systemLabel })
    }
    var selectedPackPkg by remember(app.packageName, initialCustomization.iconPackPackage) {
        mutableStateOf(initialCustomization.iconPackPackage)
    }
    var selectedDrawableName by remember(app.packageName, initialCustomization.iconDrawableName) {
        mutableStateOf(initialCustomization.iconDrawableName)
    }
    var customIconFile by remember(app.packageName, initialCustomization.customIconFileName) {
        mutableStateOf(initialCustomization.customIconFileName)
    }
    var swipeUpTarget by remember(app.packageName, initialCustomization.swipeUpPackage) {
        mutableStateOf(initialCustomization.swipeUpPackage)
    }
    var showSwipeAppPicker by remember(app.packageName) { mutableStateOf(false) }
    var swipeAppSearch by remember(app.packageName) { mutableStateOf("") }

    var activeBrowserPackPkg by remember(installedIconPacks, selectedPackPkg, settings.iconPackPackage) {
        mutableStateOf(
            selectedPackPkg
                ?: settings.iconPackPackage
                ?: installedIconPacks.firstOrNull()?.packageName
        )
    }
    var iconSearchQuery by remember(app.packageName) { mutableStateOf("") }

    var loadedBrowserPack by remember(activeBrowserPackPkg) { mutableStateOf<LoadedIconPack?>(null) }
    LaunchedEffect(activeBrowserPackPkg) {
        loadedBrowserPack = activeBrowserPackPkg?.let { IconPackManager.loadIconPack(context, it) }
    }

    val filteredDrawables = remember(loadedBrowserPack, iconSearchQuery) {
        val all = loadedBrowserPack?.allDrawables ?: emptyList()
        val q = iconSearchQuery.trim().lowercase()
        if (q.isEmpty()) {
            all.take(72)
        } else {
            all.filter { it.lowercase().contains(q) }.take(72)
        }
    }

    var previewOverrideBitmap by remember(customIconFile, selectedPackPkg, selectedDrawableName) {
        mutableStateOf<ImageBitmap?>(null)
    }
    LaunchedEffect(customIconFile, selectedPackPkg, selectedDrawableName) {
        val curFile = customIconFile
        val curPack = selectedPackPkg
        val curDraw = selectedDrawableName
        previewOverrideBitmap = withContext(Dispatchers.IO) {
            val drawable = when {
                !curFile.isNullOrBlank() ->
                    IconPackManager.loadCustomIconDrawable(context, curFile)
                !curPack.isNullOrBlank() && !curDraw.isNullOrBlank() -> {
                    val pack = IconPackManager.loadIconPack(context, curPack)
                    pack?.let { IconPackManager.loadDrawableByName(it, curDraw) }
                }
                else -> null
            } ?: return@withContext null

            val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, 128, 128)
            drawable.draw(canvas)
            bmp.asImageBitmap()
        }
    }

    WindowFrame(onDismiss, PaddingValues(horizontal = 16.dp, vertical = 16.dp), aboveKeyboard = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .windowGlass(30.dp, settings, surface)
                .keepsTaps()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            // Header
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str(R.string.edit_name_and_icon),
                        color = LiquidColors.Ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = app.systemLabel,
                        color = LiquidColors.ink(alpha = 0.62f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                CloseCircle(onDismiss)
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Preview + Custom Label Input
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(LiquidColors.ink(alpha = 0.08f))
                    .border(0.9.dp, LiquidColors.inkLine(alpha = 0.24f), RoundedCornerShape(20.dp))
                    .padding(12.dp)
            ) {
                if (previewOverrideBitmap != null) {
                    Image(
                        bitmap = previewOverrideBitmap!!,
                        contentDescription = labelInput,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(iconShape)
                            .border(1.dp, LiquidColors.inkLine(alpha = 0.55f), iconShape)
                    )
                } else {
                    LiquidIconSquircle(
                        app = app,
                        fallbackLabel = labelInput.ifBlank { app.systemLabel },
                        size = 56.dp,
                        settings = settings,
                        showBadge = false
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str(R.string.display_name),
                        color = LiquidColors.ink(alpha = 0.62f),
                        fontSize = 11.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.26f))
                            .border(0.8.dp, LiquidColors.inkLine(alpha = 0.30f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        BasicTextField(
                            value = labelInput,
                            onValueChange = { labelInput = it.take(36) },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = LiquidColors.Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(LiquidColors.Ink),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Quick icon source buttons: Gallery + Default icon + Full reset
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.ink(alpha = 0.16f))
                        .border(0.9.dp, LiquidColors.inkLine(alpha = 0.42f), RoundedCornerShape(14.dp))
                        .clickable { onPickGalleryIcon() }
                        .padding(vertical = 9.dp, horizontal = 8.dp)
                ) {
                    Text(
                        text = str(R.string.from_gallery),
                        color = LiquidColors.Ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.ink(alpha = 0.10f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.28f), RoundedCornerShape(14.dp))
                        .clickable {
                            selectedPackPkg = null
                            selectedDrawableName = null
                            customIconFile = null
                        }
                        .padding(vertical = 9.dp, horizontal = 8.dp)
                ) {
                    Text(
                        text = str(R.string.default_icon),
                        color = LiquidColors.ink(alpha = 0.88f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.DangerStrong.copy(alpha = 0.18f))
                        .border(0.8.dp, LiquidColors.Danger.copy(alpha = 0.50f), RoundedCornerShape(14.dp))
                        .clickable { onResetDefault() }
                        .padding(vertical = 9.dp, horizontal = 12.dp)
                ) {
                    Text(
                        text = str(R.string.reset),
                        color = LiquidColors.DangerLight,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Installed Icon Packs browser
            Text(
                text = str(R.string.choose_an_icon_from_an_icon),
                color = LiquidColors.ink(alpha = 0.56f),
                fontSize = 10.sp,
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(6.dp))

            if (installedIconPacks.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(LiquidColors.ink(alpha = 0.06f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.18f), RoundedCornerShape(18.dp))
                        .padding(18.dp)
                ) {
                    Text(
                        text = str(R.string.no_icon_packs_installed_install_any),
                        color = LiquidColors.ink(alpha = 0.68f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp)
                ) {
                    installedIconPacks.forEach { pack ->
                        val active = activeBrowserPackPkg == pack.packageName
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) LiquidColors.ink(alpha = 0.28f)
                                    else LiquidColors.ink(alpha = 0.08f)
                                )
                                .border(
                                    width = if (active) 1.2.dp else 0.8.dp,
                                    color = if (active) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.24f),
                                    shape = RoundedCornerShape(50)
                                )
                                .clickable { activeBrowserPackPkg = pack.packageName }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = pack.label,
                                color = LiquidColors.Ink,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Search inside active icon pack
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.recess(alpha = 0.24f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    LiquidIcon(LiquidIconKind.SEARCH, size = 13.dp, tint = LiquidColors.ink(alpha = 0.65f))
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (iconSearchQuery.isEmpty()) {
                            Text(
                                text = str(R.string.search_icons_in_the_pack_e),
                                color = LiquidColors.ink(alpha = 0.45f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = iconSearchQuery,
                            onValueChange = { iconSearchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 13.sp),
                            cursorBrush = SolidColor(LiquidColors.Ink),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (iconSearchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clickable { iconSearchQuery = "" }
                                .padding(start = 6.dp)
                        ) {
                            LiquidIcon(LiquidIconKind.CLOSE, size = 12.dp)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                val pack = loadedBrowserPack
                if (pack == null || filteredDrawables.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        Text(
                            text = if (pack == null) str(R.string.loading_icon_pack) else str(R.string.no_icons_for, iconSearchQuery),
                            color = LiquidColors.ink(alpha = 0.65f),
                            fontSize = 12.sp
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        items(filteredDrawables, key = { "${pack.packageName}_$it" }) { drawableName ->
                            val isSelected = selectedPackPkg == pack.packageName &&
                                selectedDrawableName == drawableName &&
                                customIconFile.isNullOrBlank()
                            IconPackPreviewTile(
                                pack = pack,
                                drawableName = drawableName,
                                isSelected = isSelected,
                                onClick = {
                                    selectedPackPkg = pack.packageName
                                    selectedDrawableName = drawableName
                                    customIconFile = null
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val swipeTargetLabel = remember(swipeUpTarget, allApps) {
                when {
                    swipeUpTarget.isNullOrBlank() -> str(R.string.none)
                    swipeUpTarget == SWIPE_UP_FIRST_SHORTCUT -> str(R.string.first_app_shortcut)
                    else -> allApps.find { it.packageName == swipeUpTarget }?.label ?: str(R.string.app)
                }
            }
            Text(
                text = str(R.string.swipe_up_on_the_icon, swipeTargetLabel),
                color = LiquidColors.ink(alpha = 0.56f),
                fontSize = 10.sp,
                letterSpacing = 1.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val noneSel = swipeUpTarget.isNullOrBlank()
                val scSel = swipeUpTarget == SWIPE_UP_FIRST_SHORTCUT
                val appSel = !noneSel && !scSel
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (noneSel) LiquidColors.ink(alpha = 0.26f) else LiquidColors.ink(alpha = 0.08f))
                        .border(if (noneSel) 1.2.dp else 0.7.dp, if (noneSel) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.24f), RoundedCornerShape(12.dp))
                        .clickable {
                            swipeUpTarget = null
                            showSwipeAppPicker = false
                        }
                        .padding(vertical = 7.dp)
                ) {
                    Text(str(R.string.none), color = LiquidColors.Ink, fontSize = 11.sp, fontWeight = if (noneSel) FontWeight.Bold else FontWeight.Normal)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1.2f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (scSel) LiquidColors.ink(alpha = 0.26f) else LiquidColors.ink(alpha = 0.08f))
                        .border(if (scSel) 1.2.dp else 0.7.dp, if (scSel) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.24f), RoundedCornerShape(12.dp))
                        .clickable {
                            swipeUpTarget = SWIPE_UP_FIRST_SHORTCUT
                            showSwipeAppPicker = false
                        }
                        .padding(vertical = 7.dp)
                ) {
                    Text(str(R.string.first_shortcut), color = LiquidColors.Ink, fontSize = 11.sp, maxLines = 1, fontWeight = if (scSel) FontWeight.Bold else FontWeight.Normal)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1.3f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (appSel || showSwipeAppPicker) LiquidColors.Accent.copy(alpha = 0.22f) else LiquidColors.ink(alpha = 0.08f))
                        .border(if (appSel || showSwipeAppPicker) 1.2.dp else 0.7.dp, if (appSel || showSwipeAppPicker) LiquidColors.AccentLight else LiquidColors.inkLine(alpha = 0.24f), RoundedCornerShape(12.dp))
                        .clickable { showSwipeAppPicker = !showSwipeAppPicker }
                        .padding(vertical = 7.dp, horizontal = 4.dp)
                ) {
                    Text(
                        text = if (appSel) swipeTargetLabel else str(R.string.another_app),
                        color = LiquidColors.Ink,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (appSel) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }

            if (showSwipeAppPicker) {
                Spacer(modifier = Modifier.height(6.dp))
                val filteredSwipeApps = remember(allApps, swipeAppSearch, app.packageName) {
                    val q = swipeAppSearch.trim()
                    allApps.filter {
                        it.packageName != app.packageName &&
                            (q.isEmpty() || it.label.contains(q, ignoreCase = true))
                    }.take(18)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(LiquidColors.recess(alpha = 0.24f))
                        .border(0.7.dp, LiquidColors.inkLine(alpha = 0.24f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (swipeAppSearch.isEmpty()) {
                            Text(str(R.string.search_for_the_second_app), color = LiquidColors.ink(alpha = 0.45f), fontSize = 11.sp)
                        }
                        BasicTextField(
                            value = swipeAppSearch,
                            onValueChange = { swipeAppSearch = it },
                            singleLine = true,
                            textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 12.sp),
                            cursorBrush = SolidColor(LiquidColors.Ink),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    filteredSwipeApps.forEach { candidate ->
                        val picked = swipeUpTarget == candidate.packageName
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (picked) LiquidColors.Accent.copy(alpha = 0.30f) else LiquidColors.ink(alpha = 0.10f))
                                .border(0.8.dp, if (picked) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(50))
                                .clickable {
                                    swipeUpTarget = candidate.packageName
                                    showSwipeAppPicker = false
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(candidate.label, color = LiquidColors.Ink, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Save Button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LiquidColors.ink(alpha = 0.24f))
                    .border(1.1.dp, LiquidColors.inkLine(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .clickable {
                        val trimmed = labelInput.trim()
                        val customLbl = if (trimmed.isEmpty() || trimmed == app.systemLabel) "" else trimmed
                        onSave(
                            AppCustomization(
                                customLabel = customLbl,
                                iconPackPackage = if (customIconFile.isNullOrBlank()) selectedPackPkg else null,
                                iconDrawableName = if (customIconFile.isNullOrBlank()) selectedDrawableName else null,
                                customIconFileName = customIconFile,
                                swipeUpPackage = swipeUpTarget
                            )
                        )
                    }
                    .padding(vertical = 12.dp)
            ) {
                Text(
                    text = str(R.string.save_changes),
                    color = LiquidColors.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun IconPackPreviewTile(
    pack: LoadedIconPack,
    drawableName: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    var bmp by remember(pack.packageName, drawableName) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(pack.packageName, drawableName) {
        bmp = withContext(Dispatchers.IO) {
            val d = IconPackManager.loadDrawableByName(pack, drawableName) ?: return@withContext null
            val out = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            d.setBounds(0, 0, 96, 96)
            d.draw(c)
            out.asImageBitmap()
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isSelected) LiquidColors.ink(alpha = 0.26f)
                else LiquidColors.ink(alpha = 0.06f)
            )
            .border(
                width = if (isSelected) 1.4.dp else 0.7.dp,
                color = if (isSelected) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.16f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 4.dp)
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp!!,
                contentDescription = drawableName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(38.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LiquidColors.ink(alpha = 0.10f))
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = drawableName.replace('_', ' '),
            color = LiquidColors.ink(alpha = 0.74f),
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
