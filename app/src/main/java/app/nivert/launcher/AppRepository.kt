package app.nivert.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import android.graphics.BitmapFactory
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class AppShortcutItem(
    val id: String,
    val packageName: String,
    val label: String,
    val shortcutInfo: ShortcutInfo
)

object AppRepository {
    private const val ICON_SIZE_PX = 192
    private const val ICON_CACHE_ENGINE_VER = 35
    private const val LOG_TAG = "AppRepository"

    /**
     * Wczytuje aplikacje z ikonami. W pamięci trzymany jest tylko wariant ikony potrzebny dla [iconStyle]
     * (kolor, ciemny albo glif) — pozostałe pola AppInfo wskazują na ten sam obraz. Na dysku (cache)
     * zapisywane są wszystkie trzy warianty, więc zmiana stylu to tylko szybkie przeładowanie z cache.
     */
    suspend fun loadInstalledApps(
        context: Context,
        iconPackPackage: String? = null,
        appCustomizations: Map<String, AppCustomization> = emptyMap(),
        iconStyle: IconStyle = IconStyle.COLOR,
        keepCustomIcons: Boolean = false,
        priorityPackages: Set<String> = emptySet(),
        onPriorityReady: (suspend (List<AppInfo>) -> Unit)? = null
    ): List<AppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val collator = Collator.getInstance(Locale.forLanguageTag("pl-PL"))

        val globalPack = if (!iconPackPackage.isNullOrBlank()) {
            IconPackManager.loadIconPack(context, iconPackPackage)
        } else {
            null
        }
        val overridePacks = HashMap<String, LoadedIconPack>()
        for (cust in appCustomizations.values) {
            val packPkg = cust.iconPackPackage
            if (!packPkg.isNullOrBlank() && packPkg !in overridePacks) {
                val loaded = if (packPkg == globalPack?.packageName) {
                    globalPack
                } else {
                    IconPackManager.loadIconPack(context, packPkg)
                }
                if (loaded != null) {
                    overridePacks[packPkg] = loaded
                }
            }
        }

        val cacheDir = File(context.applicationContext.cacheDir, "icon_cache_v$ICON_CACHE_ENGINE_VER").apply {
            mkdirs()
        }
        val activeCacheKeys = HashSet<String>(128)

        fun loadSingleApp(resolveInfo: android.content.pm.ResolveInfo): AppInfo {
            val pkg = resolveInfo.activityInfo.packageName
            val actName = resolveInfo.activityInfo.name ?: ""
            val sysLabel = resolveInfo.loadLabel(pm).toString()
            val cust = appCustomizations[pkg]
            val effectiveLabel = cust?.customLabel?.trim()?.takeIf { it.isNotEmpty() } ?: sysLabel

            val pkgInfo = try {
                pm.getPackageInfo(pkg, 0)
            } catch (_: Exception) {
                null
            }
            val installTime = pkgInfo?.firstInstallTime ?: 0L
            val lastUpdate = pkgInfo?.lastUpdateTime ?: 0L
            val pkgVersion = pkgInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L

            val customIconFile = cust?.customIconFileName
            val customPackPkg = cust?.iconPackPackage
            val customDrawableName = cust?.iconDrawableName
            val iconSourceSig = "${iconPackPackage.orEmpty()}|${customIconFile.orEmpty()}|${customPackPkg.orEmpty()}|${customDrawableName.orEmpty()}"
            val cacheKey = "${pkg.hashCode().toUInt()}_${lastUpdate}_${pkgVersion}_${iconSourceSig.hashCode().toUInt()}"
            activeCacheKeys.add(cacheKey)

            // Motyw barwi ikony, ale ustawione ręcznie zostają w swoich kolorach.
            val keepsOwnIcon = keepCustomIcons &&
                (!customIconFile.isNullOrBlank() || (!customPackPkg.isNullOrBlank() && !customDrawableName.isNullOrBlank()))
            val appIconStyle = if (keepsOwnIcon) IconStyle.COLOR else iconStyle
            val cached = readCachedIcons(cacheDir, cacheKey, appIconStyle)
            val category = resolveCategory(resolveInfo.activityInfo.applicationInfo, pkg, sysLabel)

            if (cached != null) {
                return AppInfo(
                    packageName = pkg,
                    label = effectiveLabel,
                    colorIcon = cached.icon,
                    darkIcon = cached.icon,
                    monoIcon = cached.icon,
                    isMonoGlyph = cached.isMonoGlyph,
                    isAlphaMaskGlyph = cached.isAlphaMaskGlyph,
                    category = category,
                    firstInstallTime = installTime,
                    systemLabel = sysLabel,
                    keepsOwnIcon = keepsOwnIcon
                )
            }

            val customDrawable: Drawable? = when {
                !customIconFile.isNullOrBlank() ->
                    IconPackManager.loadCustomIconDrawable(context, customIconFile)
                !customPackPkg.isNullOrBlank() && !customDrawableName.isNullOrBlank() ->
                    overridePacks[customPackPkg]?.let { pack ->
                        IconPackManager.loadDrawableByName(pack, customDrawableName)
                    }
                globalPack != null ->
                    IconPackManager.loadIconForApp(globalPack, pkg, actName)
                else -> null
            }
            val rawDrawable = customDrawable ?: resolveInfo.loadIcon(pm)

            val colorBitmap = IconRendering.color(rawDrawable, ICON_SIZE_PX)
            val darkBitmap = IconRendering.dark(rawDrawable, colorBitmap, ICON_SIZE_PX)
            val (monoBitmap, isMono, isAlphaMask) = IconRendering.glyph(rawDrawable, colorBitmap, ICON_SIZE_PX)
            writeCachedIcons(cacheDir, cacheKey, colorBitmap, darkBitmap, monoBitmap, isMono, isAlphaMask)
            val keptBitmap = when (IconVariants.variantFor(appIconStyle, isMono)) {
                IconVariant.COLOR -> colorBitmap
                IconVariant.DARK -> darkBitmap
                IconVariant.GLYPH -> monoBitmap
            }
            val keptIcon = keptBitmap.asImageBitmap()
            if (colorBitmap !== keptBitmap) colorBitmap.recycle()
            if (darkBitmap !== keptBitmap) darkBitmap.recycle()
            if (monoBitmap !== keptBitmap) monoBitmap.recycle()

            return AppInfo(
                packageName = pkg,
                label = effectiveLabel,
                colorIcon = keptIcon,
                darkIcon = keptIcon,
                monoIcon = keptIcon,
                isMonoGlyph = isMono,
                isAlphaMaskGlyph = isAlphaMask,
                category = category,
                firstInstallTime = installTime,
                systemLabel = sysLabel,
                keepsOwnIcon = keepsOwnIcon
            )
        }

        val allResolves = pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }

        val result = if (priorityPackages.isNotEmpty() && onPriorityReady != null) {
            val (priorityResolves, restResolves) = allResolves.partition {
                it.activityInfo.packageName in priorityPackages
            }
            val priorityApps = priorityResolves.map(::loadSingleApp)
            if (priorityApps.isNotEmpty()) {
                onPriorityReady(priorityApps.sortedWith { a, b -> collator.compare(a.label, b.label) })
            }
            val restApps = restResolves.map(::loadSingleApp)
            (priorityApps + restApps).sortedWith { a, b -> collator.compare(a.label, b.label) }
        } else {
            allResolves.map(::loadSingleApp)
                .sortedWith { a, b -> collator.compare(a.label, b.label) }
        }

        pruneStaleIconCache(cacheDir, activeCacheKeys)
        result
    }

    suspend fun loadAppShortcuts(
        context: Context,
        packageName: String
    ): List<AppShortcutItem> = withContext(Dispatchers.IO) {
        try {
            val launcherApps = context.getSystemService(LauncherApps::class.java)
                ?: return@withContext emptyList()
            if (!launcherApps.hasShortcutHostPermission()) return@withContext emptyList()

            val query = LauncherApps.ShortcutQuery().apply {
                setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
                )
                setPackage(packageName)
            }
            val list = launcherApps.getShortcuts(query, Process.myUserHandle()).orEmpty()
            list.filter { it.isEnabled }
                .take(4)
                .mapNotNull { info ->
                    val title = info.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                        ?: info.longLabel?.toString()?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    AppShortcutItem(
                        id = info.id,
                        packageName = info.`package`,
                        label = title,
                        shortcutInfo = info
                    )
                }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun launchShortcut(context: Context, shortcut: AppShortcutItem): Boolean {
        return try {
            val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return false
            launcherApps.startShortcut(shortcut.shortcutInfo, null, null)
            true
        } catch (_: Exception) {
            false
        }
    }

    private data class CachedIcon(
        val icon: ImageBitmap,
        val isMonoGlyph: Boolean,
        val isAlphaMaskGlyph: Boolean
    )

    /** Dekoduje z cache tylko jeden wariant ikony — ten, którego używa aktywny styl. */
    private fun readCachedIcons(cacheDir: File, key: String, iconStyle: IconStyle): CachedIcon? {
        return try {
            val metaFile = File(cacheDir, "${key}_m")
            if (!metaFile.exists()) return null
            val meta = metaFile.readBytes()
            if (meta.size < 2) return null
            val isMono = meta[0] == 1.toByte()
            val suffix = when (IconVariants.variantFor(iconStyle, isMono)) {
                IconVariant.COLOR -> "c"
                IconVariant.DARK -> "d"
                IconVariant.GLYPH -> "g"
            }
            val bmp = BitmapFactory.decodeFile(File(cacheDir, "${key}_$suffix.png").absolutePath) ?: return null
            CachedIcon(
                icon = bmp.asImageBitmap(),
                isMonoGlyph = isMono,
                isAlphaMaskGlyph = meta[1] == 1.toByte()
            )
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Nie udało się odczytać ikony z cache ($key)", e)
            null
        }
    }

    private fun writeCachedIcons(
        cacheDir: File,
        key: String,
        colorBmp: Bitmap,
        darkBmp: Bitmap,
        monoBmp: Bitmap,
        isMono: Boolean,
        isAlphaMask: Boolean
    ) {
        try {
            FileOutputStream(File(cacheDir, "${key}_c.png")).use { colorBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileOutputStream(File(cacheDir, "${key}_d.png")).use { darkBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileOutputStream(File(cacheDir, "${key}_g.png")).use { monoBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            File(cacheDir, "${key}_m").writeBytes(
                byteArrayOf(if (isMono) 1 else 0, if (isAlphaMask) 1 else 0)
            )
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Nie udało się zapisać ikon do cache ($key)", e)
        }
    }

    private fun pruneStaleIconCache(cacheDir: File, activeKeys: Set<String>) {
        try {
            val filesList = cacheDir.listFiles() ?: return
            if (filesList.size < activeKeys.size * 4 + 40) return
            for (f in filesList) {
                val baseKey = f.name
                    .removeSuffix("_c.png")
                    .removeSuffix("_d.png")
                    .removeSuffix("_g.png")
                    .removeSuffix("_m")
                if (baseKey !in activeKeys) {
                    f.delete()
                }
            }
        } catch (e: Exception) {
            Log.w("Nivert/AppRepo", "Nieoczekiwany błąd operacji", e)
        }
    }

    private fun resolveCategory(appInfo: ApplicationInfo, pkg: String, label: String): String {
        val text = "${pkg.lowercase()} ${label.lowercase()}"

        if (listOf(
                "whatsapp", "messaging", "dialer", "contacts", "signal", "telegram",
                "messenger", "orca", "teams", "slack", "discord", "gmail", "outlook",
                "mail", "telefon", "wiadomo", "viber"
            ).any { it in text }
        ) {
            return "Komunikacja"
        }

        if (listOf(
                "bank", "revolut", "paypal", "wallet", "blik", "mbank", "pkobp", "iko",
                "mojeing", "ingbank", "santander", "pekao", "millennium", "alior", "allegro", "olx",
                "vinted", "inpost", "biedronka", "lidl", "rossmann", "zabka", "żabka",
                "amazon", "temu", "empik", "zalando", "kaufland", "payback", "shop"
            ).any { it in text }
        ) {
            return "Finanse i Zakupy"
        }

        if (listOf(
                "maps", "waze", "yanosik", "jakdojade", "uber", "bolt", "booking",
                "airbnb", "koleo", "ryanair", "skyscanner", "orlen", "autopay",
                "skycash", "mpay", "freenow", "komoot", "strava"
            ).any { it in text }
        ) {
            return "Mapy i Podróże"
        }

        if (listOf(
                "camera", "photos", "gallery", "galeria", "aparat", "zdjęcia",
                "lightroom", "snapseed", "capcut", "canva", "vsco"
            ).any { it in text }
        ) {
            return "Foto i Wideo"
        }

        if (listOf(
                "spotify", "youtube", "netflix", "tidal", "music", "podcast",
                "disney", "primevideo", "hbo", "max", "canal", "player", "soundcloud",
                "audible", "storytel", "empikgo"
            ).any { it in text }
        ) {
            return "Media i Audio"
        }

        if (listOf(
                "instagram", "facebook", "katana", "tiktok", "musically", "twitter",
                "reddit", "linkedin", "snapchat", "threads", "pinterest", "wykop"
            ).any { it in text }
        ) {
            return "Społeczność"
        }

        if (listOf(
                "settings", "ustawienia", "chrome", "firefox", "brave", "opera", "edge",
                "calculator", "kalkulator", "deskclock", "zegar", "calendar", "kalendarz",
                "files", "pliki", "drive", "dysk", "keep", "docs", "sheets", "notes",
                "notatki", "authenticator", "bitwarden", "1password", "keepass", "vpn",
                "chatgpt", "openai", "gemini", "copilot", "claude", "weather", "pogoda",
                "translate", "tłumacz", "mobywatel"
            ).any { it in text }
        ) {
            return "Narzędzia"
        }

        return when (appInfo.category) {
            ApplicationInfo.CATEGORY_GAME -> "Gry"
            ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO -> "Media i Audio"
            ApplicationInfo.CATEGORY_IMAGE -> "Foto i Wideo"
            ApplicationInfo.CATEGORY_SOCIAL -> "Społeczność"
            ApplicationInfo.CATEGORY_MAPS -> "Mapy i Podróże"
            ApplicationInfo.CATEGORY_PRODUCTIVITY, ApplicationInfo.CATEGORY_NEWS -> "Narzędzia"
            else -> "Inne"
        }
    }
}
