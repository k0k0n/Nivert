package app.nivert.launcher

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceHolder
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.exp

/**
 * To samo zdjęcie z głębią na ekranie blokady. Launcher tam nie sięga, więc rysuje je ruchoma tapeta.
 * Rusza się tylko na zablokowanym telefonie. Na pulpicie stoi, bo tam ruchem zajmuje się launcher.
 */
class LockWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = PhotoEngine()

    private inner class PhotoEngine : Engine(), SensorEventListener, Choreographer.FrameCallback {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val sensors = getSystemService(SensorManager::class.java)
        private val sensor = sensors?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        private val lean = PhoneLean()
        private val tilt = mutableStateOf(TiltState())
        private var target = TiltState()
        /** Zapas zdjęcia za brzegiem ekranu: pełny na blokadzie, zero na pulpicie, więc tam leży równo z warstwami launchera. */
        private var room = 1f
        private val motion = DepthMotion(tilt) { room }
        private var photo: DepthPhoto? = null
        private var size = Size.Zero
        private var awake = false
        private var moving = false
        private var last = 0L
        private val matrix = Matrix()
        private val bent = BentPhoto()

        private val unlocked = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = follow()
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            ContextCompat.registerReceiver(this@LockWallpaper, unlocked, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
            scope.launch {
                DepthWallpaper.changes.collectLatest {
                    photo = DepthWallpaper.forLock(this@LockWallpaper)
                    notifyColorsChanged()
                    paint()
                }
            }
        }

        override fun onDestroy() {
            unregisterReceiver(unlocked)
            sleep()
            scope.cancel()
            photo = null
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            awake = visible
            if (visible) {
                room = if (locked()) 1f else 0f
                follow()
                paint()
            } else sleep()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            size = Size(width.toFloat(), height.toFloat())
            paint()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) = paint()

        /** Kolory zdjęcia: od nich zależy, czy zegar systemu jest jasny, czy ciemny. */
        override fun onComputeColors(): WallpaperColors? = photo?.smallBack?.let(WallpaperColors::fromBitmap)

        private fun locked() = isPreview || getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

        /** Czujnik działa tylko, gdy widać blokadę. Oszczędzanie baterii i wyłączone animacje zostawiają zdjęcie nieruchome. */
        private fun follow() {
            val saver = getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
            if (awake && locked() && !saver && motionAllowed() && DepthWallpaper.chosen(this@LockWallpaper) != WallpaperDepth.STILL) {
                lean.reset()
                sensor?.let { sensors?.registerListener(this, it, TiltRest.SENSOR_PERIOD_US) }
            } else {
                sensors?.unregisterListener(this)
                target = TiltState()
                move()
            }
        }

        private fun sleep() {
            sensors?.unregisterListener(this)
            Choreographer.getInstance().removeFrameCallback(this)
            moving = false
            target = TiltState()
            tilt.value = TiltState()
        }

        override fun onSensorChanged(event: SensorEvent) {
            target = lean.read(event.values) ?: return
            if (TiltRest.shouldWake(target.x, target.y, tilt.value.x, tilt.value.y)) move()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        private fun move() {
            if (moving || !awake) return
            moving = true
            last = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }

        override fun doFrame(now: Long) {
            if (!awake) { moving = false; return }
            val step = if (last == 0L) 1f / 60f else ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            val part = 1f - exp(-step * 15f)
            val at = tilt.value
            tilt.value = TiltState(at.x + (target.x - at.x) * part, at.y + (target.y - at.y) * part)
            val wanted = if (locked()) 1f else 0f
            room += (wanted - room) * (1f - exp(-step * 9f))
            val done = TiltRest.isSettled(target.x, target.y, tilt.value.x, tilt.value.y) && kotlin.math.abs(wanted - room) < 0.002f
            if (done) {
                room = wanted
                moving = false
            }
            paint()
            if (!done) Choreographer.getInstance().postFrameCallback(this)
        }

        private fun paint() {
            if (size.minDimension < 1f || !surfaceHolder.surface.isValid) return
            val canvas: Canvas = try {
                surfaceHolder.lockHardwareCanvas()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Ekran tapety zajęty", e)
                return
            } ?: return
            try {
                canvas.drawColor(EMPTY)
                photo?.let { canvas.drawDepth(it, motion, size, Density(this@LockWallpaper), matrix, bent) }
            } finally {
                surfaceHolder.unlockCanvasAndPost(canvas)
            }
        }
    }

    companion object {
        private const val TAG = "Nivert/Blokada"
        private val EMPTY = Color.rgb(16, 20, 28)

        /** Zdjęcie w obu warstwach. Na ekranie o innych proporcjach zakrywa go od środka. */
        internal fun Canvas.drawDepth(photo: DepthPhoto, motion: DepthMotion, size: Size, density: Density, matrix: Matrix, bent: BentPhoto = BentPhoto()) {
            val screen = Size(maxOf(size.width, size.height * photo.back.width / photo.back.height), size.height)
            save()
            translate((size.width - screen.width) / 2f, 0f)
            val front = motion.front(size, density)
            bent.draw(this, photo, screen, motion.back(size, density), front)
            photo.front?.let { photoLayer(it, screen, front, matrix) }
            restore()
        }

        /** Ruchoma tapeta Niverta leży na pulpicie, czyli przed Androidem 14 także na blokadzie. */
        internal fun onHome(context: Context): Boolean = try {
            WallpaperManager.getInstance(context).wallpaperInfo?.packageName == context.packageName
        } catch (e: Exception) {
            Log.w(TAG, "Nie da się sprawdzić tapety", e)
            false
        }

        internal fun onLock(context: Context): Boolean = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val manager = WallpaperManager.getInstance(context)
                // Blokada bez własnej tapety pokazuje tę z pulpitu.
                manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.packageName == context.packageName ||
                    manager.getWallpaperId(WallpaperManager.FLAG_LOCK) < 0 && onHome(context)
            } else onHome(context)
        } catch (e: Exception) {
            Log.w(TAG, "Nie da się sprawdzić tapety", e)
            false
        }

        /** Tapetę ustawia sam użytkownik w oknie systemu. Aplikacja nie może zrobić tego za niego. */
        internal fun openPreview(context: Context) {
            openSystemActivity(
                context,
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, LockWallpaper::class.java))
            )
        }
    }
}
