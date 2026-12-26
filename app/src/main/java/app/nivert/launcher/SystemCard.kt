package app.nivert.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

// Otwarty monitor systemu: pamięć na żywo, dysk, temperatura i droga do sprzątania.

private const val RECENT_SHOWN = 4

@Composable
internal fun ColumnScope.SystemCard(appsByPackage: Map<String, AppInfo>, hidden: Set<String>, onAppDetails: (String) -> Unit, onClose: () -> Unit) {
    val system by SystemMonitorHub.snapshot.collectAsStateWithLifecycle()
    val ram by SystemMonitorHub.ram.collectAsStateWithLifecycle()
    val time by ScreenTimeHub.data.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.whileOnTop { SystemMonitorHub.watch(context) } }
    fun gb(n: Float) = "%.1f".format(AppText.locale, n)

    CardTitle("System · ${system.networkLabel}", onClose)
    Text("${system.ramUsedPercent}%", color = if (system.ramIsLow) LiquidColors.Danger else LiquidColors.Ink, fontSize = 56.sp, fontWeight = FontWeight.ExtraLight, maxLines = 1)
    Text(
        text = if (system.ramIsLow) str(R.string.memory_is_low) else str(R.string.ram_used_of, gb(system.ramTotalGb - system.ramAvailGb), gb(system.ramTotalGb)),
        color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
    Spacer(Modifier.height(12.dp))
    RamChart(ram, system.ramIsLow)
    Text(str(R.string.last_minute), color = LiquidColors.ink(alpha = 0.66f), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        CardFact(str(R.string.disk), "${system.storageUsedPercent}%")
        CardFact(str(R.string.disk_free), "%.0f GB".format(Locale.US, system.storageFreeGb))
        CardFact(str(R.string.battery), Degrees.precise(system.batteryTempC))
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth()) { CardButton(str(R.string.free_up_space)) { SystemMonitorHub.openStorage(context) } }
    Spacer(Modifier.height(14.dp))
    Text(str(R.string.recently_used_apps), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    if (!time.isSystemExact) {
        Text(str(R.string.usage_access_needed), color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 8.dp))
        Row(Modifier.fillMaxWidth()) { CardButton(str(R.string.allow_short)) { ScreenTimeHub.openUsageAccessSettings(context) } }
        return
    }
    Text(str(R.string.android_frees_memory_itself), color = LiquidColors.ink(alpha = 0.72f), fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
    val recent = time.apps.sortedByDescending { it.lastUsedMs }.mapNotNull { appsByPackage[it.pkg] }.filter { it.packageName !in hidden }.take(RECENT_SHOWN)
    for (app in recent) Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button) { onAppDetails(app.packageName) }
            .padding(vertical = 8.dp)
    ) {
        Image(app.colorIcon, contentDescription = null, modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)))
        Text(app.label, color = LiquidColors.Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text("›", color = LiquidColors.ink(alpha = 0.60f), fontSize = 18.sp)
    }
}

/** Skala stoi od 0 do 100 %, żeby drobne wahania nie wyglądały jak skoki. Najnowszy odczyt jest z prawej. */
@Composable
private fun RamChart(ram: List<Int>, isLow: Boolean) {
    val grid = LiquidColors.ink(alpha = 0.14f)
    val line = if (isLow) LiquidColors.Danger else LiquidColors.Accent
    val path = remember { Path() }
    val spoken = str(R.string.ram_chart, ram.lastOrNull() ?: 0)
    Canvas(Modifier.fillMaxWidth().height(90.dp).semantics { contentDescription = spoken }) {
        for (i in 0..2) drawLine(grid, Offset(0f, size.height * i / 2f), Offset(size.width, size.height * i / 2f), 1.dp.toPx())
        if (ram.isEmpty()) return@Canvas
        val step = size.width / (RamMinute.POINTS - 1)
        fun x(i: Int) = size.width - (ram.lastIndex - i) * step
        fun y(p: Int) = size.height * (1f - p / 100f)
        path.rewind()
        ram.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(0), y(p)) else path.lineTo(x(i), y(p)) }
        if (ram.size > 1) drawPath(path, line, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        path.lineTo(size.width, size.height)
        path.lineTo(x(0), size.height)
        path.close()
        drawPath(path, line, alpha = 0.20f)
        drawCircle(line, 3.5.dp.toPx(), Offset(size.width - 3.5.dp.toPx(), y(ram.last())))
    }
}
