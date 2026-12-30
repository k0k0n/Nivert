package app.nivert.launcher

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

// Otwarta bateria: telefon i wszystko, co jest z nim połączone.

/** Kolor poziomu: czerwony na końcówce, żółty przy połowie. */
@Composable
internal fun batteryColor(level: Int): Color = when {
    level < 0 -> LiquidColors.ink(alpha = 0.65f)
    level <= 20 -> LiquidColors.Danger
    level <= 45 -> LiquidColors.adapt(Color(0xFFFFCE6B), LiquidColors.LightWarning)
    else -> LiquidColors.Success
}

@Composable
internal fun ColumnScope.BatteryCard(onAskAccess: () -> Unit, onClose: () -> Unit) {
    val now by BluetoothBatteryHub.snapshot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { BluetoothBatteryHub.refresh(context) }

    CardTitle(str(R.string.battery), onClose)
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${now.phoneLevel}%", color = LiquidColors.Ink, fontSize = 60.sp, fontWeight = FontWeight.ExtraLight, maxLines = 1)
        Text(
            text = batteryNote(now.phoneLevel, now.isCharging, now.fullInMin) ?: str(R.string.battery_not_charging),
            color = LiquidColors.ink(alpha = 0.80f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(bottom = 14.dp)
        )
    }
    ChargeTube(now.phoneLevel, chargeColor(now.phoneLevel, now.isCharging), 26.dp)
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        CardFact(str(R.string.battery_temperature), if (now.phoneTempC > 0f) Degrees.precise(now.phoneTempC) else "–")
        now.cycles?.let { CardFact(str(R.string.battery_cycles), "$it") }
        now.fullInMin?.let { CardFact(str(R.string.battery_until_full), ScreenTimeHub.formatDuration(it)) }
    }
    Spacer(Modifier.height(18.dp))
    Text(str(R.string.battery_devices), color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(8.dp))
    when {
        !now.hasBluetoothPermission -> {
            Text(str(R.string.battery_devices_need_access), color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) { CardButton(str(R.string.allow_short), onClick = onAskAccess) }
        }
        now.devices.isEmpty() -> Text(str(R.string.battery_no_devices), color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp, lineHeight = 18.sp)
        else -> now.devices.forEach { device ->
            Row(modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)) {
                Text(device.name, color = LiquidColors.Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 10.dp))
                Text(
                    text = if (device.level >= 0) "${device.level}%" else str(R.string.battery_unknown),
                    color = LiquidColors.ink(alpha = if (device.level >= 0) 1f else 0.72f),
                    fontSize = 14.sp, fontWeight = if (device.level >= 0) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1
                )
            }
            ChargeTube(device.level.coerceAtLeast(0), chargeColor(device.level), 14.dp)
            Spacer(Modifier.height(10.dp))
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        CardButton(str(R.string.battery_usage)) { WidgetAppLauncher.openBatterySettings(context) }
        CardButton(str(R.string.battery_saver)) { WidgetAppLauncher.openBatterySaver(context) }
    }
}

/** Płyn w rurce. Kolory napisów są w jasnym motywie za ciemne, żeby wyglądać jak światło w szkle. */
private fun chargeColor(level: Int, isCharging: Boolean = false): Color = when {
    isCharging || level > 45 -> Color(0xFF34D07B)
    level > 20 -> Color(0xFFFFB83D)
    else -> Color(0xFFFF5A5F)
}

/** Szklana rurka wypełniona do [level] procent. Przy otwarciu karty napełnia się od zera i dalej stoi. */
@Composable
private fun ChargeTube(level: Int, color: Color, tall: Dp) {
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { isShown = true }
    val full = animateFloatAsState(if (isShown) level / 100f else 0f, tween(900, delayMillis = 160, easing = FastOutSlowInEasing), label = "charge")
    val glass = LiquidColors.ink(alpha = 0.12f)
    val tube = remember { Path() }
    Canvas(Modifier.fillMaxWidth().height(tall)) {
        val round = CornerRadius(size.height / 2f)
        drawRoundRect(glass, cornerRadius = round)
        val wide = size.width * full.value
        if (wide <= 0f) return@Canvas
        tube.rewind()
        tube.addRoundRect(RoundRect(0f, 0f, size.width, size.height, round))
        clipPath(tube) {
            drawRoundRect(
                Brush.verticalGradient(listOf(lerp(color, Color.White, 0.30f), color, lerp(color, Color.Black, 0.12f))),
                size = Size(wide.coerceAtLeast(size.height), size.height), cornerRadius = round
            )
            // Odblask na górze, żeby wypełnienie wyglądało na płyn w szkle.
            drawRoundRect(
                Color.White, Offset(size.height * 0.45f, size.height * 0.18f),
                Size((wide - size.height * 0.9f).coerceAtLeast(0f), size.height * 0.16f), CornerRadius(size.height), alpha = 0.40f
            )
        }
    }
}
