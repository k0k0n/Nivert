package app.nivert.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

// Otwarty czas przed ekranem: dzisiaj godzina po godzinie, aplikacje, porównanie z wczoraj i własny limit.

internal object ScreenLimit {
    const val STEP = 15
    const val MOST = 12 * 60
    private const val FIRST = 3 * 60

    /** Pierwsze stuknięcie włącza limit od razu na rozsądnej wartości, a zejście poniżej 15 minut go wyłącza. */
    fun moved(limit: Int, by: Int): Int = if (limit == 0) (if (by > 0) FIRST else 0) else (limit + by).coerceIn(0, MOST)

    fun note(total: Int, limit: Int): String =
        if (total >= limit) str(R.string.limit_over, ScreenTimeHub.formatDuration(total - limit)) else str(R.string.limit_left, ScreenTimeHub.formatDuration(limit - total))
}

/** Porównanie z wczoraj o tej samej godzinie, bo cały wczorajszy dzień rano zawsze by wygrywał. */
internal fun againstYesterday(now: Int, yesterdayByNow: Int?): String? = when {
    yesterdayByNow == null -> null
    now == yesterdayByNow -> str(R.string.same_as_yesterday)
    now > yesterdayByNow -> str(R.string.more_than_yesterday, ScreenTimeHub.formatDuration(now - yesterdayByNow))
    else -> str(R.string.less_than_yesterday, ScreenTimeHub.formatDuration(yesterdayByNow - now))
}

private const val APPS_SHOWN = 6

@Composable
internal fun ColumnScope.ScreenTimeCard(settings: LauncherSettings, appsByPackage: Map<String, AppInfo>, hidden: Set<String>, limit: Int, onLimit: (Int) -> Unit, onClose: () -> Unit) {
    val time by ScreenTimeHub.data.collectAsStateWithLifecycle()
    val context = LocalContext.current
    CardTitle(str(R.string.screen_time), onClose)
    if (!time.isSystemExact) {
        Spacer(Modifier.height(12.dp))
        Text(str(R.string.usage_access_needed), color = LiquidColors.ink(alpha = 0.86f), fontSize = 14.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) { CardButton(str(R.string.allow_short)) { ScreenTimeHub.openUsageAccessSettings(context) } }
        return
    }
    val over = limit > 0 && time.totalMinutes >= limit
    Text(ScreenTimeHub.formatDuration(time.totalMinutes), color = if (over) LiquidColors.Danger else LiquidColors.Ink, fontSize = 48.sp, fontWeight = FontWeight.ExtraLight, maxLines = 1)
    Text(
        text = listOfNotNull(str(R.string.since_midnight), againstYesterday(time.totalMinutes, time.yesterdayByNow)).joinToString(" · "),
        color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp, maxLines = 2
    )
    Spacer(Modifier.height(12.dp))
    HourBars(time.hourlyMinutes, { 1f }, Modifier.height(72.dp))
    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        for (hour in listOf(0, 6, 12, 18, 24)) Text(clockText(hour % 24 * 60), color = LiquidColors.ink(alpha = 0.66f), fontSize = 10.sp)
    }
    Spacer(Modifier.height(12.dp))

    // Aplikacje za blokadą i te bez ikony nie są tu wymienione z nazwy.
    val named = time.apps.filter { it.minutes > 0 && it.pkg in appsByPackage && it.pkg !in hidden }
    val shown = named.take(APPS_SHOWN)
    val rest = time.apps.sumOf { it.minutes } - shown.sumOf { it.minutes }
    val most = maxOf(shown.maxOfOrNull { it.minutes } ?: 1, rest, time.outsideApps, 1)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (one in shown) UseRow(settings, appsByPackage.getValue(one.pkg), appsByPackage.getValue(one.pkg).label, one.minutes, most)
        if (rest > 0) UseRow(settings, null, str(R.string.other_apps), rest, most)
        if (time.outsideApps > 0) UseRow(settings, null, str(R.string.home_and_lock_screen), time.outsideApps, most)
    }
    Spacer(Modifier.height(14.dp))
    LimitRow(time.totalMinutes, limit, onLimit)
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth()) { CardButton(str(R.string.phone_statistics)) { WidgetAppLauncher.openDigitalWellbeing(context) } }
}

@Composable
internal fun CardTitle(title: String, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = LiquidColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        CloseCircle(onClose)
    }
}

@Composable
private fun UseRow(settings: LauncherSettings, app: AppInfo?, label: String, minutes: Int, most: Int) {
    val track = LiquidColors.ink(alpha = 0.12f)
    val fill = LiquidColors.Accent
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.size(28.dp)) { if (app != null) LiquidIconSquircle(app, app.label, 28.dp, settings, showBadge = false, lightweight = true) }
        Column(Modifier.weight(1f)) {
            Row {
                Text(label, color = LiquidColors.Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(ScreenTimeHub.formatDuration(minutes), color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            }
            Canvas(Modifier.padding(top = 4.dp).fillMaxWidth().height(4.dp)) {
                val middle = size.height / 2f
                drawLine(track, Offset(middle, middle), Offset(size.width - middle, middle), size.height, StrokeCap.Round)
                drawLine(fill, Offset(middle, middle), Offset(middle + (size.width - size.height) * minutes / most, middle), size.height, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun LimitRow(total: Int, limit: Int, onLimit: (Int) -> Unit) {
    val haptics = rememberLiquidHaptics()
    fun move(by: Int) {
        val next = ScreenLimit.moved(limit, by)
        if (next == limit) return
        haptics.tick()
        onLimit(next)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(LiquidColors.ink(alpha = 0.10f))
            .padding(start = 14.dp, end = 7.dp, top = 7.dp, bottom = 7.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(str(R.string.daily_limit), color = LiquidColors.Ink, fontSize = 14.sp)
            if (limit > 0) Text(ScreenLimit.note(total, limit), color = if (total >= limit) LiquidColors.Danger else LiquidColors.ink(alpha = 0.72f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        StepButton("−", str(R.string.lower_limit)) { move(-ScreenLimit.STEP) }
        Text(
            if (limit > 0) ScreenTimeHub.formatDuration(limit) else str(R.string.no_limit),
            color = LiquidColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp)
        )
        StepButton("+", str(R.string.raise_limit)) { move(ScreenLimit.STEP) }
    }
}
