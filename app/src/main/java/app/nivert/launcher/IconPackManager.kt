package app.nivert.launcher

import android.util.Log
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.text.Collator
import java.util.Locale

data class InstalledIconPack(
    val packageName: String,
    val label: String
)

data class LoadedIconPack(
    val packageName: String,
    val resources: Resources,
    val componentMap: Map<String, String>,
    val packageFallbackMap: Map<String, String>,
    val allDrawables: List<String>
)

object IconPackManager {
    private val packCache = mutableMapOf<String, LoadedIconPack>()
    private val themeActions = listOf(
        "org.adw.launcher.THEMES",
        "com.novalauncher.THEME",
        "com.anddoes.launcher.THEME",
        "com.gau.go.launcherex.theme",
        "com.teslacoilsw.launcher.THEME",
        "org.adw.launcher.icons.ACTION_PICK_ICON"
    )

    fun clearCache() {
        synchronized(packCache) {
            packCache.clear()
        }
    }

    suspend fun discoverIconPacks(context: Context): List<InstalledIconPack> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val found = LinkedHashMap<String, InstalledIconPack>()
        val collator = Collator.getInstance(Locale.forLanguageTag("pl-PL"))

        for (action in themeActions) {
            try {
                val intent = Intent(action)
                val resolves = pm.queryIntentActivities(intent, 0)
                for (ri in resolves) {
                    val pkgName = ri.activityInfo?.packageName ?: continue
                    if (pkgName == context.packageName || pkgName in found) continue
                    val label = try {
                        ri.loadLabel(pm).toString().ifBlank { pkgName.substringAfterLast('.') }
                    } catch (_: Exception) {
                        pkgName.substringAfterLast('.')
                    }
                    found[pkgName] = InstalledIconPack(packageName = pkgName, label = label)
                }
            } catch (e: Exception) {
                Log.w("Nivert/IconPack", "Nieoczekiwany błąd operacji", e)
            }
        }

        found.values.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    suspend fun loadIconPack(context: Context, packPackage: String): LoadedIconPack? = withContext(Dispatchers.IO) {
        if (packPackage.isBlank()) return@withContext null
        synchronized(packCache) {
            packCache[packPackage]?.let { return@withContext it }
        }

        try {
            val res = context.packageManager.getResourcesForApplication(packPackage)
            val compMap = HashMap<String, String>(512)
            val pkgFallback = HashMap<String, String>(256)
            val drawablesOrdered = LinkedHashSet<String>(512)

            val xmlResId = res.getIdentifier("appfilter", "xml", packPackage)
            if (xmlResId != 0) {
                val parser = res.getXml(xmlResId)
                try {
                    parseAppFilter(parser, compMap, pkgFallback, drawablesOrdered)
                } finally {
                    parser.close()
                }
            } else {
                try {
                    res.assets.open("appfilter.xml").use { stream ->
                        val factory = XmlPullParserFactory.newInstance()
                        factory.isNamespaceAware = false
                        val parser = factory.newPullParser()
                        parser.setInput(stream, "UTF-8")
                        parseAppFilter(parser, compMap, pkgFallback, drawablesOrdered)
                    }
                } catch (e: Exception) {
                    Log.w("Nivert/IconPack", "Nieoczekiwany błąd operacji", e)
                }
            }

            val loaded = LoadedIconPack(
                packageName = packPackage,
                resources = res,
                componentMap = compMap,
                packageFallbackMap = pkgFallback,
                allDrawables = drawablesOrdered.sorted()
            )
            synchronized(packCache) {
                packCache[packPackage] = loaded
            }
            loaded
        } catch (_: Exception) {
            null
        }
    }

    private fun parseAppFilter(
        parser: XmlPullParser,
        compMap: MutableMap<String, String>,
        pkgFallback: MutableMap<String, String>,
        drawables: MutableSet<String>
    ) {
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val comp = parser.getAttributeValue(null, "component")
                val drawable = parser.getAttributeValue(null, "drawable")?.trim()
                if (!drawable.isNullOrEmpty() && !drawable.startsWith("@")) {
                    drawables.add(drawable)
                    if (!comp.isNullOrEmpty()) {
                        val cleaned = comp
                            .removePrefix("ComponentInfo{")
                            .removeSuffix("}")
                            .trim()
                        val slashIdx = cleaned.indexOf('/')
                        if (slashIdx > 0 && slashIdx < cleaned.length - 1) {
                            val pkgPart = cleaned.substring(0, slashIdx).lowercase(Locale.ROOT)
                            val clsRaw = cleaned.substring(slashIdx + 1)
                            val clsFull = if (clsRaw.startsWith(".")) "$pkgPart$clsRaw" else clsRaw
                            val keyExact = "$pkgPart/${clsFull.lowercase(Locale.ROOT)}"
                            compMap[keyExact] = drawable
                            if (pkgPart !in pkgFallback) {
                                pkgFallback[pkgPart] = drawable
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
    }

    fun loadDrawableByName(pack: LoadedIconPack, drawableName: String): Drawable? {
        if (drawableName.isBlank()) return null
        return try {
            var resId = pack.resources.getIdentifier(drawableName, "drawable", pack.packageName)
            if (resId == 0) {
                resId = pack.resources.getIdentifier(drawableName, "mipmap", pack.packageName)
            }
            if (resId == 0) return null
            ResourcesCompat.getDrawable(pack.resources, resId, null)
        } catch (_: Exception) {
            null
        }
    }

    fun loadIconForApp(
        pack: LoadedIconPack,
        packageName: String,
        activityClassName: String
    ): Drawable? {
        val pkgLower = packageName.lowercase(Locale.ROOT)
        val fullCls = if (activityClassName.startsWith(".")) {
            "$packageName$activityClassName"
        } else {
            activityClassName
        }.lowercase(Locale.ROOT)

        val exactKey = "$pkgLower/$fullCls"
        val drawableName = pack.componentMap[exactKey]
            ?: pack.packageFallbackMap[pkgLower]
            ?: return null
        return loadDrawableByName(pack, drawableName)
    }

    private fun customIconsDir(context: Context): File =
        File(context.applicationContext.filesDir, "custom_icons").apply { mkdirs() }

    suspend fun saveCustomIconFromUri(
        context: Context,
        packageName: String,
        uri: Uri
    ): String? = withContext(Dispatchers.IO) {
        try {
            val cr = context.applicationContext.contentResolver
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            if (rawW <= 0 || rawH <= 0) return@withContext null

            var sample = 1
            while ((rawW / sample) > 512 || (rawH / sample) > 512) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = cr.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return@withContext null

            val side = minOf(decoded.width, decoded.height).coerceAtLeast(1)
            val xOff = ((decoded.width - side) / 2).coerceAtLeast(0)
            val yOff = ((decoded.height - side) / 2).coerceAtLeast(0)
            val cropped = Bitmap.createBitmap(decoded, xOff, yOff, side, side)
            val scaled = Bitmap.createScaledBitmap(cropped, 192, 192, true)
            if (cropped !== decoded) cropped.recycle()
            if (scaled !== cropped && decoded !== scaled) decoded.recycle()

            val fileName = "icon_${packageName.hashCode().toUInt()}_${System.currentTimeMillis() % 100_000}.png"
            val outFile = File(customIconsDir(context), fileName)
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.PNG, 95, fos)
                fos.flush()
            }
            scaled.recycle()
            fileName
        } catch (_: Exception) {
            null
        }
    }

    fun loadCustomIconDrawable(context: Context, fileName: String?): Drawable? {
        if (fileName.isNullOrBlank()) return null
        return try {
            val file = File(customIconsDir(context), fileName)
            if (!file.exists()) return null
            val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return null
            BitmapDrawable(context.resources, bmp)
        } catch (_: Exception) {
            null
        }
    }

    fun deleteCustomIconFile(context: Context, fileName: String?) {
        if (fileName.isNullOrBlank()) return
        try {
            val file = File(customIconsDir(context), fileName)
            if (file.exists()) file.delete()
        } catch (e: Exception) {
            Log.w("Nivert/IconPack", "Nieoczekiwany błąd operacji", e)
        }
    }
}
