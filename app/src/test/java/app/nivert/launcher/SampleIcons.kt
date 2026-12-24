package app.nivert.launcher

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable

/** Ikony narysowane tak, jak budują je prawdziwe aplikacje. Współrzędne 0..100 to widoczny kafelek. */
internal object SampleIcons {
    class Art(private val paint: Canvas.(Paint) -> Unit) : Drawable() {
        override fun draw(canvas: Canvas) {
            canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.width() / 150f, bounds.height() / 150f)
            canvas.translate(25f, 25f)
            canvas.paint(Paint(Paint.ANTI_ALIAS_FLAG))
            canvas.restore()
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun flat(color: Long) = Art { drawColor(color.toInt()) }
    private fun app(back: Drawable, mono: Drawable? = null, front: Canvas.(Paint) -> Unit): Drawable =
        if (mono == null) AdaptiveIconDrawable(back, Art(front)) else AdaptiveIconDrawable(back, Art(front), mono)

    private fun Canvas.word(p: Paint, text: String, color: Long, size: Float, y: Float = 56f) {
        p.color = color.toInt(); p.textSize = size; p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD
        drawText(text, 50f, y, p)
    }
    private fun Canvas.line(p: Paint, color: Long, width: Float, vararg xy: Float) {
        p.color = color.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = width; p.strokeCap = Paint.Cap.ROUND
        val path = Path().apply { moveTo(xy[0], xy[1]); for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1]) }
        drawPath(path, p); p.style = Paint.Style.FILL
    }

    val all: Map<String, Drawable> = linkedMapOf(
        "usmiech" to app(flat(0xFFF2F2F2)) { p -> // granatowy łuk z pomarańczową strzałką
            p.color = 0xFF232F3E.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 8f
            drawArc(RectF(22f, 10f, 78f, 66f), 30f, 120f, false, p); p.style = Paint.Style.FILL
            p.color = 0xFFFF9900.toInt(); drawCircle(76f, 52f, 5f, p)
        },
        "ciemne litery" to app(flat(0xFFBFE3D8)) { p -> word(p, "DO", 0xFF10302B, 44f, 64f) },
        "bank" to app(flat(0xFFFFFFFF)) { p ->
            p.color = 0xFF101D33.toInt(); drawRoundRect(RectF(30f, 40f, 70f, 80f), 8f, 8f, p); drawRect(24f, 40f, 76f, 48f, p)
            p.color = 0xFFE3001B.toInt(); drawCircle(50f, 27f, 8f, p)
        },
        "cienki napis" to app(flat(0xFFEDEDED)) { p -> word(p, "sklepik", 0xFF3A3A3A, 15f); p.color = 0xFFFF5A1F.toInt(); drawCircle(80f, 52f, 3f, p) },
        "jubiler" to Art { p -> drawColor(0xFFF4F4F4.toInt()); word(p, "ZLOTO", 0xFF333333, 20f, 48f); line(p, 0xFF333333, 1.6f, 38f, 62f, 50f, 78f, 62f, 62f, 38f, 62f) },
        "zegar" to app(Art { p -> drawColor(-1); p.color = 0xFF4285F4.toInt(); drawCircle(50f, 50f, 33f, p) }, mono = Art { p -> line(p, 0xFF000000, 7f, 38f, 46f, 50f, 54f, 66f, 40f) }) { p ->
            line(p, 0xFFFFFFFF, 7f, 50f, 50f, 68f, 38f); line(p, 0xFF0D2A66, 7f, 50f, 50f, 38f, 42f)
        },
        "bialy ptak" to Art { p -> drawColor(0xFFF07A1A.toInt()); p.color = -1; drawCircle(45f, 45f, 18f, p); drawRect(40f, 45f, 72f, 80f, p) },
        "dwa pola" to Art { p -> drawColor(0xFFE4002B.toInt()); p.color = -1; drawRect(-25f, 62f, 125f, 125f, p); drawOval(RectF(28f, 20f, 72f, 45f), p); word(p, "KONTO", 0xFFE4002B, 18f, 84f) },
        "gradient" to Art { p ->
            p.shader = LinearGradient(0f, 0f, 100f, 100f, 0xFFFF5A3C.toInt(), 0xFFE0218A.toInt(), Shader.TileMode.CLAMP); drawRect(-25f, -25f, 125f, 125f, p); p.shader = null
            line(p, 0xFFFFFFFF, 6f, 26f, 40f, 74f, 40f, 80f, 82f, 20f, 82f, 26f, 40f); line(p, 0xFFFFD21F, 9f, 34f, 58f, 47f, 72f, 72f, 50f)
        },
        "granat na zoltym" to app(flat(0xFFFFDB00)) { p -> p.color = 0xFF0058A3.toInt(); drawOval(RectF(18f, 34f, 82f, 66f), p); word(p, "MEBLE", 0xFFFFDB00, 14f) },
        "czerwona litera" to app(flat(0xFF000000)) { p -> p.color = 0xFFB1060F.toInt(); drawRect(32f, 20f, 45f, 80f, p); drawRect(56f, 20f, 69f, 80f, p); p.color = 0xFFE50914.toInt(); drawPath(Path().apply { moveTo(32f, 20f); lineTo(45f, 20f); lineTo(69f, 80f); lineTo(56f, 80f); close() }, p) },
        "przegladarka" to app(flat(0xFFFFFFFF)) { p ->
            val r = RectF(20f, 20f, 80f, 80f); p.color = 0xFFEA4335.toInt(); drawArc(r, 210f, 120f, true, p); p.color = 0xFFFBBC04.toInt(); drawArc(r, 330f, 120f, true, p); p.color = 0xFF34A853.toInt(); drawArc(r, 90f, 120f, true, p)
            p.color = -1; drawCircle(50f, 50f, 15f, p); p.color = 0xFF4285F4.toInt(); drawCircle(50f, 50f, 11.5f, p)
        },
        "ciemna tarcza" to app(flat(0xFF000000)) { p -> p.color = 0xFF16181C.toInt(); drawCircle(50f, 50f, 38f, p); p.color = -1; drawPath(Path().apply { moveTo(42f, 34f); lineTo(68f, 50f); lineTo(42f, 66f); close() }, p) },
        "bialy znak" to app(flat(0xFF25D366)) { p -> p.color = -1; p.style = Paint.Style.STROKE; p.strokeWidth = 7f; drawCircle(50f, 50f, 24f, p) },
        "twarz" to app(flat(0xFFFFFFFF)) { p -> p.color = 0xFFC8102E.toInt(); drawRect(25f, 25f, 38f, 75f, p); drawRect(62f, 25f, 75f, 75f, p); p.color = 0xFF111111.toInt(); drawCircle(50f, 45f, 13f, p); p.color = -1; drawCircle(50f, 46f, 8f, p); word(p, "BAR", 0xFF111111, 13f, 73f) },
        "szeroki napis" to app(flat(0xFFFF5A00)) { p -> word(p, "zakupy", 0xFFFFFFFF, 20f) },
    )
}
