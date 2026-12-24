package app.nivert.launcher

import android.util.Log
import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.CalendarContract
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class MediaPlaybackData(
    val title: String = "",
    val artist: String = "",
    val packageName: String? = null,
    val isPlaying: Boolean = false,
    val artBitmap: ImageBitmap? = null,
    val hasActiveSession: Boolean = false,
    val ambientColor1: Int? = null,
    val ambientColor2: Int? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val positionUpdateElapsedMs: Long = 0L,
    val speed: Float = 1f,
    /** Radio i transmisje na żywo nie dają się przewijać. */
    val canSeek: Boolean = false
)

internal object MediaClock {
    /** Odtwarzacz podaje miejsce w utworze z chwili [reportedAtMs], czasem sprzed kilku minut. */
    fun position(reportedMs: Long, reportedAtMs: Long, speed: Float, playing: Boolean, nowMs: Long): Long {
        val passed = if (playing && reportedAtMs > 0L) (nowMs - reportedAtMs).coerceAtLeast(0L) else 0L
        return (reportedMs + (passed * speed).toLong()).coerceAtLeast(0L)
    }
}

object MediaHub {
    private val _playback = MutableStateFlow(MediaPlaybackData())
    val playback: StateFlow<MediaPlaybackData> = _playback.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaSessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var isBound = false

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            syncFromController(activeController)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            // Odtwarzacze zgłaszają pozycję nawet co sekundę: okładka i kolory są wtedy te same.
            val shown = _playback.value
            if (state == null || !shown.hasActiveSession || shown.packageName != activeController?.packageName) {
                syncFromController(activeController)
                return
            }
            _playback.value = shown.copy(
                isPlaying = isPlaying(state),
                positionMs = positionNow(state),
                speed = state.playbackSpeed.takeIf { it > 0f } ?: 1f,
                canSeek = canSeek(state),
                positionUpdateElapsedMs = SystemClock.elapsedRealtime()
            )
        }

        override fun onSessionDestroyed() {
            activeController = null
            _playback.value = MediaPlaybackData()
        }
    }

    fun bind(context: Context) {
        val appCtx = context.applicationContext
        if (!NotificationHub.isPermissionGranted(appCtx)) {
            _playback.value = MediaPlaybackData()
            return
        }
        try {
            val mgr = appCtx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                ?: return
            val comp = ComponentName(appCtx, NivertNotificationListener::class.java)

            if (!isBound) {
                val listener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
                    attachBestController(controllers.orEmpty())
                }
                mgr.addOnActiveSessionsChangedListener(listener, comp, mainHandler)
                mediaSessionManager = mgr
                sessionsListener = listener
                isBound = true
            }

            val current = mgr.getActiveSessions(comp)
            attachBestController(current)
        } catch (_: SecurityException) {
            _playback.value = MediaPlaybackData()
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    fun unbind() {
        try {
            activeController?.unregisterCallback(controllerCallback)
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
        activeController = null

        try {
            sessionsListener?.let { listener ->
                mediaSessionManager?.removeOnActiveSessionsChangedListener(listener)
            }
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
        sessionsListener = null
        mediaSessionManager = null
        isBound = false
        _playback.value = MediaPlaybackData()
    }

    private fun attachBestController(controllers: List<MediaController>) {
        val best = controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers.firstOrNull {
            val md = it.metadata
            !md?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
        } ?: controllers.firstOrNull()

        if (activeController?.sessionToken != best?.sessionToken) {
            try {
                activeController?.unregisterCallback(controllerCallback)
            } catch (e: Exception) {
                Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
            }
            activeController = best
            try {
                best?.registerCallback(controllerCallback, mainHandler)
            } catch (e: Exception) {
                Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
            }
        }
        syncFromController(best)
    }

    private fun positionNow(state: PlaybackState): Long = MediaClock.position(
        reportedMs = state.position,
        reportedAtMs = state.lastPositionUpdateTime,
        speed = state.playbackSpeed,
        playing = state.state == PlaybackState.STATE_PLAYING,
        nowMs = SystemClock.elapsedRealtime()
    )

    private fun canSeek(state: PlaybackState?): Boolean =
        state != null && state.actions and PlaybackState.ACTION_SEEK_TO != 0L

    private fun isPlaying(state: PlaybackState?): Boolean =
        state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING

    private fun syncFromController(controller: MediaController?) {
        if (controller == null) {
            _playback.value = MediaPlaybackData()
            return
        }
        val metadata = controller.metadata
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""
        val rawArt: Bitmap? = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val scaledArt = rawArt?.let { bmp ->
            try {
                val maxSide = 220
                if (bmp.width > maxSide || bmp.height > maxSide) {
                    val ratio = minOf(maxSide.toFloat() / bmp.width, maxSide.toFloat() / bmp.height)
                    Bitmap.createScaledBitmap(
                        bmp,
                        (bmp.width * ratio).toInt().coerceAtLeast(1),
                        (bmp.height * ratio).toInt().coerceAtLeast(1),
                        true
                    ).asImageBitmap()
                } else {
                    bmp.asImageBitmap()
                }
            } catch (_: Exception) {
                null
            }
        }
        val ambientColors = rawArt?.let { extractAmbientColors(it) }
        val pbState = controller.playbackState
        val durationMs = (metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L)
        val posMs = pbState?.let(::positionNow) ?: 0L

        _playback.value = MediaPlaybackData(
            title = title,
            artist = artist,
            packageName = controller.packageName,
            isPlaying = isPlaying(pbState),
            artBitmap = scaledArt,
            hasActiveSession = true,
            ambientColor1 = ambientColors?.first,
            ambientColor2 = ambientColors?.second,
            positionMs = posMs,
            durationMs = durationMs,
            speed = pbState?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            canSeek = canSeek(pbState),
            positionUpdateElapsedMs = SystemClock.elapsedRealtime()
        )
    }

    private fun extractAmbientColors(bitmap: Bitmap): Pair<Int, Int>? {
        return try {
            val tiny = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
            val hsv = FloatArray(3)
            var bestPrimaryScore = -1f
            var primaryColor = Color.rgb(110, 175, 255)
            var primaryHue = 210f
            var bestSecondaryScore = -1f
            var secondaryColor = Color.rgb(185, 130, 255)

            for (y in 0 until tiny.height) {
                for (x in 0 until tiny.width) {
                    val px = tiny.getPixel(x, y)
                    if (Color.alpha(px) < 160) continue
                    Color.colorToHSV(px, hsv)
                    val sat = hsv[1]
                    val bri = hsv[2]
                    if (bri < 0.14f) continue
                    val score = sat * 1.4f + bri * 0.5f
                    if (score > bestPrimaryScore) {
                        bestPrimaryScore = score
                        primaryColor = px
                        primaryHue = hsv[0]
                    }
                }
            }

            for (y in 0 until tiny.height) {
                for (x in 0 until tiny.width) {
                    val px = tiny.getPixel(x, y)
                    if (Color.alpha(px) < 160) continue
                    Color.colorToHSV(px, hsv)
                    val hueDiff = kotlin.math.abs(hsv[0] - primaryHue).let { d -> minOf(d, 360f - d) }
                    val score = hsv[1] * 1.1f + (hueDiff / 180f) * 0.9f + hsv[2] * 0.3f
                    if (hsv[2] >= 0.16f && score > bestSecondaryScore) {
                        bestSecondaryScore = score
                        secondaryColor = px
                    }
                }
            }
            if (tiny !== bitmap) tiny.recycle()

            fun brightenForGlass(c: Int): Int {
                Color.colorToHSV(c, hsv)
                hsv[1] = hsv[1].coerceIn(0.38f, 0.88f)
                hsv[2] = hsv[2].coerceIn(0.58f, 0.92f)
                return Color.HSVToColor(hsv)
            }
            brightenForGlass(primaryColor) to brightenForGlass(secondaryColor)
        } catch (_: Exception) {
            null
        }
    }

    fun togglePlayPause(context: Context, onLaunchApp: (String) -> Unit) {
        val ctrl = activeController
        if (ctrl == null) {
            openPlayerApp(context, onLaunchApp)
            return
        }
        try {
            if (_playback.value.isPlaying) {
                ctrl.transportControls.pause()
            } else {
                ctrl.transportControls.play()
            }
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    fun seekTo(positionMs: Long) {
        try {
            activeController?.transportControls?.seekTo(positionMs) ?: return
            // Odtwarzacz potwierdza po chwili, a do tego czasu linia wracałaby na stare miejsce.
            _playback.value = _playback.value.copy(positionMs = positionMs, positionUpdateElapsedMs = SystemClock.elapsedRealtime())
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    fun skipNext() {
        try {
            activeController?.transportControls?.skipToNext()
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    fun skipPrevious() {
        try {
            activeController?.transportControls?.skipToPrevious()
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    fun openPlayerApp(context: Context, onLaunchApp: (String) -> Unit) {
        val activePkg = _playback.value.packageName
        if (!activePkg.isNullOrBlank()) {
            onLaunchApp(activePkg)
            return
        }
        val pm = context.packageManager
        val preferred = listOf(
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "com.google.android.youtube",
            "com.aspiro.tidal"
        )
        val found = preferred.firstOrNull { pkg -> pm.getLaunchIntentForPackage(pkg) != null }
        if (found != null) {
            onLaunchApp(found)
            return
        }
        try {
            context.startActivity(
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            LiquidToast.show(context, str(R.string.no_active_player), Toast.LENGTH_SHORT)
        }
    }
}

data class CalendarEventItem(
    val id: Long,
    val title: String,
    val timeLabel: String,
    val isToday: Boolean,
    val isAllDay: Boolean,
    val startMs: Long = 0L,
    val endMs: Long = startMs
)

internal object CalendarDays {
    /**
     * Dni wydarzenia: pierwszy i ostatni. Całodniowe są zapisane w czasie UTC, więc liczone czasem telefonu
     * w Ameryce wypadałyby dzień za wcześnie. Koniec o północy nie zajmuje już następnego dnia.
     */
    fun span(beginMs: Long, endMs: Long, allDay: Boolean, zone: ZoneId): Pair<LocalDate, LocalDate> {
        val used = if (allDay) ZoneOffset.UTC else zone
        val first = Instant.ofEpochMilli(beginMs).atZone(used).toLocalDate()
        val last = Instant.ofEpochMilli(maxOf(beginMs, endMs - 1L)).atZone(used).toLocalDate()
        return first to last
    }
}

object CalendarHub {
    private val _eventDays = MutableStateFlow<Set<LocalDate>>(emptySet())
    /** Wszystkie dni z wydarzeniami w bieżącym miesiącu, także te, które już minęły. */
    val eventDays: StateFlow<Set<LocalDate>> = _eventDays.asStateFlow()

    private val _events = MutableStateFlow<List<CalendarEventItem>>(emptyList())
    val events: StateFlow<List<CalendarEventItem>> = _events.asStateFlow()

    private val _todayEvents = MutableStateFlow<List<CalendarEventItem>>(emptyList())
    /** Wszystkie dzisiejsze, także te, które już się skończyły. */
    val todayEvents: StateFlow<List<CalendarEventItem>> = _todayEvents.asStateFlow()

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED

    suspend fun refreshEvents(context: Context) = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) {
            _events.value = emptyList()
            _todayEvents.value = emptyList()
            _eventDays.value = emptySet()
            return@withContext
        }

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val nowMs = System.currentTimeMillis()
        // Dzień zapasu z obu stron: całodniowe wydarzenia zaczynają się o północy UTC, a nie tutejszej.
        val monthStart = today.withDayOfMonth(1)
        val fromMs = monthStart.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = maxOf(monthStart.plusMonths(1), today.plusDays(31)).plusDays(1)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, fromMs)
        ContentUris.appendId(uriBuilder, endMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY
        )

        val tomorrow = today.plusDays(1)
        val plLocale = AppText.locale
        val timeFmt = DateTimeFormatter.ofPattern(AppText.timePattern(), plLocale)
        val dayFmt = DateTimeFormatter.ofPattern("EEE " + AppText.timePattern(), plLocale)
        val dayShortFmt = DateTimeFormatter.ofPattern(AppText.datePattern("EEE d.MM"), plLocale)

        val list = mutableListOf<CalendarEventItem>()
        val todays = mutableListOf<CalendarEventItem>()
        val days = mutableSetOf<LocalDate>()
        try {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                // Kalendarze odznaczone w aplikacji kalendarza mają być ukryte także tutaj.
                "${CalendarContract.Instances.VISIBLE} = 1",
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_ID)
                val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)

                while (cursor.moveToNext()) {
                    val eventId = if (idIdx >= 0) cursor.getLong(idIdx) else list.size.toLong()
                    val title = if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty().trim() else ""
                    val begin = if (beginIdx >= 0) cursor.getLong(beginIdx) else 0L
                    val end = if (endIdx >= 0) cursor.getLong(endIdx) else begin
                    val allDay = if (allDayIdx >= 0) cursor.getInt(allDayIdx) == 1 else false

                    if (title.isEmpty()) continue
                    val (startDate, lastDate) = CalendarDays.span(begin, end, allDay, zone)
                    var day = startDate
                    while (day <= lastDate && day < monthStart.plusMonths(1)) {
                        if (day >= monthStart) days.add(day)
                        day = day.plusDays(1)
                    }
                    val over = if (allDay) lastDate < today else end <= nowMs
                    val touchesToday = today in startDate..lastDate
                    if (!touchesToday && (over || list.size >= 20)) continue

                    val startZdt = Instant.ofEpochMilli(begin).atZone(zone)
                    val isToday = startDate <= today
                    val label = when {
                        startDate < today && !allDay && lastDate == today ->
                            str(R.string.until_time, Instant.ofEpochMilli(end).atZone(zone).format(timeFmt))
                        startDate < today -> str(R.string.all_day)
                        allDay && isToday -> str(R.string.all_day)
                        allDay && startDate == tomorrow -> str(R.string.tomorrow)
                        allDay -> startDate.format(dayShortFmt)
                        isToday -> startZdt.format(timeFmt)
                        startDate == tomorrow -> str(R.string.tomorrow_2, startZdt.format(timeFmt))
                        else -> startZdt.format(dayFmt)
                    }

                    val item = CalendarEventItem(
                        id = eventId * 31L + begin,
                        title = title,
                        timeLabel = label,
                        isToday = isToday,
                        isAllDay = allDay,
                        startMs = begin,
                        endMs = end
                    )
                    if (touchesToday) todays.add(item)
                    if (!over && list.size < 20) list.add(item)
                }
            }
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }

        _events.value = list
        _todayEvents.value = todays
        _eventDays.value = days
    }

    fun openCalendarApp(context: Context) {
        try {
            val uri = ContentUris.withAppendedId(
                Uri.parse("content://com.android.calendar/time"),
                System.currentTimeMillis()
            )
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            LiquidToast.show(context, str(R.string.could_not_open_calendar), Toast.LENGTH_SHORT)
        }
    }
}

enum class TimerMode(@StringRes private val labelRes: Int) {
    TIMER(R.string.timer),
    STOPWATCH(R.string.stopwatch),
    POMODORO(R.string.pomodoro);

    val label: String get() = str(labelRes)
}

data class TimerState(
    val mode: TimerMode = TimerMode.TIMER,
    val totalSeconds: Int = 300,
    val remainingSeconds: Int = 300,
    val elapsedSeconds: Int = 0,
    val isRunning: Boolean = false,
    val isFinished: Boolean = false,
    val pomodoroIsBreak: Boolean = false,
    val pomodoroSessions: Int = 0
)

object TimerHub {
    private const val POMODORO_WORK_SEC = 25 * 60
    private const val POMODORO_BREAK_SEC = 5 * 60

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(TimerState())
    val state: StateFlow<TimerState> = _state.asStateFlow()

    private var tickJob: Job? = null
    private var endElapsedMs: Long = 0L
    private var stopwatchBaseElapsedMs: Long = 0L

    fun setMode(context: Context, mode: TimerMode) {
        if (_state.value.mode == mode) return
        TimerAlarm.cancel(context)
        tickJob?.cancel()
        tickJob = null
        _state.value = when (mode) {
            TimerMode.TIMER -> TimerState(
                mode = TimerMode.TIMER,
                totalSeconds = 300,
                remainingSeconds = 300
            )
            TimerMode.STOPWATCH -> TimerState(
                mode = TimerMode.STOPWATCH,
                totalSeconds = 60,
                remainingSeconds = 0,
                elapsedSeconds = 0
            )
            TimerMode.POMODORO -> TimerState(
                mode = TimerMode.POMODORO,
                totalSeconds = POMODORO_WORK_SEC,
                remainingSeconds = POMODORO_WORK_SEC,
                pomodoroIsBreak = false,
                pomodoroSessions = _state.value.pomodoroSessions
            )
        }
    }

    fun cycleMode(context: Context) {
        val entries = TimerMode.entries
        val nextIdx = (entries.indexOf(_state.value.mode) + 1) % entries.size
        setMode(context, entries[nextIdx])
    }

    fun addSeconds(context: Context, deltaSec: Int) {
        val current = _state.value
        if (current.mode == TimerMode.STOPWATCH) return
        val baseRemaining = if (current.isFinished) 0 else current.remainingSeconds
        // Odejmowanie nie kończy odliczania i nie schodzi poniżej minuty, chyba że zostało już mniej.
        val lowest = minOf(60, baseRemaining).coerceAtLeast(if (deltaSec > 0) 0 else 1)
        val newRemaining = (baseRemaining + deltaSec).coerceIn(lowest, 99 * 60 + 59)
        val newTotal = if (current.isRunning) {
            maxOf(current.totalSeconds, newRemaining)
        } else {
            newRemaining.coerceAtLeast(60)
        }
        if (current.isRunning) {
            endElapsedMs = SystemClock.elapsedRealtime() + newRemaining * 1000L
        }
        _state.value = current.copy(
            totalSeconds = newTotal,
            remainingSeconds = newRemaining,
            isFinished = false
        )
        TimerAlarm.hush(context)
        if (current.isRunning) TimerAlarm.set(context, endElapsedMs, _state.value)
    }

    fun togglePomodoroPhase(context: Context) {
        val cur = _state.value
        if (cur.mode != TimerMode.POMODORO) return
        TimerAlarm.cancel(context)
        tickJob?.cancel()
        tickJob = null
        val nextIsBreak = !cur.pomodoroIsBreak
        val dur = if (nextIsBreak) POMODORO_BREAK_SEC else POMODORO_WORK_SEC
        _state.value = cur.copy(
            totalSeconds = dur,
            remainingSeconds = dur,
            isRunning = false,
            isFinished = false,
            pomodoroIsBreak = nextIsBreak
        )
    }

    fun toggleStartPause(context: Context) {
        val current = _state.value
        if (current.isRunning) {
            tickJob?.cancel()
            tickJob = null
            _state.value = current.copy(isRunning = false)
            TimerAlarm.cancel(context)
            return
        }

        val appCtx = context.applicationContext
        if (current.mode == TimerMode.STOPWATCH) {
            stopwatchBaseElapsedMs = SystemClock.elapsedRealtime() - current.elapsedSeconds * 1000L
            _state.value = current.copy(isRunning = true, isFinished = false)
            tickJob?.cancel()
            tickJob = scope.launch {
                while (true) {
                    val elapsedSec = ((SystemClock.elapsedRealtime() - stopwatchBaseElapsedMs) / 1000L)
                        .toInt()
                        .coerceAtLeast(0)
                    if (_state.value.elapsedSeconds != elapsedSec) {
                        _state.value = _state.value.copy(elapsedSeconds = elapsedSec)
                    }
                    delay(LiveTicks.untilNextSecond(SystemClock.elapsedRealtime() - stopwatchBaseElapsedMs))
                }
            }
            return
        }

        val startSeconds = when {
            current.remainingSeconds > 0 && !current.isFinished -> current.remainingSeconds
            current.mode == TimerMode.POMODORO -> if (current.pomodoroIsBreak) POMODORO_BREAK_SEC else POMODORO_WORK_SEC
            current.totalSeconds > 0 -> current.totalSeconds
            else -> 60
        }
        val total = maxOf(current.totalSeconds, startSeconds)
        endElapsedMs = SystemClock.elapsedRealtime() + startSeconds * 1000L
        _state.value = current.copy(
            totalSeconds = total,
            remainingSeconds = startSeconds,
            isRunning = true,
            isFinished = false
        )
        TimerAlarm.hush(appCtx)
        TimerAlarm.askToNotify(context)
        TimerAlarm.set(appCtx, endElapsedMs, _state.value)
        countDown(appCtx)
    }

    /** Odliczanie przerwane zamknięciem launchera przez system wraca tam, gdzie powinno teraz być. */
    fun restore(context: Context) {
        if (_state.value.isRunning) return
        val (end, saved) = TimerAlarm.saved(context) ?: return
        endElapsedMs = end
        _state.value = saved.copy(isRunning = true)
        countDown(context.applicationContext)
    }

    /** Alarm systemu. Zwykle budzi drzemiący licznik, a gdy launchera nie było, najpierw odtwarza stan. */
    fun onAlarm(context: Context) {
        restore(context)
        if (_state.value.isRunning && _state.value.mode != TimerMode.STOPWATCH) finish(context)
    }

    private fun finish(context: Context) {
        tickJob?.cancel()
        tickJob = null
        TimerAlarm.cancel(context)
        val now = _state.value
        val message = if (now.mode == TimerMode.POMODORO) {
            val completedWork = !now.pomodoroIsBreak
            val next = if (completedWork) POMODORO_BREAK_SEC else POMODORO_WORK_SEC
            _state.value = now.copy(
                totalSeconds = next,
                remainingSeconds = next,
                isRunning = false,
                isFinished = false,
                pomodoroIsBreak = completedWork,
                pomodoroSessions = now.pomodoroSessions + if (completedWork) 1 else 0
            )
            if (completedWork) str(R.string.pomodoro_done_time_for_a_5) else str(R.string.break_is_over_ready_for_the)
        } else {
            _state.value = now.copy(remainingSeconds = 0, isRunning = false, isFinished = true)
            str(R.string.timer_finished)
        }
        TimerAlarm.ring(context, message)
        notifyFinished(context, message)
    }

    private fun countDown(appCtx: Context) {
        tickJob?.cancel()
        tickJob = scope.launch {
            while (true) {
                val leftMs = endElapsedMs - SystemClock.elapsedRealtime()
                if (leftMs <= 0L) {
                    finish(appCtx)
                    break
                }
                val leftSec = ((leftMs + 999L) / 1000L).toInt()
                if (_state.value.remainingSeconds != leftSec) {
                    _state.value = _state.value.copy(remainingSeconds = leftSec)
                }
                // Do najbliższej zmiany pokazywanej sekundy (reszta 0 znaczy pełną sekundę).
                delay((leftMs - 1L) % 1000L + 1L)
            }
        }
    }

    /** Od godziny w górę także z godzinami, bo stoper pokazywałby „125:03”. */
    fun clock(seconds: Int): String =
        if (seconds >= 3600) String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
        else String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)

    /** Poziom wody w tej chwili, co do milisekundy, a nie co sekundę jak napis. */
    internal fun level(nowMs: Long = SystemClock.elapsedRealtime()): Float {
        val t = _state.value
        return TimerLevel.of(
            t,
            leftMs = if (t.isRunning) endElapsedMs - nowMs else t.remainingSeconds * 1000L,
            elapsedMs = if (t.isRunning) nowMs - stopwatchBaseElapsedMs else t.elapsedSeconds * 1000L
        )
    }

    fun reset(context: Context) {
        TimerAlarm.cancel(context)
        TimerAlarm.hush(context)
        tickJob?.cancel()
        tickJob = null
        val cur = _state.value
        _state.value = when (cur.mode) {
            TimerMode.TIMER -> TimerState(
                mode = TimerMode.TIMER,
                totalSeconds = 300,
                remainingSeconds = 300
            )
            TimerMode.STOPWATCH -> TimerState(
                mode = TimerMode.STOPWATCH,
                totalSeconds = 60,
                remainingSeconds = 0,
                elapsedSeconds = 0
            )
            TimerMode.POMODORO -> {
                val dur = if (cur.pomodoroIsBreak) POMODORO_BREAK_SEC else POMODORO_WORK_SEC
                cur.copy(
                    totalSeconds = dur,
                    remainingSeconds = dur,
                    isRunning = false,
                    isFinished = false
                )
            }
        }
    }

    private fun notifyFinished(context: Context, message: String) {
        try {
            LiquidToast.show(context, message, Toast.LENGTH_LONG)
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 220, 120, 220, 120, 300), -1)
            )
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }
}

object QuickControlsHub {
    private val _isTorchOn = MutableStateFlow(false)
    val isTorchOn: StateFlow<Boolean> = _isTorchOn.asStateFlow()

    private val _ringerMode = MutableStateFlow(AudioManager.RINGER_MODE_NORMAL)
    val ringerMode: StateFlow<Int> = _ringerMode.asStateFlow()

    private var backFlashCameraId: String? = null
    private var torchRegistered = false

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == backFlashCameraId || backFlashCameraId == null) {
                _isTorchOn.value = enabled
            }
        }
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext
        refreshRingerMode(appCtx)
        refreshRadios(appCtx)
        if (torchRegistered) return
        try {
            val cm = appCtx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
            backFlashCameraId = findFlashCameraId(cm)
            cm.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
            torchRegistered = true
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    private fun findFlashCameraId(cm: CameraManager): String? {
        return try {
            val ids = cm.cameraIdList
            ids.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            } ?: ids.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: Exception) {
            null
        }
    }

    fun toggleTorch(context: Context) {
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
            val camId = backFlashCameraId ?: findFlashCameraId(cm).also { backFlashCameraId = it }
            if (camId == null) {
                LiquidToast.show(context, str(R.string.no_flash_on_this_device), Toast.LENGTH_SHORT)
                return
            }
            val next = !_isTorchOn.value
            cm.setTorchMode(camId, next)
            _isTorchOn.value = next
        } catch (_: Exception) {
            LiquidToast.show(context, str(R.string.could_not_toggle_the_flashlight), Toast.LENGTH_SHORT)
        }
    }

    private val _wifiOn = MutableStateFlow(false)
    val wifiOn: StateFlow<Boolean> = _wifiOn.asStateFlow()

    private val _bluetoothOn = MutableStateFlow(false)
    val bluetoothOn: StateFlow<Boolean> = _bluetoothOn.asStateFlow()

    @SuppressLint("MissingPermission")
    fun refreshRadios(context: Context) {
        try {
            val network = context.getSystemService(ConnectivityManager::class.java)
            _wifiOn.value = network?.getNetworkCapabilities(network.activeNetwork)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            _bluetoothOn.value = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    fun refreshRingerMode(context: Context) {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            _ringerMode.value = am.ringerMode
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    fun cycleRingerMode(context: Context) {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val nextMode = when (am.ringerMode) {
                AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
                // Pełna cisza wymaga zgody na „Nie przeszkadzać”. Bez niej kafelek utykał na wibracjach.
                AudioManager.RINGER_MODE_VIBRATE ->
                    if (context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true) {
                        AudioManager.RINGER_MODE_SILENT
                    } else {
                        AudioManager.RINGER_MODE_NORMAL
                    }
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            am.ringerMode = nextMode
            _ringerMode.value = am.ringerMode
        } catch (_: SecurityException) {
            // If Android blocks silent mode due to DND policy, fallback to vibrate or sound settings
            try {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am != null && am.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                    am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    _ringerMode.value = am.ringerMode
                    return
                }
            } catch (e: Exception) {
                Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
            }
            LiquidToast.show(context, str(R.string.opening_sound_settings), Toast.LENGTH_SHORT)
            try {
                context.startActivity(
                    Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
            }
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }

    fun openInternetPanel(context: Context) {
        try {
            val intent = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
            }
        }
    }

    fun openBluetoothSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
    }
}
