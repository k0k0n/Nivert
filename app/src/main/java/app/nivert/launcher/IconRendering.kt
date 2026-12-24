package app.nivert.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlin.math.abs

private data class BitmapStats(
    val opaqueRatio: Float,
    val avgLuminance: Float,
    val avgSaturation: Float,
    val brightRatio: Float,
    val lumSpread: Float,
    val accentColor: Int
)

/** Trzy wersje ikony aplikacji: kolorowa, ciemna i sam znak do stylów „Szkło” i „Barwiony”. Same bitmapy, bez Compose. */
internal object IconRendering {
    private fun cloneDrawable(drawable: Drawable?): Drawable? {
        if (drawable == null) return null
        return drawable.constantState?.newDrawable()?.mutate() ?: drawable.mutate()
    }

    private fun renderAdaptiveLayer(layer: Drawable?, sizePx: Int): Bitmap? {
        val d = cloneDrawable(layer) ?: return null
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pad = (sizePx * 0.25f).toInt()
        d.setBounds(-pad, -pad, sizePx + pad, sizePx + pad)
        d.draw(canvas)
        return bmp
    }

    fun color(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is AdaptiveIconDrawable) {
            val bgBmp = renderAdaptiveLayer(drawable.background, sizePx)
            val fgBmp = renderAdaptiveLayer(drawable.foreground, sizePx)
            val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)

            val bgHasFill = bgBmp != null && analyzeBitmap(bgBmp).opaqueRatio > 0.10f
            if (bgHasFill) {
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(bgBmp!!, 0f, 0f, null)
            } else {
                // Transparent/missing adaptive background -> pick contrasting backdrop so white glyphs never vanish!
                val fgLum = fgBmp?.let { analyzeBitmap(it).avgLuminance } ?: 0.5f
                val bgTop = if (fgLum > 0.58f) Color.rgb(38, 44, 58) else Color.rgb(248, 249, 252)
                val bgBot = if (fgLum > 0.58f) Color.rgb(18, 21, 30) else Color.rgb(228, 232, 240)
                val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, 0f, 0f, sizePx.toFloat(), bgTop, bgBot, Shader.TileMode.CLAMP)
                }
                canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), fallbackPaint)
            }
            if (fgBmp != null) {
                canvas.drawBitmap(fgBmp, 0f, 0f, null)
            }
            return out
        }

        val raw = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val rawCanvas = Canvas(raw)
        cloneDrawable(drawable)?.let { d ->
            d.setBounds(0, 0, sizePx, sizePx)
            d.draw(rawCanvas)
        }

        if (isFullBleed(raw)) {
            val zoomed = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val zCanvas = Canvas(zoomed)
            val crop = (sizePx * 0.025f).toInt()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            zCanvas.drawBitmap(
                raw,
                Rect(crop, crop, sizePx - crop, sizePx - crop),
                Rect(0, 0, sizePx, sizePx),
                paint
            )
            return zoomed
        }

        // Pre-masked circular / rounded-square legacy icon (opaque at all 4 cardinal edges, transparent in corners):
        // Bleed real rim color into corners and crop 1.5% inward so soft drop shadows never create a halo in Round/Squircle!
        if (isPreMaskedFullShape(raw)) {
            val bounds = findTightOpaqueBounds(raw, alphaThreshold = 85)
            if (bounds != null && bounds.width() > 16 && bounds.height() > 16) {
                val edgeColor = sampleOuterRimColor(raw, bounds)
                val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                canvas.drawColor(edgeColor)

                val trimX = (bounds.width() * 0.015f).toInt()
                val trimY = (bounds.height() * 0.015f).toInt()
                val srcRect = Rect(
                    (bounds.left + trimX).coerceAtMost(bounds.right - 2),
                    (bounds.top + trimY).coerceAtMost(bounds.bottom - 2),
                    (bounds.right - trimX).coerceAtLeast(bounds.left + 2),
                    (bounds.bottom - trimY).coerceAtLeast(bounds.top + 2)
                )
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(raw, srcRect, Rect(0, 0, sizePx, sizePx), paint)
                return out
            }
        }

        // Floating transparent glyph (e.g. legacy logo or Icon Pack like Whicons / LineX):
        val stats = analyzeBitmap(raw)
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bgTop: Int
        val bgBottom: Int
        // Only dark neutral glyphs get a light card; bright OR vivid neon glyphs (LineX, Whicons) look crisp on dark slate!
        if (stats.avgLuminance < 0.42f && stats.avgSaturation < 0.32f) {
            bgTop = Color.rgb(248, 249, 252)
            bgBottom = Color.rgb(228, 232, 240)
        } else {
            bgTop = blendColor(stats.accentColor, Color.rgb(34, 40, 56), 0.74f)
            bgBottom = Color.rgb(18, 21, 30)
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, sizePx.toFloat(),
                bgTop, bgBottom,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), bgPaint)

        val normalized = normalizeGlyphToCanvas(raw, sizePx, targetFraction = 0.66f)
        val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(normalized, 0f, 0f, fgPaint)
        return out
    }

    fun dark(
        drawable: Drawable,
        colorBitmap: Bitmap,
        sizePx: Int
    ): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val darkBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, sizePx.toFloat(),
                Color.rgb(44, 48, 60),
                Color.rgb(20, 23, 31),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), darkBgPaint)

        // 1. Try to extract a clean floating glyph (strips baked white cards like Maps & dark discs like Poweramp/TikTok!)
        val extracted = extractCleanForegroundGlyph(drawable, colorBitmap, sizePx)
        if (extracted != null) {
            val (glyphBmp, wasStripped) = extracted
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(
                    ColorMatrix(
                        floatArrayOf(
                            1.06f, 0f, 0f, 0f, 6f,
                            0f, 1.06f, 0f, 0f, 6f,
                            0f, 0f, 1.06f, 0f, 6f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            val visible = readableOnDark(glyphBmp, brandTint(drawable))

            // Normalize optically so every icon matches Gmail/Chrome/Spotify & fits safely inside Circle & Teardrop!
            val drawn = if (wasStripped || needsOpticalNormalization(glyphBmp, sizePx)) {
                normalizeGlyphToCanvas(visible, sizePx, targetFraction = 0.64f)
            } else {
                visible
            }
            canvas.drawBitmap(drawn, 0f, 0f, paint)
            return out
        }

        // 2. Validated Android 13+ monochrome drawable fallback (skip broken empty or solid-fill layers!)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawable is AdaptiveIconDrawable) {
            val monoBmp = renderAdaptiveLayer(drawable.monochrome, sizePx)
            if (monoBmp != null && analyzeBitmap(monoBmp).opaqueRatio in 0.015f..0.76f) {
                val accent = brightenAccentForDark(analyzeBitmap(colorBitmap).accentColor)
                val normalized = normalizeGlyphToCanvas(monoBmp, sizePx, targetFraction = 0.64f)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN)
                }
                canvas.drawBitmap(normalized, 0f, 0f, paint)
                return out
            }
        }

        // 3. Full-bleed artwork / icon-pack fallback: adaptive luminance darkening so bright plates never stick out in Dark Mode
        val fullStats = analyzeBitmap(colorBitmap)
        val scale = when {
            fullStats.avgLuminance > 0.62f -> 0.56f
            fullStats.avgLuminance > 0.45f -> 0.68f
            else -> 0.80f
        }
        val offset = if (fullStats.avgLuminance > 0.62f) -10f else -5f
        val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        scale, 0f, 0f, 0f, offset,
                        0f, scale, 0f, 0f, offset,
                        0f, 0f, (scale * 1.04f).coerceAtMost(0.92f), 0f, offset + 2f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        canvas.drawBitmap(colorBitmap, 0f, 0f, dimPaint)
        return out
    }

    fun glyph(
        drawable: Drawable,
        colorBitmap: Bitmap,
        sizePx: Int
    ): Triple<Bitmap, Boolean, Boolean> {
        // 1. Validated native Android 13+ monochrome layer -> pure alpha mask glyph
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && drawable is AdaptiveIconDrawable) {
            val rawMono = renderAdaptiveLayer(drawable.monochrome, sizePx)
            if (rawMono != null && backgroundArt(drawable, colorBitmap, sizePx) == null && analyzeBitmap(rawMono).opaqueRatio in 0.015f..0.76f) {
                val normalized = normalizeGlyphToCanvas(rawMono, sizePx, targetFraction = 0.62f)
                val whiteMask = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(whiteMask)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
                }
                canvas.drawBitmap(normalized, 0f, 0f, paint)
                return Triple(whiteMask, true, true)
            }
        }

        // 2. Clean extracted foreground (with white/dark plate stripped, like Maps, Poweramp & TikTok!)
        val extracted = extractCleanForegroundGlyph(drawable, colorBitmap, sizePx)
        if (extracted != null) {
            val (glyphBmp, _) = extracted
            return Triple(glassMask(normalizeGlyphToCanvas(glyphBmp, sizePx, targetFraction = 0.64f)), true, true)
        }

        // 3. Obraz na cały kafelek bez osobnego znaku: grawer w szkle zamiast pełnego kwadratu
        return Triple(glassMask(colorBitmap, deepest = 0.10f), true, true)
    }

    /**
     * Extracts a clean transparent-background glyph from either an AdaptiveIconDrawable foreground
     * or a legacy/icon-pack Drawable, stripping baked-in white plates (e.g. Google Maps) or
     * dark plates (e.g. Poweramp, TikTok) while strictly preserving thin icon outlines (WhatsApp, Snapchat).
     */
    private fun extractCleanForegroundGlyph(
        drawable: Drawable,
        colorBitmap: Bitmap,
        sizePx: Int
    ): Pair<Bitmap, Boolean>? {
        if (drawable is AdaptiveIconDrawable) {
            backgroundArt(drawable, colorBitmap, sizePx)?.let { return it to true }
        }
        val candidate: Bitmap = if (drawable is AdaptiveIconDrawable) {
            renderAdaptiveLayer(drawable.foreground, sizePx) ?: return null
        } else {
            val raw = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val c = Canvas(raw)
            cloneDrawable(drawable)?.let { d ->
                d.setBounds(0, 0, sizePx, sizePx)
                d.draw(c)
            }
            raw
        }

        val initialStats = analyzeBitmap(candidate)
        if (initialStats.opaqueRatio < 0.015f) {
            tryStripEdgeConnectedBackdrop(colorBitmap, stripWhite = true)?.let { return it to true }
            tryStripEdgeConnectedBackdrop(colorBitmap, stripWhite = false)?.let { return it to true }
            return null
        }

        // First check for baked-in white plate (Google Maps, Banking/Calendar cards)
        tryStripEdgeConnectedBackdrop(candidate, stripWhite = true)?.let { stripped ->
            return stripped to true
        }

        // Next check for baked-in dark plate with bright/colorful interior glyph (Poweramp, TikTok)
        tryStripEdgeConnectedBackdrop(candidate, stripWhite = false)?.let { stripped ->
            return stripped to true
        }

        if (drawable is AdaptiveIconDrawable) {
            if (initialStats.opaqueRatio <= 0.78f) {
                return candidate to false
            }
            tryStripEdgeConnectedBackdrop(colorBitmap, stripWhite = true)?.let { return it to true }
            tryStripEdgeConnectedBackdrop(colorBitmap, stripWhite = false)?.let { return it to true }
        } else if (!isFullBleed(candidate)) {
            return candidate to false
        }
        return stripPlainColor(colorBitmap)?.let { it to true }
    }

    /**
     * Edge-connected BFS backdrop stripper with plate-solidity guard, chroma-safe dark detection,
     * and 1px soft anti-alias fringe cleanup.
     */
    private fun tryStripEdgeConnectedBackdrop(
        source: Bitmap,
        stripWhite: Boolean
    ): Bitmap? {
        val w = source.width
        val h = source.height
        val totalPixels = w * h
        val pixels = IntArray(totalPixels)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        // Plate geometry guard: only strip genuine large solid plates (square/circle/squircle cards),
        // NEVER thin outlines or floating logos!
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        var totalOpaque = 0
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                if (Color.alpha(pixels[rowOff + x]) > 120) {
                    totalOpaque++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (totalOpaque < 40 || maxX < minX || maxY < minY) return null
        val bw = (maxX - minX + 1).toFloat()
        val bh = (maxY - minY + 1).toFloat()
        val solidity = totalOpaque.toFloat() / (bw * bh).coerceAtLeast(1f)
        if (bw / w < 0.68f || bh / h < 0.68f || solidity < 0.70f) return null

        fun isBgColor(px: Int, loose: Boolean): Boolean {
            val a = Color.alpha(px)
            if (a <= 40) return false
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            val mx = maxOf(r, g, b)
            val mn = minOf(r, g, b)
            val chroma = mx - mn
            val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            return if (stripWhite) {
                val sat = if (mx == 0) 0f else chroma.toFloat() / mx.toFloat()
                if (loose) lum > 0.72f && sat < 0.22f else lum > 0.80f && sat < 0.16f
            } else {
                // Chroma (mx - mn) stays accurate on dark charcoal/midnight colors where HSV saturation explodes!
                if (loose) lum < 0.34f && chroma <= 32 else lum < 0.28f && chroma <= 22
            }
        }

        val visited = BooleanArray(totalPixels)
        val queue = IntArray(totalPixels)
        var head = 0
        var tail = 0
        var boundaryTotal = 0
        var boundaryMatching = 0

        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val idx = rowOff + x
                val px = pixels[idx]
                if (Color.alpha(px) <= 120) continue

                val onEdge = x == 0 || y == 0 || x == w - 1 || y == h - 1 ||
                    Color.alpha(pixels[idx - 1]) <= 120 ||
                    Color.alpha(pixels[idx + 1]) <= 120 ||
                    Color.alpha(pixels[idx - w]) <= 120 ||
                    Color.alpha(pixels[idx + w]) <= 120

                if (onEdge) {
                    boundaryTotal++
                    if (isBgColor(px, loose = false)) {
                        boundaryMatching++
                        if (!visited[idx]) {
                            visited[idx] = true
                            queue[tail++] = idx
                        }
                    }
                }
            }
        }

        if (boundaryTotal == 0) return null
        val boundaryRatio = boundaryMatching.toFloat() / boundaryTotal.toFloat()
        if (boundaryRatio < 0.62f) return null

        var removed = 0
        while (head < tail) {
            val cur = queue[head++]
            removed++
            val cx = cur % w
            val cy = cur / w

            if (cx > 0) {
                val ni = cur - 1
                if (!visited[ni] && isBgColor(pixels[ni], loose = false)) {
                    visited[ni] = true
                    queue[tail++] = ni
                }
            }
            if (cx < w - 1) {
                val ni = cur + 1
                if (!visited[ni] && isBgColor(pixels[ni], loose = false)) {
                    visited[ni] = true
                    queue[tail++] = ni
                }
            }
            if (cy > 0) {
                val ni = cur - w
                if (!visited[ni] && isBgColor(pixels[ni], loose = false)) {
                    visited[ni] = true
                    queue[tail++] = ni
                }
            }
            if (cy < h - 1) {
                val ni = cur + w
                if (!visited[ni] && isBgColor(pixels[ni], loose = false)) {
                    visited[ni] = true
                    queue[tail++] = ni
                }
            }
        }

        val remaining = totalOpaque - removed
        // Real backdrop plates remove >= 34% of opaque pixels (thin icon outlines remove only ~15-26%)
        // AND leave a genuine interior symbol, even a thin wordmark
        if (removed < totalOpaque * 0.34f) return null
        if (remaining < maxOf(totalOpaque * 0.02f, totalPixels * 0.010f)) return null

        val outPixels = pixels.copyOf()
        for (i in 0 until totalPixels) {
            if (visited[i]) {
                outPixels[i] = Color.TRANSPARENT
            }
        }

        for (y in 1 until h - 1) {
            val rowOff = y * w
            for (x in 1 until w - 1) {
                val idx = rowOff + x
                if (visited[idx]) continue
                val px = outPixels[idx]
                val a = Color.alpha(px)
                if (a <= 20) continue
                val touchesStripped = visited[idx - 1] || visited[idx + 1] || visited[idx - w] || visited[idx + w]
                if (touchesStripped && isBgColor(px, loose = true)) {
                    val softAlpha = (a * 0.35f).toInt().coerceIn(0, 255)
                    outPixels[idx] = Color.argb(softAlpha, Color.red(px), Color.green(px), Color.blue(px))
                }
            }
        }

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(outPixels, 0, w, 0, 0, w, h)
        return result
    }

    private fun findTightOpaqueBounds(bitmap: Bitmap, alphaThreshold: Int = 28): Rect? {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                if (Color.alpha(pixels[rowOff + x]) > alphaThreshold) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return null
        return Rect(minX, minY, maxX + 1, maxY + 1)
    }

    private fun needsOpticalNormalization(bitmap: Bitmap, sizePx: Int): Boolean {
        val bounds = findTightOpaqueBounds(bitmap) ?: return false
        val maxDim = maxOf(bounds.width(), bounds.height()).toFloat()
        val ratio = maxDim / sizePx.toFloat()
        return ratio < 0.44f || ratio > 0.78f
    }

    private fun normalizeGlyphToCanvas(
        source: Bitmap,
        sizePx: Int,
        targetFraction: Float = 0.64f
    ): Bitmap {
        val bounds = findTightOpaqueBounds(source) ?: return source
        val bw = bounds.width().coerceAtLeast(1)
        val bh = bounds.height().coerceAtLeast(1)
        // Długi napis przy tej samej szerokości co znak byłby drobny.
        val wide = bw > bh * 2.2f
        val targetMax = (sizePx * if (wide) maxOf(targetFraction, 0.80f) else targetFraction).coerceAtLeast(16f)
        val scale = targetMax / maxOf(bw, bh).toFloat()
        val dstW = (bw * scale).toInt().coerceAtLeast(1)
        val dstH = (bh * scale).toInt().coerceAtLeast(1)
        val left = (sizePx - dstW) / 2
        val top = (sizePx - dstH) / 2

        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, bounds, Rect(left, top, left + dstW, top + dstH), paint)
        return out
    }

    private fun isPreMaskedFullShape(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val cx = w / 2
        val cy = h / 2
        val inset = (minOf(w, h) * 0.12f).toInt().coerceAtLeast(4)
        val topOpaque = Color.alpha(bitmap.getPixel(cx, inset)) > 200
        val botOpaque = Color.alpha(bitmap.getPixel(cx, h - 1 - inset)) > 200
        val leftOpaque = Color.alpha(bitmap.getPixel(inset, cy)) > 200
        val rightOpaque = Color.alpha(bitmap.getPixel(w - 1 - inset, cy)) > 200
        if (!(topOpaque && botOpaque && leftOpaque && rightOpaque)) return false
        return analyzeBitmap(bitmap).opaqueRatio >= 0.52f
    }

    private fun sampleOuterRimColor(bitmap: Bitmap, bounds: Rect): Int {
        val w = bitmap.width
        val h = bitmap.height
        val cx = ((bounds.left + bounds.right) / 2).coerceIn(0, w - 1)
        val cy = ((bounds.top + bounds.bottom) / 2).coerceIn(0, h - 1)
        val insetX = (bounds.width() * 0.05f).toInt().coerceAtLeast(2)
        val insetY = (bounds.height() * 0.05f).toInt().coerceAtLeast(2)
        val samples = listOf(
            bitmap.getPixel(cx, (bounds.top + insetY).coerceIn(0, h - 1)),
            bitmap.getPixel(cx, (bounds.bottom - 1 - insetY).coerceIn(0, h - 1)),
            bitmap.getPixel((bounds.left + insetX).coerceIn(0, w - 1), cy),
            bitmap.getPixel((bounds.right - 1 - insetX).coerceIn(0, w - 1), cy)
        ).filter { Color.alpha(it) > 200 }
        if (samples.isEmpty()) return Color.rgb(32, 36, 46)
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (px in samples) {
            rSum += Color.red(px)
            gSum += Color.green(px)
            bSum += Color.blue(px)
        }
        return Color.rgb(rSum / samples.size, gSum / samples.size, bSum / samples.size)
    }

    private fun isFullBleed(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val m = (minOf(w, h) * 0.04f).toInt().coerceAtLeast(2)
        val xs = listOf(m, w / 3, (w * 2) / 3, w - 1 - m)
        val ys = listOf(m, h / 3, (h * 2) / 3, h - 1 - m)
        var opaqueEdges = 0
        var total = 0
        for (x in xs) {
            for (y in ys) {
                if (x == m || x == w - 1 - m || y == m || y == h - 1 - m) {
                    total++
                    if (Color.alpha(bitmap.getPixel(x, y)) > 225) {
                        opaqueEdges++
                    }
                }
            }
        }
        return total > 0 && opaqueEdges >= total - 1
    }

    private fun analyzeBitmap(bitmap: Bitmap): BitmapStats {
        val w = bitmap.width
        val h = bitmap.height
        val step = (minOf(w, h) / 24).coerceAtLeast(1)
        var total = 0
        var opaque = 0
        var bright = 0
        var lumSum = 0.0
        var satSum = 0.0
        var bestScore = -1f
        var bestColor = Color.rgb(220, 226, 240)
        val hsv = FloatArray(3)
        val hist = IntArray(16)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                total++
                val px = bitmap.getPixel(x, y)
                val a = Color.alpha(px)
                if (a > 120) {
                    opaque++
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)
                    val lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                    Color.RGBToHSV(r, g, b, hsv)
                    lumSum += lum
                    satSum += hsv[1]
                    if (lum > 0.65) bright++
                    hist[(lum * 16.0).toInt().coerceIn(0, 15)]++
                    val score = hsv[1] * (0.4f + 0.6f * hsv[2])
                    if (score > bestScore && hsv[2] > 0.25f) {
                        bestScore = score
                        bestColor = px
                    }
                }
                x += step
            }
            y += step
        }

        if (opaque == 0) {
            return BitmapStats(0f, 0.5f, 0f, 0f, 0f, bestColor)
        }

        var p10 = 0
        var p90 = 15
        var foundP10 = false
        var acc = 0
        for (idx in 0..15) {
            acc += hist[idx]
            if (!foundP10 && acc >= opaque * 0.10f) {
                p10 = idx
                foundP10 = true
            }
            if (acc >= opaque * 0.90f) {
                p90 = idx
                break
            }
        }

        return BitmapStats(
            opaqueRatio = opaque.toFloat() / total.coerceAtLeast(1),
            avgLuminance = (lumSum / opaque).toFloat(),
            avgSaturation = (satSum / opaque).toFloat(),
            brightRatio = bright.toFloat() / opaque.toFloat(),
            lumSpread = ((p90 - p10).coerceAtLeast(0)) / 15f,
            accentColor = bestColor
        )
    }

    private fun brightenAccentForDark(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        if (hsv[1] < 0.18f) {
            return Color.rgb(240, 244, 250)
        }
        hsv[1] = hsv[1].coerceIn(0.45f, 0.85f)
        hsv[2] = hsv[2].coerceAtLeast(0.88f)
        return Color.HSVToColor(hsv)
    }

    private fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    /** Kolor marki dla ciemnego, jednobarwnego znaku: z tła ikony, a gdy tło jest blade, prawie biały. */
    private fun brandTint(drawable: Drawable): Int {
        val back = (drawable as? AdaptiveIconDrawable)?.let { renderAdaptiveLayer(it.background, 48) }?.let(::analyzeBitmap)
        return if (back != null && back.avgSaturation > 0.36f && back.avgLuminance > 0.22f) brightenAccentForDark(back.accentColor) else LIGHT_INK
    }

    /** Jak dobrze kolor widać na ciemnym kafelku, 0..1. Sama jasność zaniża czyste kolory, np. czerwień. */
    private fun visibility(px: Int): Float =
        (brightness(px) + maxOf(Color.red(px), Color.green(px), Color.blue(px)) / 255f) / 2f

    private fun brightness(px: Int): Float =
        (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f

    /**
     * Rozjaśnia znak, który zniknąłby na ciemnym kafelku. Szarości zamienia na jasne, a kolorom zostawia odcień.
     * Znak z samymi drobnymi ciemnymi szczegółami zostaje bez zmian.
     */
    private fun readableOnDark(glyph: Bitmap, brand: Int): Bitmap {
        val w = glyph.width
        val h = glyph.height
        val pixels = IntArray(w * h)
        glyph.getPixels(pixels, 0, w, 0, 0, w, h)
        val solid = pixels.filter { Color.alpha(it) > 120 }
        if (solid.isEmpty()) return glyph
        val dim = solid.count { visibility(it) < DIM } / solid.size.toFloat()
        val bright = solid.count { brightness(it) > 0.80f } / solid.size.toFloat()
        if (dim < 0.25f || bright > 0.30f) return glyph
        // Jasny szczegół na ciemnej tarczy zlałby się z nią po rozjaśnieniu, więc szarości zamieniają się miejscami.
        val swap = bright > 0.04f
        val ink = if (dim > 0.96f) brand else LIGHT_INK
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            val px = pixels[i]
            val a = Color.alpha(px)
            if (a == 0) continue
            val seen = visibility(px)
            val chroma = maxOf(Color.red(px), Color.green(px), Color.blue(px)) - minOf(Color.red(px), Color.green(px), Color.blue(px))
            val lifted = if (chroma < GRAY_CHROMA) {
                if (seen > DIM + 0.10f && !swap) continue
                if (swap) blendColor(ink, Color.rgb(28, 32, 42), brightness(px)) else ink
            } else {
                if (seen > DIM + 0.10f) continue
                Color.colorToHSV(px, hsv)
                hsv[1] = hsv[1] * 0.82f
                hsv[2] = maxOf(hsv[2], 0.92f)
                Color.HSVToColor(hsv)
            }
            // Bez ostrej granicy tam, gdzie kolor jest na progu.
            val share = if (swap && chroma < GRAY_CHROMA) 1f else ((DIM + 0.10f - seen) / 0.10f).coerceIn(0f, 1f)
            val mixed = blendColor(px, lifted, share)
            pixels[i] = Color.argb(a, Color.red(mixed), Color.green(mixed), Color.blue(mixed))
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Biały znak, w którym kolory zamieniły się w grubość szkła: ważny ton jest pełny, a drugi prześwituje.
     * Ważny jest ten, którego jest więcej, więc ciemne logo nie robi się szare.
     */
    private fun glassMask(glyph: Bitmap, deepest: Float = 0.52f): Bitmap {
        val w = glyph.width
        val h = glyph.height
        val pixels = IntArray(w * h)
        glyph.getPixels(pixels, 0, w, 0, 0, w, h)
        val tones = IntArray(256)
        var solid = 0
        for (px in pixels) if (Color.alpha(px) > 120) {
            tones[(brightness(px) * 255f).toInt().coerceIn(0, 255)]++
            solid++
        }
        fun tone(share: Float): Float {
            var sum = 0
            for (i in tones.indices) {
                sum += tones[i]
                if (sum >= solid * share) return i / 255f
            }
            return 1f
        }
        val low = tone(0.04f)
        val spread = tone(0.96f) - low
        fun level(px: Int): Float = ((brightness(px) - low) / spread).coerceIn(0f, 1f)

        val average = if (solid == 0) 1f else pixels.sumOf { if (Color.alpha(it) > 120) level(it).toDouble() else 0.0 }.toFloat() / solid
        // W obrazie na cały kafelek przeważa tło, więc to ono ma być przejrzyste.
        val fullBleed = solid > pixels.size * 0.95f
        val darkLeads = if (fullBleed) average > 0.5f else average < 0.42f
        // Bliskie tony różnią się lekko, a odległe mocno.
        val floor = 1f - (1f - deepest) * (spread / 0.45f).coerceIn(0f, 1f)
        for (i in pixels.indices) {
            val px = pixels[i]
            val a = Color.alpha(px)
            if (a == 0) continue
            val part = if (spread <= FLAT_SPREAD) 1f else level(px).let { if (darkLeads) 1f - it else it }
            pixels[i] = Color.argb((a * (floor + (1f - floor) * part)).toInt().coerceIn(0, 255), 255, 255, 255)
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Część znaku bywa w tle ikony, np. tarcza zegara. Null, gdy tło jest zwykłe. */
    private fun backgroundArt(drawable: AdaptiveIconDrawable, colorBitmap: Bitmap, sizePx: Int): Bitmap? {
        val back = renderAdaptiveLayer(drawable.background, sizePx) ?: return null
        val shape = tryStripEdgeConnectedBackdrop(back, stripWhite = true) ?: return null
        if (analyzeBitmap(shape).opaqueRatio !in 0.12f..0.75f) return null
        return tryStripEdgeConnectedBackdrop(colorBitmap, stripWhite = true)
    }

    /** Zdejmuje jednolite albo łagodnie przechodzące tło w dowolnym kolorze. Null, gdy brzeg kafelka jest różny. */
    private fun stripPlainColor(source: Bitmap): Bitmap? {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        fun apart(a: Int, b: Int): Int =
            maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))

        // Kolejne punkty brzegu mogą się różnić tylko odrobinę: gradient przejdzie, a dwa pola już nie.
        val ring = (0 until w).map { it } + (1 until h).map { it * w + w - 1 } + (w - 2 downTo 0).map { (h - 1) * w + it } + (h - 2 downTo 1).map { it * w }
        if (ring.indices.count { apart(pixels[ring[it]], pixels[ring[(it + 1) % ring.size]]) > STEP } > ring.size * 0.01f) return null

        val gone = BooleanArray(pixels.size)
        val queue = IntArray(pixels.size)
        var head = 0
        var tail = 0
        for (i in ring) if (!gone[i]) {
            gone[i] = true
            queue[tail++] = i
        }
        while (head < tail) {
            val i = queue[head++]
            val x = i % w
            fun visit(n: Int) {
                if (!gone[n] && apart(pixels[i], pixels[n]) <= STEP) {
                    gone[n] = true
                    queue[tail++] = n
                }
            }
            if (x > 0) visit(i - 1)
            if (x < w - 1) visit(i + 1)
            if (i >= w) visit(i - w)
            if (i < pixels.size - w) visit(i + w)
        }
        val left = (pixels.size - tail) / pixels.size.toFloat()
        if (left !in 0.010f..0.72f) return null
        // Tło widoczne przez oczka liter i wnętrze konturów nie łączy się z brzegiem, ale ma kolor sąsiedniego tła.
        for (y in 0 until h) {
            var from = -1
            for (x in 0 until w) {
                val i = y * w + x
                if (!gone[i]) continue
                if (from >= 0 && x - from > 1) for (k in from + 1 until x) {
                    val back = blendColor(pixels[y * w + from], pixels[i], (k - from) / (x - from).toFloat())
                    if (apart(pixels[y * w + k], back) <= STEP * 2) gone[y * w + k] = true
                }
                from = x
            }
        }
        // Wygładzony brzeg to mieszanka znaku i tła. Zostaje sam kolor znaku, a udział tła zamienia się w przezroczystość.
        val out = IntArray(pixels.size)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (gone[i]) continue
            out[i] = pixels[i]
            if (x < 3 || y < 3 || x > w - 4 || y > h - 4) continue
            val side = intArrayOf(1, -1, w, -w).firstOrNull { gone[i + it] } ?: continue
            val back = pixels[i + side]
            val inner = if (gone[i - side * 2]) pixels[i] else pixels[i - side * 2]
            val share = apart(pixels[i], back) / apart(inner, back).coerceAtLeast(1).toFloat()
            out[i] = Color.argb((share.coerceIn(0f, 1f) * 255f).toInt(), Color.red(inner), Color.green(inner), Color.blue(inner))
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private val LIGHT_INK = Color.rgb(242, 245, 250)
    private const val DIM = 0.44f
    private const val GRAY_CHROMA = 44
    private const val FLAT_SPREAD = 0.10f
    private const val STEP = 7
}
