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
import java.time.LocalDateTime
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
) {
    /** Przy zmianie utworu odtwarzacz podaje najpierw sam tytuł, a okładkę chwilę później. Do tego czasu zostaje poprzednia. */
    internal fun keepingArtOf(before: MediaPlaybackData): MediaPlaybackData =
        if (artBitmap != null || before.artBitmap == null || !hasActiveSession || packageName != before.packageName) this
        else copy(artBitmap = before.artBitmap, ambientColor1 = before.ambientColor1, ambientColor2 = before.ambientColor2)
}

internal object MediaClock {
    /** Odtwarzacz podaje miejsce w utworze z chwili [reportedAtMs], czasem sprzed kilku minut. */
    fun position(reportedMs: Long, reportedAtMs: Long, speed: Float, playing: Boolean, nowMs: Long): Long {
        val passed = if (playing && reportedAtMs > 0L) (nowMs - reportedAtMs).coerceAtLeast(0L) else 0L
        return (reportedMs + (passed * speed).toLong()).coerceAtLeast(0L)
    }

    /** Transmisje na żywo nie mają końca, a odtwarzacze wpisują wtedy setki godzin. Zero znaczy: długość nieznana. */
    fun duration(reportedMs: Long): Long = if (reportedMs in 1..LONGEST_MS) reportedMs else 0L

    // Audiobook w jednym pliku potrafi mieć kilkadziesiąt godzin.
    private const val LONGEST_MS = 100 * 3_600_000L
}

object MediaHub {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _playback = MutableStateFlow(MediaPlaybackData())
    val playback: StateFlow<MediaPlaybackData> = _playback.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaSessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var isBound = false
    /** Odtwarzacz zmienił coś, gdy pulpitu nie było widać. */
    private var missed = false

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            syncFromController(activeController)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (!LauncherShown.isShown) {
                missed = true
                return
            }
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
        if (controller != null && !LauncherShown.isShown) {
            missed = true
            return
        }
        missed = false
        publish(if (controller == null) MediaPlaybackData() else read(controller))
    }

    /** Utwór naprawdę nie ma okładki: poprzednia znika. */
    private val dropArt = Runnable {
        _playback.value = _playback.value.copy(artBitmap = null, ambientColor1 = null, ambientColor2 = null)
    }

    private fun publish(fresh: MediaPlaybackData) {
        val before = _playback.value
        val next = fresh.keepingArtOf(before)
        val isWaiting = next !== fresh
        // Kolejne zgłoszenia tego samego utworu nie przedłużają czekania.
        if (!isWaiting || fresh.title != before.title || !mainHandler.hasCallbacks(dropArt)) {
            mainHandler.removeCallbacks(dropArt)
            if (isWaiting) mainHandler.postDelayed(dropArt, ART_WAIT_MS)
        }
        _playback.value = next
    }

    private const val ART_WAIT_MS = 2_500L

    /** Pulpit znów widać. Okładka jest duża, więc czyta się ją poza głównym wątkiem, żeby nie zabrała pierwszych klatek. */
    fun catchUp() {
        val controller = activeController ?: return
        if (!missed) return
        missed = false
        val before = _playback.value
        scope.launch {
            val fresh = try {
                read(controller)
            } catch (e: Exception) {
                Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
                return@launch
            }
            mainHandler.post {
                if (controller !== activeController) return@post
                // Odtwarzacz zdążył zgłosić coś nowszego.
                if (_playback.value === before) publish(fresh) else syncFromController(controller)
            }
        }
    }

    private fun read(controller: MediaController): MediaPlaybackData {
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
        val durationMs = MediaClock.duration(metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L)
        val posMs = pbState?.let(::positionNow) ?: 0L

        return MediaPlaybackData(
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

/** Wydarzenie z kalendarza telefonu, razem z dniami, na których leży. */
internal data class CalendarEntry(
    val eventId: Long,
    val title: String,
    val place: String,
    val startMs: Long,
    val endMs: Long,
    val isAllDay: Boolean,
    /** Kolor z aplikacji kalendarza. */
    val color: Int,
    val firstDay: LocalDate,
    val lastDay: LocalDate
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

    /** Wydarzenia kolejnych dni od [first] do [last]. Kilkudniowe jest w każdym ze swoich dni, a całodniowe są na początku. */
    fun byDay(entries: List<CalendarEntry>, first: LocalDate, last: LocalDate): Map<LocalDate, List<CalendarEntry>> {
        val days = mutableMapOf<LocalDate, MutableList<CalendarEntry>>()
        for (e in entries) {
            var day = maxOf(e.firstDay, first)
            while (day <= minOf(e.lastDay, last)) {
                days.getOrPut(day) { mutableListOf() }.add(e)
                day = day.plusDays(1)
            }
        }
        return days.mapValues { (_, list) -> list.sortedWith(compareByDescending<CalendarEntry> { it.isAllDay }.thenBy { it.startMs }) }
    }

    /** Godziny wydarzenia widziane z danego dnia, bo może zaczynać się dzień wcześniej albo trwać dłużej. */
    fun hours(e: CalendarEntry, day: LocalDate, zone: ZoneId): String {
        fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().let { clockText(it.hour * 60 + it.minute) }
        return when {
            e.isAllDay || e.firstDay < day && e.lastDay > day -> str(R.string.all_day)
            e.firstDay < day -> str(R.string.until_time, at(e.endMs))
            e.lastDay > day -> str(R.string.from_time, at(e.startMs))
            e.endMs <= e.startMs -> at(e.startMs)
            else -> "${at(e.startMs)}–${at(e.endMs)}"
        }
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
        val monthStart = today.withDayOfMonth(1)
        val monthEnd = monthStart.plusMonths(1).minusDays(1)

        val tomorrow = today.plusDays(1)
        val plLocale = AppText.locale
        val timeFmt = DateTimeFormatter.ofPattern(AppText.timePattern(), plLocale)
        val dayFmt = DateTimeFormatter.ofPattern("EEE " + AppText.timePattern(), plLocale)
        val dayShortFmt = DateTimeFormatter.ofPattern(AppText.datePattern("EEE d.MM"), plLocale)

        val entries = read(context, monthStart, maxOf(monthEnd, today.plusDays(30)), zone)
        val list = mutableListOf<CalendarEventItem>()
        val todays = mutableListOf<CalendarEventItem>()
        for (e in entries) {
            val over = if (e.isAllDay) e.lastDay < today else e.endMs <= nowMs
            val touchesToday = today in e.firstDay..e.lastDay
            if (!touchesToday && (over || list.size >= 20)) continue

            val startDate = e.firstDay
            val startZdt = Instant.ofEpochMilli(e.startMs).atZone(zone)
            val isToday = startDate <= today
            val label = when {
                startDate < today && !e.isAllDay && e.lastDay == today ->
                    str(R.string.until_time, Instant.ofEpochMilli(e.endMs).atZone(zone).format(timeFmt))
                startDate < today -> str(R.string.all_day)
                e.isAllDay && isToday -> str(R.string.all_day)
                e.isAllDay && startDate == tomorrow -> str(R.string.tomorrow)
                e.isAllDay -> startDate.format(dayShortFmt)
                isToday -> startZdt.format(timeFmt)
                startDate == tomorrow -> str(R.string.tomorrow_2, startZdt.format(timeFmt))
                else -> startZdt.format(dayFmt)
            }

            val item = CalendarEventItem(
                id = e.eventId * 31L + e.startMs,
                title = e.title,
                timeLabel = label,
                isToday = isToday,
                isAllDay = e.isAllDay,
                startMs = e.startMs,
                endMs = e.endMs
            )
            if (touchesToday) todays.add(item)
            if (!over && list.size < 20) list.add(item)
        }

        _events.value = list
        _todayEvents.value = todays
        _eventDays.value = CalendarDays.byDay(entries, monthStart, monthEnd).keys
    }

    /** Wydarzenia każdego dnia od [first] do [last]. Dni bez wydarzeń nie ma w mapie. */
    internal suspend fun between(context: Context, first: LocalDate, last: LocalDate): Map<LocalDate, List<CalendarEntry>> = withContext(Dispatchers.IO) {
        if (hasPermission(context)) CalendarDays.byDay(read(context, first, last, ZoneId.systemDefault()), first, last) else emptyMap()
    }

    private fun read(context: Context, first: LocalDate, last: LocalDate, zone: ZoneId): List<CalendarEntry> {
        // Dzień zapasu z obu stron: całodniowe wydarzenia zaczynają się o północy UTC, a nie tutejszej.
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri, first.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        ContentUris.appendId(uri, last.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli())
        val found = mutableListOf<CalendarEntry>()
        try {
            context.contentResolver.query(
                uri.build(),
                arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                    CalendarContract.Instances.EVENT_LOCATION,
                    CalendarContract.Instances.DISPLAY_COLOR
                ),
                // Kalendarze odznaczone w aplikacji kalendarza mają być ukryte także tutaj.
                "${CalendarContract.Instances.VISIBLE} = 1",
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val title = cursor.getString(1).orEmpty().trim()
                    if (title.isEmpty()) continue
                    val begin = cursor.getLong(2)
                    val end = if (cursor.isNull(3)) begin else cursor.getLong(3)
                    val allDay = cursor.getInt(4) == 1
                    val (firstDay, lastDay) = CalendarDays.span(begin, end, allDay, zone)
                    found.add(
                        CalendarEntry(cursor.getLong(0), title, cursor.getString(5).orEmpty().trim(), begin, end, allDay, cursor.getInt(6), firstDay, lastDay)
                    )
                }
            }
        } catch (e: Exception) {
            Log.w("Nivert/ExtraHubs", "Nieoczekiwany błąd operacji", e)
        }
        return found
    }

    internal fun openDay(context: Context, day: LocalDate) = open(
        context,
        Intent(
            Intent.ACTION_VIEW,
            ContentUris.withAppendedId(Uri.parse("content://com.android.calendar/time"), day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        )
    )

    internal fun openEvent(context: Context, event: CalendarEntry) = open(
        context,
        Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.eventId))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.startMs)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.endMs)
    )

    /** Nowe wydarzenie w aplikacji kalendarza, z wpisanym dniem. Dzisiaj zaczyna się o najbliższej pełnej godzinie. */
    internal fun addEvent(context: Context, day: LocalDate) {
        val now = LocalDateTime.now()
        val start = day.atTime(if (day == now.toLocalDate()) minOf(now.hour + 1, 23) else 9, 0)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        open(
            context,
            Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 3_600_000L)
        )
    }

    private fun open(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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

    /** Czas nastawiony światłem. Działa tylko, gdy minutnik nie odlicza. */
    fun setMinutes(context: Context, minutes: Int) {
        val current = _state.value
        if (current.mode != TimerMode.TIMER || current.isRunning) return
        val seconds = minutes.coerceIn(1, TimerLevel.FULL_MIN) * 60
        if (current.remainingSeconds == seconds && current.totalSeconds == seconds) return
        TimerAlarm.hush(context)
        _state.value = current.copy(totalSeconds = seconds, remainingSeconds = seconds, isFinished = false)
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
                    LauncherShown.await()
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
                // Sekund nikt nie widzi, więc licznik śpi do powrotu na pulpit albo do końca odliczania.
                LauncherShown.await((endElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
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

    /** Miejsce światła w tej chwili, co do milisekundy, a nie co sekundę jak napis. */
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
