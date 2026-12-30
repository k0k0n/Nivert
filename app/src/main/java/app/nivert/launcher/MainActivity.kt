package app.nivert.launcher

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Bundle
import android.os.PowerManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.Lifecycle

class MainActivity : ComponentActivity() {
    private val launcherViewModel: LauncherViewModel by viewModels()
    private val homePressTrigger = mutableIntStateOf(0)
    private val returnFromAppTrigger = mutableIntStateOf(0)
    private val runUpdateTrigger = mutableIntStateOf(0)
    private val showNewsTrigger = mutableIntStateOf(0)
    private val openTasksTrigger = mutableIntStateOf(0)
    private val windowFocusTrigger = mutableIntStateOf(0)
    private val homeEntrance = HomeEntrance()
    private var leftToExternalApp: Boolean = false
    /** Aktualizacje obcych widżetów przychodzą paczką; czekają, aż pulpit narysuje się po powrocie. */
    private val startWidgetUpdates = Runnable { NativeWidgetHostManager.startListening(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        NativeWidgetHostManager.ensureHost(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        if (OtaHub.asksForUpdate(intent)) {
            runUpdateTrigger.intValue += 1
        }
        // Odtworzona aktywność ma dalej tę samą intencję, a okno było już otwarte.
        if (savedInstanceState == null && OtaHub.asksForNews(intent)) showNewsTrigger.intValue += 1
        if (savedInstanceState == null && TaskReminders.asksForTasks(intent)) openTasksTrigger.intValue += 1

        homeEntrance.uncovered = { hasWindowFocus() && !isLocked() }
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))

        setContent {
            StartScreen(
                homePressTrigger = homePressTrigger,
                returnFromAppTrigger = returnFromAppTrigger,
                runUpdateTrigger = runUpdateTrigger.intValue,
                showNewsTrigger = showNewsTrigger.intValue,
                openTasksTrigger = openTasksTrigger.intValue,
                windowFocusTrigger = windowFocusTrigger,
                homeEntrance = homeEntrance,
                launcherViewModel = launcherViewModel,
                onLaunchApp = { packageName ->
                    launchPackage(packageName)
                }
            )
        }
    }

    override fun onDestroy() {
        unregisterReceiver(screenOff)
        super.onDestroy()
    }

    /** Szybkie zgaszenie i odblokowanie nie zawsze zatrzymuje aktywność, więc samo onStop nie wystarcza. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && !hasWindowFocus() && isAsleep()) homeEntrance.onLeave(asleep = true)
        }
    }

    private fun isAsleep(): Boolean = getSystemService(PowerManager::class.java)?.isInteractive == false
    private fun isLocked(): Boolean = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    override fun onStart() {
        super.onStart()
        LauncherShown.show()
        if (leftToExternalApp) {
            homeEntrance.onReturn()
            window.decorView.postDelayed(startWidgetUpdates, AFTER_RETURN_MS)
        } else {
            startWidgetUpdates.run()
        }
    }

    override fun onResume() {
        super.onResume()
        if (homeEntrance.isPending) homeEntrance.onReturn()
        if (leftToExternalApp) {
            leftToExternalApp = false
            returnFromAppTrigger.intValue += 1
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            windowFocusTrigger.intValue += 1
        }
    }

    override fun onStop() {
        super.onStop()
        LauncherShown.hide()
        launcherViewModel.flushPendingSave()
        leftToExternalApp = true
        homeEntrance.onLeave(asleep = isAsleep() || isLocked())
        window.decorView.removeCallbacks(startWidgetUpdates)
        NativeWidgetHostManager.stopListening()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (NativeWidgetHostManager.handleActivityResult(requestCode, resultCode)) {
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Od razu, bo system już zwija aplikację i czeka na miejsce, w którym ma wylądować.
        GestureNavContract.reply(intent) { packageName ->
            val decor = window.decorView
            AppReturnTargets.find(packageName, decor.width.toFloat(), decor.height.toFloat())
        }
        setIntent(intent)
        if (OtaHub.asksForUpdate(intent)) {
            runUpdateTrigger.intValue += 1
        } else if (OtaHub.asksForNews(intent)) {
            showNewsTrigger.intValue += 1
        } else if (TaskReminders.asksForTasks(intent)) {
            openTasksTrigger.intValue += 1
        } else {
            homePressTrigger.intValue += 1
        }
    }

    /** Wszystko, co otwieramy z pulpitu, także z widżetów, pojawia się tak samo. */
    override fun startActivity(intent: Intent, options: Bundle?) {
        super.startActivity(intent, options ?: fadeIn())
    }

    /**
     * Aplikacja przenika się z pulpitem i nie rośnie. Własnych plików animacji system przy zmianie aplikacji nie przyjmuje,
     * a „powiększanie” od pełnego ekranu do pełnego ekranu zostawia z jego animacji samo przenikanie.
     */
    private fun fadeIn(): Bundle? {
        val decor = window?.decorView?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        return ActivityOptions.makeScaleUpAnimation(decor, 0, 0, decor.width, decor.height).toBundle()
    }

    private fun launchPackage(packageName: String) {
        if (PinnedShortcuts.isKey(packageName)) {
            if (!PinnedShortcuts.start(this, packageName, fadeIn())) {
                LiquidToast.show(this, str(if (PinnedShortcuts.canUse(this)) R.string.could_not_open_the_app else R.string.shortcuts_need_default), Toast.LENGTH_SHORT)
            }
            return
        }
        try {
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launchIntent)
            } else {
                LiquidToast.show(this, str(R.string.could_not_open_the_app), Toast.LENGTH_SHORT)
            }
        } catch (_: Exception) {
            try {
                val fallback = packageManager.getLaunchIntentForPackage(packageName)
                if (fallback != null) {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(fallback)
                }
            } catch (_: Exception) {
                LiquidToast.show(this, str(R.string.error_while_opening_the_app), Toast.LENGTH_SHORT)
            }
        }
    }
}
