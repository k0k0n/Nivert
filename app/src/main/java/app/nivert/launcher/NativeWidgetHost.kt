package app.nivert.launcher

import android.util.Log
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledAppWidgetInfo(
    val providerInfo: AppWidgetProviderInfo,
    val packageName: String,
    val appName: String,
    val widgetLabel: String,
    val suggestedSize: NativeWidgetSize,
    val iconBitmap: ImageBitmap?
)

/** Ramka obcego widżetu. Przytrzymanie i przeciąganie obsługuje [iconDrag] na polu, w którym widżet leży. */
class TouchBlockingWidgetFrame(context: Context) : FrameLayout(context) {
    var blockChildrenTouches: Boolean = false
    var lastWidthDp: Int = -1
    var lastHeightDp: Int = -1

    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean =
        blockChildrenTouches || super.onInterceptTouchEvent(ev)
}

object NativeWidgetHostManager {
    private const val HOST_ID = 0x4C4951
    const val REQUEST_CONFIGURE_APPWIDGET = 2602

    private var appWidgetHost: AppWidgetHost? = null
    private var isListening: Boolean = false
    private var pendingConfigureCallback: ((Boolean) -> Unit)? = null

    fun ensureHost(context: Context): AppWidgetHost {
        val existing = appWidgetHost
        if (existing != null) return existing
        val created = AppWidgetHost(context.applicationContext, HOST_ID)
        appWidgetHost = created
        return created
    }

    fun startListening(context: Context) {
        try {
            val host = ensureHost(context)
            if (!isListening) {
                host.startListening()
                isListening = true
            }
        } catch (e: Exception) {
            Log.w("Nivert/Widgets", "startListening: błąd pominięty", e)
        }
    }

    fun stopListening() {
        try {
            if (isListening) {
                appWidgetHost?.stopListening()
                isListening = false
            }
        } catch (e: Exception) {
            Log.w("Nivert/Widgets", "stopListening: błąd pominięty", e)
        }
    }

    fun allocateWidgetId(context: Context): Int {
        return ensureHost(context).allocateAppWidgetId()
    }

    fun deleteWidgetId(context: Context, appWidgetId: Int) {
        try {
            ensureHost(context).deleteAppWidgetId(appWidgetId)
        } catch (e: Exception) {
            Log.w("Nivert/Widgets", "deleteWidgetId: błąd pominięty", e)
        }
    }

    fun getProviderInfo(context: Context, appWidgetId: Int): AppWidgetProviderInfo? {
        return try {
            AppWidgetManager.getInstance(context.applicationContext).getAppWidgetInfo(appWidgetId)
        } catch (e: Exception) {
            Log.w("Nivert/Widgets", "getProviderInfo: błąd pominięty", e)
            null
        }
    }

    fun bindIfAllowed(context: Context, appWidgetId: Int, info: AppWidgetProviderInfo): Boolean {
        return try {
            val mgr = AppWidgetManager.getInstance(context.applicationContext)
            mgr.bindAppWidgetIdIfAllowed(appWidgetId, info.profile, info.provider, null)
        } catch (e: Exception) {
            Log.w("Nivert/Widgets", "bindIfAllowed: błąd pominięty", e)
            false
        }
    }

    fun createBindIntent(appWidgetId: Int, info: AppWidgetProviderInfo): Intent {
        return Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        }
    }

    fun needsConfiguration(info: AppWidgetProviderInfo): Boolean {
        if (info.configure == null) return false
        val optionalFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL
        } else {
            0
        }
        return (info.widgetFeatures and optionalFlag) == 0
    }

    fun launchConfigureIfNeeded(
        activity: Activity?,
        appWidgetId: Int,
        info: AppWidgetProviderInfo,
        onFinished: (Boolean) -> Unit
    ) {
        if (activity == null || !needsConfiguration(info)) {
            onFinished(true)
            return
        }
        pendingConfigureCallback = onFinished
        try {
            ensureHost(activity).startAppWidgetConfigureActivityForResult(
                activity,
                appWidgetId,
                0,
                REQUEST_CONFIGURE_APPWIDGET,
                null
            )
        } catch (e: Exception) {
            Log.w("Nivert/Widgets", "launchConfigureIfNeeded: błąd pominięty", e)
            pendingConfigureCallback = null
            onFinished(true)
        }
    }

    fun handleActivityResult(requestCode: Int, resultCode: Int): Boolean {
        if (requestCode != REQUEST_CONFIGURE_APPWIDGET) return false
        val cb = pendingConfigureCallback
        pendingConfigureCallback = null
        cb?.invoke(resultCode == Activity.RESULT_OK)
        return true
    }

    fun createHostView(context: Context, appWidgetId: Int): AppWidgetHostView? {
        return try {
            val info = getProviderInfo(context, appWidgetId) ?: return null
            val host = ensureHost(context)
            host.createView(context.applicationContext, appWidgetId, info)?.apply {
                setAppWidget(appWidgetId, info)
            }
        } catch (e: Exception) {
            Log.w("Nivert/Widgets", "createHostView: błąd pominięty", e)
            null
        }
    }

    suspend fun loadInstalledProviders(context: Context): List<InstalledAppWidgetInfo> =
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val pm = appCtx.packageManager
            val mgr = AppWidgetManager.getInstance(appCtx)
            val density = appCtx.resources.displayMetrics.density.coerceAtLeast(1f)

            val rawProviders = try {
                mgr.installedProviders.orEmpty()
            } catch (e: Exception) {
                Log.w("Nivert/Widgets", "loadInstalledProviders: błąd pominięty", e)
                emptyList()
            }

            rawProviders
                .filter { it.provider != null && it.provider.packageName != appCtx.packageName }
                .mapNotNull { info ->
                    try {
                        val pkg = info.provider.packageName
                        val appInfo = try {
                            pm.getApplicationInfo(pkg, 0)
                        } catch (e: Exception) {
                            Log.w("Nivert/Widgets", "loadInstalledProviders: błąd pominięty", e)
                            null
                        }
                        val appName = appInfo?.let { pm.getApplicationLabel(it).toString() }
                            ?: pkg.substringAfterLast('.')
                        val widgetLabel = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }
                            ?: appName

                        val suggested = resolveSuggestedSize(info, density)
                        val iconBmp = try {
                            val d = info.loadIcon(appCtx, DisplayMetrics.DENSITY_XHIGH)
                                ?: appInfo?.let { pm.getApplicationIcon(it) }
                            d?.let { drawable ->
                                val px = 96
                                val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                                val canvas = Canvas(bmp)
                                drawable.setBounds(0, 0, px, px)
                                drawable.draw(canvas)
                                bmp.asImageBitmap()
                            }
                        } catch (e: Exception) {
                            Log.w("Nivert/Widgets", "loadInstalledProviders: błąd pominięty", e)
                            null
                        }

                        InstalledAppWidgetInfo(
                            providerInfo = info,
                            packageName = pkg,
                            appName = appName,
                            widgetLabel = widgetLabel,
                            suggestedSize = suggested,
                            iconBitmap = iconBmp
                        )
                    } catch (e: Exception) {
                        Log.w("Nivert/Widgets", "loadInstalledProviders: błąd pominięty", e)
                        null
                    }
                }
                .sortedWith(
                    compareBy<InstalledAppWidgetInfo> { it.appName.lowercase() }
                        .thenBy { it.widgetLabel.lowercase() }
                )
        }

    private fun resolveSuggestedSize(info: AppWidgetProviderInfo, density: Float): NativeWidgetSize {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cw = info.targetCellWidth
            val ch = info.targetCellHeight
            if (cw > 0 && ch > 0) {
                return when {
                    ch >= 3 -> NativeWidgetSize.LARGE_4X4
                    cw >= 3 -> NativeWidgetSize.WIDE_4X2
                    else -> NativeWidgetSize.SMALL_2X2
                }
            }
        }
        val minWdp = info.minWidth / density
        val minHdp = info.minHeight / density
        return when {
            minHdp >= 220f -> NativeWidgetSize.LARGE_4X4
            minWdp >= 190f -> NativeWidgetSize.WIDE_4X2
            else -> NativeWidgetSize.SMALL_2X2
        }
    }
}

@Composable
fun NativeAppWidgetCard(
    appWidgetId: Int,
    fallbackLabel: String,
    settings: LauncherSettings,
    isEditMode: Boolean,
    isHighlighted: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glassPalette = LocalGlassPalette.current
    val tiltState = LocalTiltState.current
    val shape = RoundedCornerShape(ActiveTheme.cardRadiusOr(26f).dp)
    val fill = rememberGlassFillBrush(settings, glassPalette)
    val backdrop = rememberWidgetBackdropColor(settings, glassPalette)
    val rim = remember(settings.prismGlassEnabled, isHighlighted, glassPalette) {
        glassPalette.prismaticRimBrush(settings.prismGlassEnabled, isHighlighted)
    }
    val providerInfo = remember(appWidgetId) {
        NativeWidgetHostManager.getProviderInfo(context, appWidgetId)
    }

    val showOuterFrame = providerInfo == null || isEditMode || isHighlighted
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (showOuterFrame) {
                    Modifier
                        .clip(shape)
                        .then(
                            if (providerInfo == null) {
                                Modifier
                                    .background(backdrop)
                                    .background(fill)
                                    .liquid3DGlassHighlight(settings.depth3DMode, tiltState, settings.prismGlassEnabled)
                            } else {
                                Modifier
                                    .background(backdrop.copy(alpha = 0.28f))
                                    .background(fill)
                            }
                        )
                        .lightGlassEdge(shape)
                        .border(
                            width = if (isHighlighted) 1.8.dp else 1.1.dp,
                            brush = rim,
                            shape = shape
                        )
                } else {
                    Modifier.clip(shape)
                }
            )
    ) {
        val widthDpInt = maxWidth.value.toInt().coerceAtLeast(100)
        val heightDpInt = maxHeight.value.toInt().coerceAtLeast(100)

        if (providerInfo == null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp)
            ) {
                Text(
                    text = str(R.string.unavailable_remove_it_in_edit_mode, fallbackLabel.ifBlank { str(R.string.widget) }),
                    color = LiquidColors.ink(alpha = 0.72f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            key(appWidgetId) {
                AndroidView(
                    factory = { ctx ->
                        val frame = TouchBlockingWidgetFrame(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            clipChildren = true
                            clipToPadding = false
                            blockChildrenTouches = isEditMode
                        }
                        val hostView = NativeWidgetHostManager.createHostView(ctx, appWidgetId)
                        if (hostView != null) {
                            hostView.setPadding(0, 0, 0, 0)
                            hostView.layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            frame.addView(hostView)
                            val opts = Bundle().apply {
                                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDpInt)
                                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDpInt)
                                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDpInt)
                                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDpInt)
                            }
                            try {
                                hostView.updateAppWidgetOptions(opts)
                                frame.lastWidthDp = widthDpInt
                                frame.lastHeightDp = heightDpInt
                            } catch (e: Exception) {
                                Log.w("Nivert/Widgets", "NativeAppWidgetCard: błąd pominięty", e)
                            }
                        }
                        frame
                    },
                    update = { frame ->
                        frame.blockChildrenTouches = isEditMode
                        val child = frame.getChildAt(0) as? AppWidgetHostView
                        if (child != null && (frame.lastWidthDp != widthDpInt || frame.lastHeightDp != heightDpInt)) {
                            val opts = Bundle().apply {
                                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDpInt)
                                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDpInt)
                                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDpInt)
                                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDpInt)
                            }
                            try {
                                child.updateAppWidgetOptions(opts)
                                frame.lastWidthDp = widthDpInt
                                frame.lastHeightDp = heightDpInt
                            } catch (e: Exception) {
                                Log.w("Nivert/Widgets", "NativeAppWidgetCard: błąd pominięty", e)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (isEditMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp, start = 34.dp, end = 34.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF1A202B).copy(alpha = 0.78f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.40f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = fallbackLabel.ifBlank { str(R.string.widget) },
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun InstalledAppWidgetsListPanel(
    onPickNativeWidget: (InstalledAppWidgetInfo, NativeWidgetSize) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selectedSizeOverride by remember { mutableStateOf<NativeWidgetSize?>(null) }
    var providers by remember { mutableStateOf<List<InstalledAppWidgetInfo>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        providers = NativeWidgetHostManager.loadInstalledProviders(context)
        isLoading = false
    }

    val filtered = remember(providers, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            providers
        } else {
            providers.filter {
                it.appName.contains(q, ignoreCase = true) ||
                    it.widgetLabel.contains(q, ignoreCase = true)
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        LiquidSearchField(
            query = query,
            onQueryChange = { query = it },
            placeholder = str(R.string.search_app_widgets, providers.size),
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 4.dp)
        ) {
            val sizeOptions: List<Pair<NativeWidgetSize?, String>> = listOf(
                null to "Auto",
                NativeWidgetSize.SMALL_2X2 to "2×2",
                NativeWidgetSize.WIDE_4X2 to "4×2",
                NativeWidgetSize.LARGE_4X4 to "4×4"
            )
            sizeOptions.forEach { (sizeOpt, label) ->
                val active = selectedSizeOverride == sizeOpt
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (active) LiquidColors.ink(alpha = 0.28f)
                            else LiquidColors.ink(alpha = 0.08f)
                        )
                        .border(
                            width = if (active) 1.1.dp else 0.75.dp,
                            color = if (active) LiquidColors.Ink else LiquidColors.inkLine(alpha = 0.25f),
                            shape = RoundedCornerShape(50)
                        )
                        .clickable { selectedSizeOverride = sizeOpt }
                        .padding(vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        color = LiquidColors.Ink,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }

        if (isLoading) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                CircularProgressIndicator(color = LiquidColors.Ink, strokeWidth = 2.dp)
            }
        } else if (filtered.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(24.dp)
            ) {
                Text(
                    text = str(R.string.no_matching_app_widgets),
                    color = LiquidColors.ink(alpha = 0.68f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                items(
                    items = filtered,
                    key = { "${it.providerInfo.provider.flattenToShortString()}_${it.widgetLabel}" }
                ) { item ->
                    val chosenSize = selectedSizeOverride ?: item.suggestedSize
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(LiquidColors.ink(alpha = 0.10f))
                            .border(0.9.dp, LiquidColors.inkLine(alpha = 0.28f), RoundedCornerShape(18.dp))
                            .clickable { onPickNativeWidget(item, chosenSize) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(LiquidColors.ink(alpha = 0.14f))
                        ) {
                            if (item.iconBitmap != null) {
                                Image(
                                    bitmap = item.iconBitmap,
                                    contentDescription = item.appName,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                LiquidIcon(LiquidIconKind.WIDGET_GRID, size = 18.dp)
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.widgetLabel,
                                color = LiquidColors.Ink,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${item.appName} • ${chosenSize.label}",
                                color = LiquidColors.ink(alpha = 0.65f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        LiquidIcon(LiquidIconKind.PLUS, size = 15.dp)
                    }
                }
            }
        }
    }
}
