package app.nivert.launcher

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageInfo
import android.content.pm.ShortcutInfo
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Looper
import android.os.UserHandle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLauncherApps
import java.lang.reflect.Proxy
import java.time.Duration

/** Skróty z innych aplikacji, np. strona dodana z przeglądarki. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "pl-w393dp-h851dp-xhdpi", shadows = [PinnedShortcutsTest.System::class])
class PinnedShortcutsTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val key = PinnedShortcuts.key(OWNER, ID)

    @Before fun start() {
        rule.mainClock.autoAdvance = false
        System.pinned = emptyList()
        System.host = true
        System.started = null
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = OWNER
            applicationInfo = ApplicationInfo().apply { packageName = OWNER; nonLocalizedLabel = "Przeglądarka" }
        })
    }

    private fun shortcut() = ShortcutInfo.Builder(context, ID).setShortLabel("RoadPartner").build().also {
        ShortcutInfo::class.java.getDeclaredField("mPackageName").apply { isAccessible = true }.set(it, OWNER)
    }

    private fun load() = runBlocking { AppRepository.loadInstalledApps(context) }

    /** Prośba, jaką system podaje oknu. Jej klasy są ukryte, więc powstaje przez odbicie. */
    private fun request(): LauncherApps.PinItemRequest {
        val inner = Class.forName("android.content.pm.IPinItemRequest")
        val answers = Proxy.newProxyInstance(inner.classLoader, arrayOf(inner)) { _, method, _ ->
            when (method.name) {
                "isValid" -> true
                "getShortcutInfo" -> shortcut()
                "accept" -> { System.pinned += shortcut(); true }
                else -> null
            }
        }
        return LauncherApps.PinItemRequest::class.java.getDeclaredConstructor(inner, Int::class.java).apply { isAccessible = true }
            .newInstance(answers, LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT)
    }

    private fun window() = Robolectric.buildActivity(
        PinShortcutActivity::class.java, Intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT).putExtra(LauncherApps.EXTRA_PIN_ITEM_REQUEST, request())
    ).setup().get().also { frames() }

    /** Zegar idzie ręcznie jak w innych testach ekranu, bo po nich sam nigdy się nie uspokaja. */
    private fun frames() = repeat(10) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun tap(text: String) {
        rule.onNode(hasText(text)).performClick()
        frames()
    }

    @Test
    fun systemFindsTheWindowForShortcuts() {
        val found = context.packageManager.queryIntentActivities(Intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT).setPackage(context.packageName), 0)
        assertEquals(PinShortcutActivity::class.java.name, found.single().activityInfo.name)
        assertTrue(found.single().activityInfo.exported)
    }

    @Test
    fun shortcutFromTheBrowserLandsOnTheHomeScreenAndLeaves() {
        val window = window()
        rule.onNode(hasText("RoadPartner")).assertExists()
        rule.onNode(hasText("Skrót z aplikacji Przeglądarka")).assertExists()
        tap("Dodaj")
        assertTrue(window.isFinishing)
        assertEquals(setOf(key), PinnedShortcuts.waiting(context))

        val app = load().single { it.packageName == key }
        assertEquals("RoadPartner", app.label)
        val state = TileGridEngine.syncInstalledApps(LauncherState(emptyList(), emptyList(), 1), listOf(app))
        assertEquals(key, state.items.single().packageName)
        PinnedShortcuts.placed(context, setOf(key))
        assertTrue(PinnedShortcuts.waiting(context).isEmpty())

        assertTrue(PinnedShortcuts.start(context, key, null))
        assertEquals("$OWNER $ID", System.started)
        assertTrue(PinnedShortcuts.remove(context, key))
        assertEquals(0, load().count { it.packageName == key })
    }

    @Test
    fun cancelAddsNothing() {
        val window = window()
        tap("Anuluj")
        assertTrue(window.isFinishing)
        assertTrue(System.pinned.isEmpty())
        assertTrue(PinnedShortcuts.waiting(context).isEmpty())
    }

    @Test
    fun windowOpenedWithoutARequestClosesItself() {
        assertTrue(Robolectric.buildActivity(PinShortcutActivity::class.java, Intent()).setup().get().isFinishing)
    }

    @Test
    fun keyKeepsTheOwnerAndAnyId() {
        assertTrue(PinnedShortcuts.isKey(key))
        assertFalse(PinnedShortcuts.isKey(OWNER))
        assertFalse(key.isDockFolderSlot())
        assertEquals(OWNER, PinnedShortcuts.packageOf(key))
        assertEquals("zwykła aplikacja bez zmian", OWNER, PinnedShortcuts.packageOf(OWNER))
        assertTrue("adres strony nie może rozbić klucza", key.count { it == '/' } == 1 && ' ' !in key)
    }

    /** Ktoś na chwilę ustawia inny ekran główny. System nie pokazuje wtedy skrótów, ale z układu nie mogą zniknąć. */
    @Test
    fun shortcutStaysWhenAnotherLauncherIsUsedForAWhile() {
        System.pinned = listOf(shortcut())
        assertEquals(1, load().count { it.packageName == key })
        System.host = false
        assertEquals("RoadPartner", load().single { it.packageName == key }.label)
        assertFalse(PinnedShortcuts.canUse(context))
        assertFalse(PinnedShortcuts.remove(context, key))
    }

    /** Skróty w Robolectric są tylko „dynamiczne”, więc przypięte prowadzi ta atrapa. */
    @Implements(LauncherApps::class)
    class System : ShadowLauncherApps() {
        @Implementation override fun hasShortcutHostPermission() = host
        @Implementation override fun getShortcuts(query: LauncherApps.ShortcutQuery, user: UserHandle): List<ShortcutInfo> = pinned
        @Implementation override fun pinShortcuts(owner: String, ids: List<String>, user: UserHandle) {
            pinned = pinned.filter { it.`package` != owner || it.id in ids }
        }
        @Implementation override fun startShortcut(owner: String, id: String, from: Rect?, options: Bundle?, user: UserHandle) { started = "$owner $id" }
        @Implementation fun getShortcutIconDrawable(info: ShortcutInfo, density: Int): Drawable = ColorDrawable(Color.RED)

        companion object {
            var pinned = emptyList<ShortcutInfo>()
            var host = true
            var started: String? = null
        }
    }

    private companion object {
        const val OWNER = "przyklad.przegladarka"
        const val ID = "https://strona.pl/start?a=1 b"
    }
}
