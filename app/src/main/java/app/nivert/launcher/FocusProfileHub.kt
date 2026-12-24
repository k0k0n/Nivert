package app.nivert.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val FOCUS_STRIP_CORNER = 22.dp

@Composable
fun FocusProfileStrip(
    profiles: List<FocusProfile>,
    activeProfileId: String,
    settings: LauncherSettings,
    onSelectProfile: (String) -> Unit,
    onEditProfile: ((FocusProfile) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val glassPalette = LocalGlassPalette.current
    val glass = cardGlass(settings)
    val fill = rememberGlassFillBrush(glass, glassPalette)
    val backdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val rim = remember(glass, glassPalette) { glassPalette.cardRimBrush(glass) }
    val cardShape = RoundedCornerShape(FOCUS_STRIP_CORNER)

    InkShaded {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(backdrop)
                .background(fill)
                .liquidFrostGlassSurface(glass.glassFrost)
                .lightGlassEdge(cardShape, glass)
                .border(1.dp, rim, cardShape)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = str(R.string.home_screen_mode),
                    color = LiquidColors.ink(alpha = 0.56f),
                    fontSize = 10.sp,
                    letterSpacing = 1.1.sp,
                    fontWeight = FontWeight.SemiBold
                )
                val active = profiles.find { it.id == activeProfileId }
                if (active != null && active.scheduleEnabled) {
                    Text(
                        text = FocusProfileEngine.formatSchedule(active),
                        color = LiquidColors.AccentLight,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            if (ActiveTheme.isFlat || profiles.none { it.id == activeProfileId }) {
                ProfileChips(profiles, activeProfileId, onSelectProfile, onEditProfile, drop = null)
            } else {
                GlassDropGroup(
                    count = profiles.size,
                    selected = profiles.indexOfFirst { it.id == activeProfileId },
                    onSelect = { index -> profiles.getOrNull(index)?.let { onSelectProfile(it.id) } },
                    style = DropStyle(fill = LiquidColors.ink(alpha = 0.28f), rim = LiquidColors.inkLine(alpha = 0.90f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ProfileChips(profiles, activeProfileId, onSelectProfile, onEditProfile, drop = this)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileChips(
    profiles: List<FocusProfile>,
    activeProfileId: String,
    onSelectProfile: (String) -> Unit,
    onEditProfile: ((FocusProfile) -> Unit)?,
    drop: GlassDropScope?
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        profiles.forEachIndexed { index, profile ->
            val selected = if (drop != null) index == drop.shown else profile.id == activeProfileId
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = (if (drop != null) with(drop) { Modifier.dropItem(index) } else Modifier)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (selected && drop == null) LiquidColors.ink(alpha = 0.28f)
                        else LiquidColors.ink(alpha = 0.08f)
                    )
                    .border(
                        width = if (selected && drop == null) 1.1.dp else 0.75.dp,
                        color = if (selected && drop == null) LiquidColors.inkLine(alpha = 0.85f) else LiquidColors.inkLine(alpha = 0.24f),
                        shape = RoundedCornerShape(50)
                    )
                    .clickable { onSelectProfile(profile.id) }
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = profile.title,
                    color = LiquidColors.Ink,
                    fontSize = 11.5.sp,
                    // Pod kroplą grubość się nie zmienia, bo szerokość napisu poruszałaby całym rzędem.
                    fontWeight = if (drop != null) FontWeight.SemiBold else if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
                if (onEditProfile != null) {
                    LiquidIcon(
                        kind = LiquidIconKind.SETTINGS,
                        size = 13.dp,
                        tint = LiquidColors.ink(alpha = 0.72f),
                        strokeWidthDp = 2.dp,
                        modifier = Modifier.clickable { onEditProfile(profile) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusProfileEditorDialog(
    profile: FocusProfile,
    totalPageCount: Int,
    allPresets: List<AppearancePreset>,
    settings: LauncherSettings,
    onDismiss: () -> Unit,
    onSave: (FocusProfile) -> Unit
) {
    val surface = rememberWindowSurface(settings, densityBoost = 0.06f)

    var visiblePages by remember(profile.id) { mutableStateOf(profile.visiblePages) }
    var presetId by remember(profile.id) { mutableStateOf(profile.presetId) }
    var scheduleEnabled by remember(profile.id) { mutableStateOf(profile.scheduleEnabled) }
    var startHour by remember(profile.id) { mutableIntStateOf(profile.startHour.coerceIn(0, 23)) }
    var endHour by remember(profile.id) { mutableIntStateOf(profile.endHour.coerceIn(0, 23)) }

    WindowFrame(onDismiss, PaddingValues(horizontal = 18.dp, vertical = 18.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowGlass(30.dp, settings, surface)
                .keepsTaps()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str(R.string.profile, profile.title),
                        color = LiquidColors.Ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = str(R.string.visible_pages_glass_preset_and_schedule),
                        color = LiquidColors.ink(alpha = 0.62f),
                        fontSize = 11.5.sp
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(LiquidColors.ink(alpha = 0.16f))
                        .border(0.8.dp, LiquidColors.inkLine(alpha = 0.35f), CircleShape)
                        .clickable { onDismiss() }
                ) {
                    LiquidIcon(LiquidIconKind.CLOSE, size = 12.dp)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = str(R.string.visible_home_screen_pages),
                color = LiquidColors.ink(alpha = 0.56f),
                fontSize = 10.5.sp,
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))

            val safePages = totalPageCount.coerceAtLeast(1)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val allSelected = visiblePages.isEmpty()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (allSelected) LiquidColors.ink(alpha = 0.28f) else LiquidColors.ink(alpha = 0.08f))
                        .border(if (allSelected) 1.2.dp else 0.8.dp, if (allSelected) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(14.dp))
                        .clickable { visiblePages = emptyList() }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(str(R.string.all, safePages), color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = if (allSelected) FontWeight.Bold else FontWeight.Normal)
                }

                for (pageIdx in 0 until safePages) {
                    val isSelected = visiblePages.isNotEmpty() && pageIdx in visiblePages
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isSelected) LiquidColors.Accent.copy(alpha = 0.24f) else LiquidColors.ink(alpha = 0.08f))
                            .border(if (isSelected) 1.2.dp else 0.8.dp, if (isSelected) LiquidColors.AccentLight else LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(14.dp))
                            .clickable {
                                val next = if (isSelected) {
                                    visiblePages.filterNot { it == pageIdx }
                                } else {
                                    (visiblePages + pageIdx).distinct().sorted()
                                }
                                visiblePages = if (next.size >= safePages) emptyList() else next
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(str(R.string.page, pageIdx + 1), color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = str(R.string.appearance_preset_used_with_this_profile),
                color = LiquidColors.ink(alpha = 0.56f),
                fontSize = 10.5.sp,
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val noPreset = presetId.isNullOrBlank()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (noPreset) LiquidColors.ink(alpha = 0.28f) else LiquidColors.ink(alpha = 0.08f))
                        .border(if (noPreset) 1.2.dp else 0.8.dp, if (noPreset) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(14.dp))
                        .clickable { presetId = null }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(str(R.string.no_change), color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = if (noPreset) FontWeight.Bold else FontWeight.Normal)
                }
                allPresets.forEach { preset ->
                    val sel = presetId == preset.id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) LiquidColors.Accent.copy(alpha = 0.24f) else LiquidColors.ink(alpha = 0.08f))
                            .border(if (sel) 1.2.dp else 0.8.dp, if (sel) LiquidColors.AccentLight else LiquidColors.inkLine(alpha = 0.26f), RoundedCornerShape(14.dp))
                            .clickable { presetId = preset.id }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(preset.title, color = LiquidColors.Ink, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str(R.string.hourly_schedule), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = str(R.string.turns_the_profile_on_automatically_at),
                        color = LiquidColors.ink(alpha = 0.58f),
                        fontSize = 11.sp
                    )
                }
                GlassSwitch(
                    checked = scheduleEnabled,
                    onCheckedChange = { scheduleEnabled = it }
                )
            }

            if (scheduleEnabled) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    HourStepperCard(
                        label = str(R.string.from),
                        hour = startHour,
                        onChange = { startHour = (it + 24) % 24 },
                        modifier = Modifier.weight(1f)
                    )
                    HourStepperCard(
                        label = str(R.string.until),
                        hour = endHour,
                        onChange = { endHour = (it + 24) % 24 },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LiquidColors.ink(alpha = 0.24f))
                    .border(1.1.dp, LiquidColors.inkLine(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .clickable {
                        onSave(
                            profile.copy(
                                visiblePages = visiblePages,
                                presetId = presetId,
                                scheduleEnabled = scheduleEnabled,
                                startHour = startHour,
                                endHour = endHour
                            )
                        )
                    }
                    .padding(vertical = 12.dp)
            ) {
                Text(str(R.string.save_profile), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun HourStepperCard(
    label: String,
    hour: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(LiquidColors.ink(alpha = 0.08f))
            .border(0.8.dp, LiquidColors.inkLine(alpha = 0.24f), RoundedCornerShape(16.dp))
            .padding(10.dp)
    ) {
        Text(label, color = LiquidColors.ink(alpha = 0.62f), fontSize = 11.sp)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(LiquidColors.ink(alpha = 0.16f))
                    .clickable { onChange(hour - 1) }
            ) {
                Text("−", color = LiquidColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                text = "${hour.toString().padStart(2, '0')}:00",
                color = LiquidColors.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(LiquidColors.ink(alpha = 0.16f))
                    .clickable { onChange(hour + 1) }
            ) {
                Text("+", color = LiquidColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
