package app.nivert.launcher

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/** Skąd ramka bierze zdjęcia: album bez limitu i folder wskazany w telefonie. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "pl")
class PhotoSourcesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    private fun photo(name: String, w: Int = 60, h: Int = 40): File = File(context.cacheDir, name).also { f ->
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    @Test fun albumHasNoLimit() = runBlocking {
        val saved = PhotoWidgetHub.savePhotosFromUris(context, List(30) { Uri.fromFile(photo("z$it.jpg")) })
        assertEquals(30, saved.toSet().size)
        assertEquals(saved, PhotoWidgetHub.existing(context, saved + "nie_ma.jpg"))
        PhotoWidgetHub.deletePhotos(context, saved.take(1))
        assertEquals(saved.drop(1), PhotoWidgetHub.existing(context, saved))
    }

    @Test fun photosAreScaledAndTurnedLikeTheCameraSaid() = runBlocking {
        val f = photo("pion.jpg", 2_000, 1_000)
        ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString()); saveAttributes() }
        val name = PhotoWidgetHub.savePhotosFromUris(context, listOf(Uri.fromFile(f))).single()
        val b = PhotoWidgetHub.loadPhoto(context, name)!!.asAndroidBitmap()
        assertEquals("480x960", "${b.width}x${b.height}")
    }

    @Test fun orderIsRandomButStays() {
        val first = PhotoFolder.mix(emptyList(), List(100) { "$it" }, Random(1))
        assertTrue(first != List(100) { "$it" })
        assertEquals(first, PhotoFolder.mix(first, List(100) { "$it" }, Random(2)))
        val later = PhotoFolder.mix(first, List(99) { "$it" } + "nowe1" + "nowe2", Random(3))
        assertEquals(101, later.toSet().size)
        assertEquals("reszta w tej samej kolejności", first - "99", later - setOf("nowe1", "nowe2"))
    }

    @Test fun folderIsReadWithSubfoldersOnlyForPictures() = runBlocking {
        Robolectric.buildContentProvider(FakeFiles::class.java).create(ProviderInfo().apply {
            authority = AUTHORITY; exported = true; grantUriPermissions = true
        })
        val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "primary:DCIM/Camera").toString()
        assertEquals("Camera", PhotoFolder.name(tree))
        PhotoFolder.refresh(context, tree)
        val ids = PhotoFolder.content.value!!.files!!.map { DocumentsContract.getDocumentId(Uri.parse(it)) }
        assertEquals(setOf("a.jpg", "b.heic", "lato/c.png"), ids.toSet())
        val gone = DocumentsContract.buildTreeDocumentUri("nie.ma", "x:y").toString()
        PhotoFolder.refresh(context, gone)
        assertEquals("niedostępny folder jest pusty, a nie wieczne czekanie", emptyList<String>(), PhotoFolder.content.value!!.files)
    }

    class FakeFiles : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor {
            val dir = DocumentsContract.Document.MIME_TYPE_DIR
            val rows = if (DocumentsContract.getDocumentId(uri) == "lato") listOf(listOf("lato/c.png", "image/png", "c.png"))
            else listOf(
                listOf("a.jpg", "image/jpeg", "a.jpg"), listOf("b.heic", "image/heic", "b.heic"), listOf("film.mp4", "video/mp4", "film.mp4"),
                listOf(".mini", dir, ".mini"), listOf("lato", dir, "lato"), listOf(".x.jpg", "image/jpeg", ".x.jpg")
            )
            return MatrixCursor(p).apply { rows.forEach { addRow(it) } }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, v: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    }

    private companion object { const val AUTHORITY = "test.pliki" }

    @Test fun settingsCountPhotosFromTheChosenSource() {
        val tree = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:DCIM/Camera").toString()
        val album = LauncherSettings(photoWidgetFiles = List(12) { "$it.jpg" })
        val folder = album.copy(photoWidgetFolder = tree)
        val found = PhotoFolder.Content(tree, List(412) { "$it" })
        assertEquals("12", photoSourceValue(album, found))
        assertEquals("412", photoSourceValue(folder, found))
        assertEquals("folder jeszcze się czyta", "Camera", photoSourceValue(folder, PhotoFolder.Content(tree, null)))
        assertNull(photoSourceValue(LauncherSettings(), null))
    }
}
