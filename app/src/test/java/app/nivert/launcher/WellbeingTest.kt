package app.nivert.launcher

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Cyfrowa równowaga bywa bez ikony na liście aplikacji, a wtedy zwykłe uruchomienie jej nie znajduje. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WellbeingTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    private fun opened(): Intent {
        WidgetAppLauncher.openDigitalWellbeing(context)
        return shadowOf(context).nextStartedActivity
    }

    @Test fun opensItsScreenWhenItHasNoIcon() {
        val pkg = "com.google.android.apps.wellbeing"
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ApplicationInfo().apply { packageName = pkg } })
        assertEquals("$pkg.settings.TopLevelSettingsActivity", opened().component?.className)
    }

    @Test fun opensTheScreenTheAppOffersToSettings() {
        val screen = ComponentName("com.oneplus.brickmode", "com.oneplus.brickmode.Any")
        shadowOf(context.packageManager).run {
            addOrUpdateActivity(ActivityInfo().apply { packageName = screen.packageName; name = screen.className; exported = true })
            addIntentFilterForActivity(screen, IntentFilter("com.android.settings.action.IA_SETTINGS"))
        }
        assertEquals(screen, opened().component)
    }

    @Test fun withoutItOpensPlainSettingsAndNeverThePermissionList() {
        assertEquals(Settings.ACTION_SETTINGS, opened().action)
    }
}
