package app.nivert.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * Zdjęcia z folderu wskazanego w oknie systemu. Aplikacja widzi tylko ten folder, bez zgody na całą galerię,
 * i niczego z niego nie kopiuje.
 */
object PhotoFolder {
    /** [files] = null: jeszcze nie wiadomo, co jest w środku. */
    data class Content(val tree: String, val files: List<String>?)

    private val _content = MutableStateFlow<Content?>(null)
    val content: StateFlow<Content?> = _content.asStateFlow()

    /** Aparat to najczęstszy wybór, więc okno systemu otwiera się od razu w jego folderze. */
    val CAMERA: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:DCIM/Camera")

    fun name(tree: String): String =
        DocumentsContract.getTreeDocumentId(Uri.parse(tree)).substringAfter(':').substringAfterLast('/')

    fun keepAccess(context: Context, tree: Uri) =
        context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** Folder kopii zapasowej też ma swoją zgodę, więc oddajemy tylko tę do czytania zdjęć. */
    fun giveUpAccess(context: Context, tree: String) {
        if (_content.value?.tree == tree) _content.value = null
        if (tree == AutoBackupManager.loadStatus(context).folderUri) return
        try {
            context.contentResolver.releasePersistableUriPermission(Uri.parse(tree), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            Log.w("Nivert/Photos", "zgody na folder już nie było", e)
        }
    }

    /** Czyta folder od nowa: usunięte zdjęcia znikają, a nowe wpadają w losowe miejsca. */
    suspend fun refresh(context: Context, tree: String) {
        val before = _content.value?.takeIf { it.tree == tree }
        val time = SystemClock.elapsedRealtime()
        if (!before?.files.isNullOrEmpty() && time - read < AGAIN_MS) return
        read = time
        if (before == null) _content.value = Content(tree, null)
        val now = withContext(Dispatchers.IO) { find(context, Uri.parse(tree)) }
        // Ktoś w międzyczasie zmienił folder.
        if (_content.value?.tree != tree) return
        // Chwilowy błąd odczytu nie zabiera zdjęć, które już widać.
        if (now == null && !before?.files.isNullOrEmpty()) return
        _content.value = Content(tree, mix(before?.files.orEmpty(), now.orEmpty()))
    }

    /** Kolejność jest losowa, ale raz ustalona zostaje, więc każde zdjęcie wypada raz, zanim któreś się powtórzy. */
    internal fun mix(before: List<String>, now: List<String>, random: Random = Random.Default): List<String> {
        val there = now.toHashSet()
        val kept = before.filter { it in there }
        val known = kept.toHashSet()
        val new = now.filter { it !in known }.shuffled(random)
        if (kept.isEmpty() || new.isEmpty()) return kept + new
        val at = new.groupBy { random.nextInt(kept.size + 1) }
        return buildList(kept.size + new.size) {
            for (i in 0..kept.size) {
                at[i]?.let(::addAll)
                kept.getOrNull(i)?.let(::add)
            }
        }
    }

    /** Zdjęcia z folderu i jego podfolderów, bez ukrytych. Null: folderu nie da się przeczytać. */
    private fun find(context: Context, tree: Uri): List<String>? {
        val out = ArrayList<String>()
        val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree) to 0))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME)
        try {
            while (folders.isNotEmpty()) {
                val (folder, depth) = folders.removeFirst()
                context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder), columns, null, null, null)?.use {
                    while (it.moveToNext()) {
                        val id = it.getString(0) ?: continue
                        val type = it.getString(1).orEmpty()
                        if (it.getString(2).orEmpty().startsWith(".")) continue
                        if (type == Document.MIME_TYPE_DIR) { if (depth < DEPTH) folders += id to depth + 1 }
                        else if (type.startsWith("image/")) out += DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Dostawca plików może rzucić czymkolwiek: brak zgody, wyjęta karta, usunięty folder.
            Log.w("Nivert/Photos", "nie da się przeczytać folderu", e)
            return null
        }
        return out
    }

    private const val DEPTH = 3

    /** Duży folder czyta się chwilę, więc nie przy każdym powrocie na pulpit. */
    private const val AGAIN_MS = 2 * 60_000L
    private var read = 0L
}
