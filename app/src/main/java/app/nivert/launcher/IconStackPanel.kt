package app.nivert.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Rozkłada odłożony stosik obok siebie. Tak kończy się też wyjście z edycji bez wyboru. */
internal fun StartStage.spreadStack() {
    val ids = dockDrag.parked
    if (ids.isEmpty()) return
    dockDrag.parked = emptyList()
    val lead = state.items.find { it.id == ids.first() } ?: return
    updateState(TileGridEngine.moveTogether(state, ids, lead.col, lead.row))
}

/** Co zrobić z zebranymi ikonami. Stoi na miejscu docka, więc nie zasłania pulpitu, na którym można dokładać kolejne. */
@Composable
internal fun StartStage.StackPanel(modifier: Modifier) {
    val ids = dockDrag.parked
    // Zmiana strony, okno albo „Gotowe” kończą wybieranie: ikony stają obok siebie.
    val page = pagerState.settledPage
    LaunchedEffect(page, isEditMode, anyOverlayOpen, showHomeLook) {
        val lead = state.items.find { it.id == dockDrag.parked.firstOrNull() } ?: return@LaunchedEffect
        if (!isEditMode || anyOverlayOpen || showHomeLook || !pagerState.isScrollInProgress && lead.page != currentHomePageIndex()) spreadStack()
    }
    fun finish(change: (LauncherState) -> LauncherState) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        dockDrag.parked = emptyList()
        updateState(change(state))
        dockDrag.ripple = TileRipple(dockDrag.pointer, null, 1.8f, pushes = false)
    }
    // Chowany panel pokazuje dalej ostatnią liczbę, a nie zero.
    val kept = remember { intArrayOf(0) }
    if (ids.isNotEmpty()) kept[0] = ids.size
    AnimatedVisibility(
        visible = ids.isNotEmpty(),
        enter = slideInVertically(spring(dampingRatio = 0.66f, stiffness = 340f)) { it },
        exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .background(if (ActiveTheme.isLight) Color(0xB3FFFFFF) else Color(0xA60E141D), RoundedCornerShape(28.dp))
                .windowGlass(28.dp, settings, rememberWindowSurface(settings, densityBoost = 0.34f), register = false, dense = true)
                .keepsTaps()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Text(str(R.string.stack_title, kept[0]), color = LiquidColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(str(R.string.stack_hint), color = LiquidColors.ink(alpha = 0.72f), fontSize = 13.sp, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                StackChoice(str(R.string.make_a_folder), LiquidIconKind.FOLDER, Modifier.weight(1f)) { finish { TileGridEngine.folderOf(it, ids) } }
                StackChoice(str(R.string.stack_side), LiquidIconKind.WIDGET_GRID, Modifier.weight(1f)) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    spreadStack()
                }
                StackChoice(str(R.string.stack_remove), LiquidIconKind.TRASH, Modifier.weight(1f)) { finish { ids.fold(it, TileGridEngine::removeHomeItem) } }
            }
        }
    }
}

@Composable
private fun StackChoice(label: String, icon: LiquidIconKind, modifier: Modifier, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(LiquidColors.ink(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp)
    ) {
        LiquidIcon(icon, size = 22.dp, tint = LiquidColors.Ink)
        Text(label, color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
