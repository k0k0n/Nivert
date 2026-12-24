package app.nivert.launcher

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Okno otwartego folderu z obsługą edycji nazwy i dodawania aplikacji (wydzielone z AppListScreen.kt).

internal val FOLDER_CORNER = 34.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderOverlayDialog(
    folder: HomeItem,
    appsByPackage: Map<String, AppInfo>,
    availableAppsToAdd: List<AppInfo>,
    settings: LauncherSettings,
    liveDataMap: Map<String, LiveTileData>,
    initialEditMode: Boolean = false,
    onDismiss: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onRenameFolder: (String) -> Unit,
    onRemoveAppFromFolder: (String) -> Unit,
    onAddAppToFolder: (String) -> Unit,
    onToggleCoverFolder: () -> Unit = {},
) {
    var folderName by remember(folder.id) { mutableStateOf(folderTitle(folder.label)) }
    var isEditingFolder by remember(folder.id) { mutableStateOf(initialEditMode) }
    var showAddAppsPicker by remember(folder.id) { mutableStateOf(false) }

    val surface = rememberWindowSurface(settings)
    val folderApps = remember(folder.folderPackages, appsByPackage) {
        folder.folderPackages.mapNotNull { appsByPackage[it] }
    }

    WindowFrame(onDismiss, PaddingValues(horizontal = 24.dp, vertical = 16.dp), aboveKeyboard = true) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .keepsTaps()
        ) {
            BasicTextField(
                value = folderName,
                onValueChange = {
                    folderName = it
                    onRenameFolder(it)
                },
                singleLine = true,
                textStyle = TextStyle(
                    color = LiquidColors.ScrimInk,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Light,
                    textAlign = TextAlign.Center,
                    shadow = GlassStyle.scrimShadow
                ),
                cursorBrush = SolidColor(LiquidColors.ScrimInk),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowGlass(FOLDER_CORNER, settings, surface)
                    .padding(18.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Text(
                        text = if (isEditingFolder) str(R.string.tap_to_move_to_the_home) else strCount(R.plurals.apps, folderApps.size),
                        color = LiquidColors.ink(alpha = 0.65f),
                        fontSize = 12.sp
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(LiquidColors.ink(alpha = 0.16f))
                            .border(0.8.dp, LiquidColors.inkLine(alpha = 0.45f), RoundedCornerShape(50))
                            .clickable {
                                isEditingFolder = !isEditingFolder
                                if (!isEditingFolder) showAddAppsPicker = false
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (isEditingFolder) str(R.string.done) else str(R.string.edit),
                            color = LiquidColors.Ink,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (isEditingFolder && !showAddAppsPicker) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(LiquidColors.ink(alpha = 0.08f))
                            .border(0.8.dp, LiquidColors.inkLine(alpha = 0.22f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = str(R.string.cover_folder_mode),
                                color = LiquidColors.Ink,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = str(R.string.tap_first_app_swipe_open_folder),
                                color = LiquidColors.ink(alpha = 0.62f),
                                fontSize = 10.sp
                            )
                        }
                        GlassSwitch(
                            checked = folder.isCoverFolder,
                            onCheckedChange = { onToggleCoverFolder() }
                        )
                    }
                }

                if (!showAddAppsPicker) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 330.dp)
                    ) {
                        items(folderApps, key = { it.packageName }) { app ->
                            val badge = liveDataMap[app.packageName]?.count ?: 0
                            Box(contentAlignment = Alignment.TopCenter) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = {
                                                if (!isEditingFolder) {
                                                    onDismiss()
                                                    onLaunchApp(app.packageName)
                                                }
                                            },
                                            onLongClick = { isEditingFolder = true }
                                        )
                                ) {
                                    LiquidIconSquircle(
                                        app = app,
                                        fallbackLabel = app.label,
                                        size = 58.dp,
                                        settings = settings,
                                        badgeCount = badge,
                                        showBadge = !isEditingFolder
                                    )
                                    if (settings.showLabels) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = app.label,
                                            style = TextStyle(
                                                color = LiquidColors.Ink,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                textAlign = TextAlign.Center,
                                                shadow = GlassStyle.labelShadow
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (isEditingFolder) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .offset(x = 6.dp, y = (-4).dp)
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF1F242D).copy(alpha = 0.92f))
                                            .border(1.dp, Color.White.copy(alpha = 0.78f), CircleShape)
                                            .clickable { onRemoveAppFromFolder(app.packageName) }
                                    ) {
                                        Text(
                                            text = "↗",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isEditingFolder && availableAppsToAdd.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(LiquidColors.ink(alpha = 0.16f))
                                .border(0.9.dp, LiquidColors.inkLine(alpha = 0.45f), RoundedCornerShape(16.dp))
                                .clickable { showAddAppsPicker = true }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                text = str(R.string.add_apps_to_folder),
                                color = LiquidColors.Ink,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                } else {
                    var filterQuery by remember { mutableStateOf("") }
                    val filtered = remember(availableAppsToAdd, filterQuery) {
                        if (filterQuery.isBlank()) availableAppsToAdd
                        else availableAppsToAdd.filter {
                            it.label.contains(filterQuery.trim(), ignoreCase = true)
                        }
                    }

                    LiquidSearchField(
                        query = filterQuery,
                        onQueryChange = { filterQuery = it },
                        placeholder = str(R.string.choose_apps_to_add)
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onAddAppToFolder(app.packageName) }
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                LiquidIconSquircle(
                                    app = app,
                                    fallbackLabel = app.label,
                                    size = 36.dp,
                                    settings = settings,
                                    showBadge = false
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = app.label,
                                    color = LiquidColors.Ink,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                LiquidIcon(
                                    kind = LiquidIconKind.PLUS,
                                    size = 19.dp,
                                    tint = LiquidColors.Ink,
                                    strokeWidthDp = 2.dp,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(LiquidColors.ink(alpha = 0.14f))
                            .clickable { showAddAppsPicker = false }
                            .padding(vertical = 9.dp)
                    ) {
                        Text(
                            text = str(R.string.back_to_folder),
                            color = LiquidColors.Ink,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
