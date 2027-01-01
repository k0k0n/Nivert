package app.nivert.launcher

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.os.Looper
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import java.time.Duration

/** Zmiana utworu tak, jak zgłaszają ją odtwarzacze: najpierw sam tytuł, a okładka chwilę później. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xhdpi")
class CoverChangeTest {
    @get:Rule val rule = createEmptyComposeRule()

    private lateinit var activity: ComponentActivity
    private lateinit var player: MediaController

    @Before fun startPlayer() {
        rule.mainClock.autoAdvance = false
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        Settings.Secure.putString(
            activity.contentResolver, "enabled_notification_listeners",
            ComponentName(activity, NivertNotificationListener::class.java).flattenToString()
        )
        player = MediaController(activity, MediaSession(activity, "test").sessionToken)
        shadowOf(player).setPackageName("app.player")
        shadowOf(activity.getSystemService(MediaSessionManager::class.java)).addController(player)
        LauncherShown.show()
    }

    @After fun stopPlayer() {
        MediaHub.unbind()
        LauncherShown.hide()
    }

    private fun track(title: String, cover: Int?) = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).apply {
        if (cover != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(cover) })
    }.build()

    private fun report(title: String, cover: Int?) = track(title, cover).let {
        shadowOf(player).setMetadata(it)
        shadowOf(player).executeOnMetadataChanged(it)
    }

    private fun frames(n: Int) = repeat(n) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun draw(view: View): Bitmap {
        val reader = ImageReader.newInstance(view.width, view.height, PixelFormat.RGBA_8888, 1, HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_CPU_READ_OFTEN)
        val node = RenderNode("karta").apply { setPosition(0, 0, view.width, view.height) }
        view.draw(node.beginRecording())
        node.endRecording()
        HardwareRenderer().run { setSurface(reader.surface); setContentRoot(node); createRenderRequest().setWaitForPresent(true).syncAndDraw(); destroy() }
        return reader.acquireLatestImage().use { image ->
            val plane = image.planes[0]
            Bitmap.createBitmap(plane.rowStride / plane.pixelStride, view.height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(plane.buffer) }
        }
    }

    /** Ile pikseli okładki jest czerwonych, a ile niebieskich. */
    private fun colours(): Pair<Int, Int> {
        val shot = draw(activity.window.decorView)
        var red = 0
        var blue = 0
        for (y in 20 until 280 step 10) for (x in 20 until 280 step 10) shot.getPixel(x, y).let {
            if (Color.red(it) > 200 && Color.blue(it) < 60) red++
            if (Color.blue(it) > 200 && Color.red(it) < 60) blue++
        }
        return red to blue
    }

    private fun show(change: PhotoChange) {
        activity.setContent {
            val media by MediaHub.playback.collectAsState()
            Box(Modifier.size(360.dp, 150.dp)) {
                MusicWideWidget(media, remember { MusicPlace() }, change, hasNotificationAccess = true, isEditMode = false, {}, {}, {}, isLiveActive = false)
            }
        }
        frames(5)
    }

    @Test fun coverArrivingAfterTheTitleStillChangesWithTheEffect() {
        shadowOf(player).setMetadata(track("Pierwszy", Color.RED))
        MediaHub.bind(activity)
        show(PhotoChange.PAGE)
        val (before, _) = colours()
        assertTrue("okładka na karcie: $before", before > 400)

        report("Drugi", null)
        frames(12)
        assertEquals("Drugi", MediaHub.playback.value.title)
        assertEquals("bez mignięcia pustą ramką", before, colours().first)

        report("Drugi", Color.BLUE)
        val seen = (1..30).map { frames(4); colours() }
        assertTrue("obie okładki naraz: $seen", seen.any { it.first > 60 && it.second > 60 })
        assertEquals("na końcu sama nowa: $seen", 0, seen.last().first)
        assertTrue(seen.last().second > 400)
    }

    @Test fun trackWithoutCoverLosesTheOldOne() {
        shadowOf(player).setMetadata(track("Pierwszy", Color.RED))
        MediaHub.bind(activity)
        report("Bez okładki", null)
        assertNotNull(MediaHub.playback.value.artBitmap)
        // Kolejne zgłoszenia tego samego utworu nie przedłużają czekania.
        repeat(4) { frames(50); report("Bez okładki", null) }
        assertNull(MediaHub.playback.value.artBitmap)
        assertNull(MediaHub.playback.value.ambientColor1)
        assertEquals("Bez okładki", MediaHub.playback.value.title)
    }

    @Test fun coverOfAnotherPlayerIsNotKept() {
        val old = MediaPlaybackData(title = "A", packageName = "app.a", hasActiveSession = true, artBitmap = coverOf(Color.RED))
        assertNull(MediaPlaybackData(title = "B", packageName = "app.b", hasActiveSession = true).keepingArtOf(old).artBitmap)
        assertNull(MediaPlaybackData().keepingArtOf(old).artBitmap)
        assertNotNull(MediaPlaybackData(title = "B", packageName = "app.a", hasActiveSession = true).keepingArtOf(old).artBitmap)
    }

    private fun coverOf(color: Int) = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.asImageBitmap()
}
