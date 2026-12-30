package app.nivert.launcher

import kotlin.math.max
import kotlin.math.min

/** Obróbka zdjęcia na warstwy: czysta matematyka na tablicach, bez Androida, żeby dało się ją sprawdzić w testach. */
internal object DepthLayers {
    /** Maska po wyborze kadru: tyle punktów wszerz co sieć, a w pionie więcej, bo tapeta jest wysoka. */
    const val MASK_W = PhotoCutout.SIZE
    const val MASK_H = PhotoCutout.SIZE * 3 / 2

    /** Od tego miejsca w dół zaczyna się drugi kadr. */
    const val LOWER = 0.35f

    /** O ile rozjaśnić zdjęcie dla sieci (wykładnik). Na ciemnym widziała samą jasną głowę, a reszty postaci nie. */
    fun lift(brightness: Float): Float = (0.5f + (brightness - 0.15f) * 2f).coerceIn(0.5f, 1f)

    /** Ocena maski: dużo pewnych miejsc, mało niepewnych i nic uciętego górną krawędzią kadru. */
    fun score(mask: FloatArray, w: Int, h: Int, cutTop: Boolean): Float {
        // Drugi kadr zajmuje tylko część zdjęcia, więc jego udziały liczą się od całości.
        val share = if (cutTop) 1f - LOWER else 1f
        val sure = mask.count { it > 0.6f } / mask.size.toFloat() * share
        val unsure = mask.count { it > 0.1f && it <= 0.6f } / mask.size.toFloat() * share
        val edge = h / 40
        // Postać dotyka górnej krawędzi kadru, więc jej czubek został nad nim.
        if (cutTop && (0 until w * edge).count { mask[it] > 0.4f } > w * edge / 50) return -1f
        return sure - 1.2f * unsure
    }

    /** Maska dolnego kadru wstawiona na swoje miejsce w całym zdjęciu. */
    fun lowerInWhole(mask: FloatArray, w: Int, h: Int): FloatArray = FloatArray(MASK_W * MASK_H) { i ->
        val y = (i / MASK_W + 0.5f) / MASK_H
        if (y < LOWER) 0f else at(mask, w, h, (i % MASK_W + 0.5f) / MASK_W, (y - LOWER) / (1f - LOWER))
    }

    /**
     * Czy sieć naprawdę coś znalazła. Prawie pusta albo prawie pełna maska to krajobraz lub zdjęcie z bardzo bliska,
     * a maska pełna niepewnych miejsc rozmazałaby zdjęcie.
     */
    fun hasSubject(mask: FloatArray): Boolean {
        val sure = mask.count { it > 0.6f }
        val unsure = mask.count { it > 0.1f && it <= 0.6f }
        return sure / mask.size.toFloat() in 0.018f..0.72f && unsure < sure * 1.4f
    }

    /**
     * Maska z sieci jest mała i ma rozmyty brzeg. Filtr prowadzony dopasowuje ją do krawędzi widocznych na zdjęciu.
     * [guide] to jasność zdjęcia w tym samym rozmiarze.
     */
    fun refine(mask: FloatArray, guide: FloatArray, w: Int, h: Int, radius: Int = max(2, w / 60), noise: Float = 0.0004f): FloatArray {
        val meanG = box(guide, w, h, radius)
        val meanM = box(mask, w, h, radius)
        val corrGG = box(FloatArray(w * h) { guide[it] * guide[it] }, w, h, radius)
        val corrGM = box(FloatArray(w * h) { guide[it] * mask[it] }, w, h, radius)
        val a = FloatArray(w * h) { (corrGM[it] - meanG[it] * meanM[it]) / (corrGG[it] - meanG[it] * meanG[it] + noise) }
        val b = FloatArray(w * h) { meanM[it] - a[it] * meanG[it] }
        val meanA = box(a, w, h, radius)
        val meanB = box(b, w, h, radius)
        return FloatArray(w * h) { smooth((meanA[it] * guide[it] + meanB[it] - 0.28f) / 0.5f) }
    }

    /** Średnia z kwadratu, liczona sumą kroczącą, więc promień nic nie kosztuje. */
    fun box(v: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        fun pass(from: FloatArray, length: Int, lines: Int, step: Int, lineStep: Int): FloatArray {
            val to = FloatArray(from.size)
            for (line in 0 until lines) {
                val start = line * lineStep
                var sum = 0f
                for (i in 0..min(r, length - 1)) sum += from[start + i * step]
                var count = min(r, length - 1) + 1
                for (i in 0 until length) {
                    to[start + i * step] = sum / count
                    if (i + r + 1 < length) { sum += from[start + (i + r + 1) * step]; count++ }
                    if (i - r >= 0) { sum -= from[start + (i - r) * step]; count-- }
                }
            }
            return to
        }
        return pass(pass(v, w, h, 1, w), h, w, w, 1)
    }

    const val FIELD_W = 25
    const val FIELD_H = 53

    /**
     * Jak mocno tło ma jechać razem z postacią: 0 to samo tło, 1 ten sam ruch co postać. Siatka [FIELD_W]×[FIELD_H] na całe zdjęcie.
     * Postać na czymś stoi, więc od jej stóp w dół ziemia rusza się z nią. Tak samo miejsca, których sieć nie była pewna:
     * to zwykle ciemna noga albo ręka i odjeżdżały od reszty ciała. I tak samo wnęki otoczone postacią z kilku stron:
     * ciemny środek plecaka sieć brała za las, więc krawędzie jechały, a środek zostawał. [mask] to surowa maska z sieci.
     */
    fun field(mask: FloatArray, w: Int, h: Int): FloatArray {
        val rows = FloatArray(h) { y -> (0 until w).count { mask[y * w + it] > 0.5f } / w.toFloat() }
        val bottom = rows.indexOfLast { it > 0.03f }
        val top = rows.indexOfFirst { it > 0.03f }
        if (bottom < 0) return FloatArray(FIELD_W * FIELD_H)
        val unsure = box(box(FloatArray(w * h) { if (mask[it] in 0.04f..0.6f) 1f else 0f }, w, h, w / 26), w, h, w / 20)
        val near = box(box(mask, w, h, w / 18), w, h, w / 18)
        val sure = BooleanArray(w * h) { mask[it] > 0.35f }
        // Trochę szerzej niż postać i z łagodnym brzegiem: zbyt ostre przejście pofałdowałoby siatkę przy mocnym przechyle.
        val filled = close(sure, w, h, w / 11, h / 14)
        val wide = box(FloatArray(w * h) { if (filled[it]) 1f else 0f }, w, h, w / 40)
        val inside = box(box(FloatArray(w * h) { if (wide[it] > 0.001f) 1f else 0f }, w, h, w / 36), w, h, w / 36)
        val rise = (bottom - top) * 0.45f
        return FloatArray(FIELD_W * FIELD_H) { i ->
            val x = (i % FIELD_W) / (FIELD_W - 1f)
            val y = (i / FIELD_W) / (FIELD_H - 1f)
            val ground = smooth((y * h - (bottom - rise)) / rise.coerceAtLeast(1f))
            maxOf(maxOf(ground, smooth(at(inside, w, h, x, y) * 1.25f)), smooth(at(unsure, w, h, x, y) * 1.7f), 0.55f * smooth(at(near, w, h, x, y) * 1.6f))
        }.also(::ease)
    }

    /** Większa różnica między sąsiadami przesunęłaby przy pełnym przechyle jeden punkt siatki za drugi i tło by się pofałdowało. */
    private const val STEEPEST = 0.6f

    private fun ease(field: FloatArray) {
        fun raise(i: Int, from: Int) { field[i] = max(field[i], field[from] - STEEPEST) }
        for (y in 0 until FIELD_H) for (x in 0 until FIELD_W) {
            val i = y * FIELD_W + x
            if (x > 0) raise(i, i - 1)
            if (y > 0) raise(i, i - FIELD_W)
        }
        for (y in FIELD_H - 1 downTo 0) for (x in FIELD_W - 1 downTo 0) {
            val i = y * FIELD_W + x
            if (x < FIELD_W - 1) raise(i, i + 1)
            if (y < FIELD_H - 1) raise(i, i + FIELD_W)
        }
    }

    /** Zamyka wnęki i szpary węższe niż dwa promienie: najpierw powiększa kształt, a potem zmniejsza go z powrotem. */
    fun close(shape: BooleanArray, w: Int, h: Int, rx: Int, ry: Int): BooleanArray {
        fun spread(v: BooleanArray, value: Boolean): BooleanArray {
            fun pass(from: BooleanArray, length: Int, lines: Int, step: Int, lineStep: Int, r: Int) = BooleanArray(from.size) { !value }.also { to ->
                for (line in 0 until lines) {
                    var until = -1
                    for (i in 0 until length) { if (from[line * lineStep + i * step] == value) until = i + r; if (i <= until) to[line * lineStep + i * step] = value }
                    until = length
                    for (i in length - 1 downTo 0) { if (from[line * lineStep + i * step] == value) until = i - r; if (i >= until) to[line * lineStep + i * step] = value }
                }
            }
            return pass(pass(v, w, h, 1, w, rx), h, w, w, 1, ry)
        }
        return spread(spread(shape, true), false)
    }

    /** Skalowanie z łagodnym przejściem między punktami. */
    fun scale(v: FloatArray, w: Int, h: Int, toW: Int, toH: Int): FloatArray = FloatArray(toW * toH).also { out ->
        for (y in 0 until toH) for (x in 0 until toW) out[y * toW + x] = at(v, w, h, (x + 0.5f) / toW, (y + 0.5f) / toH)
    }

    /** Wartość w miejscu podanym w ułamkach szerokości i wysokości. */
    fun at(v: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
        val fx = (x * w - 0.5f).coerceIn(0f, w - 1f)
        val fy = (y * h - 0.5f).coerceIn(0f, h - 1f)
        val x0 = fx.toInt(); val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
        val dx = fx - x0; val dy = fy - y0
        return (v[y0 * w + x0] * (1 - dx) + v[y0 * w + x1] * dx) * (1 - dy) + (v[y1 * w + x0] * (1 - dx) + v[y1 * w + x1] * dx) * dy
    }

    /** Powiększa zaznaczony obszar o [r] punktów, żeby pod domalowanym tłem nie została obwódka postaci. */
    fun grow(alpha: FloatArray, w: Int, h: Int, r: Int): BooleanArray {
        val near = box(FloatArray(w * h) { if (alpha[it] > 0.04f) 1f else 0f }, w, h, r)
        return BooleanArray(w * h) { near[it] > 0.001f }
    }

    /**
     * Domalowuje tło w dziurze po postaci: kolory z jej brzegu rozchodzą się do środka przez coraz mniejsze kopie obrazu.
     * Widać tylko wąski pasek przy krawędzi, bo tyle odsłania ruch. [rgb] to trzy płaszczyzny.
     */
    fun fill(rgb: Array<FloatArray>, hole: BooleanArray, w: Int, h: Int) {
        class Level(val w: Int, val h: Int, val c: Array<FloatArray>, val known: FloatArray)
        val levels = ArrayList<Level>()
        levels += Level(w, h, Array(3) { c -> FloatArray(w * h) { if (hole[it]) 0f else rgb[c][it] } }, FloatArray(w * h) { if (hole[it]) 0f else 1f })
        while (levels.last().let { it.w > 1 || it.h > 1 }) {
            val from = levels.last()
            val nw = (from.w + 1) / 2; val nh = (from.h + 1) / 2
            val next = Level(nw, nh, Array(3) { FloatArray(nw * nh) }, FloatArray(nw * nh))
            for (y in 0 until nh) for (x in 0 until nw) {
                var sum = 0f
                val i = y * nw + x
                for (yy in 2 * y..min(2 * y + 1, from.h - 1)) for (xx in 2 * x..min(2 * x + 1, from.w - 1)) {
                    val j = yy * from.w + xx
                    sum += from.known[j]
                    for (c in 0 until 3) next.c[c][i] += from.c[c][j] * from.known[j]
                }
                if (sum > 0f) { for (c in 0 until 3) next.c[c][i] /= sum; next.known[i] = min(1f, sum) }
            }
            levels += next
        }
        for (n in levels.size - 2 downTo 0) {
            val fine = levels[n]; val rough = levels[n + 1]
            for (y in 0 until fine.h) for (x in 0 until fine.w) {
                val i = y * fine.w + x
                if (fine.known[i] >= 1f) continue
                for (c in 0 until 3) {
                    val guess = at(rough.c[c], rough.w, rough.h, (x + 0.5f) / fine.w, (y + 0.5f) / fine.h)
                    fine.c[c][i] = fine.c[c][i] * fine.known[i] + guess * (1f - fine.known[i])
                }
            }
        }
        for (c in 0 until 3) for (i in hole.indices) if (hole[i]) rgb[c][i] = levels[0].c[c][i]
    }

    /** Ile pola zasłania postać, 0..1. [cover] to pomniejszona maska, pole w ułamkach ekranu, a [zoom] mówi, jak bardzo zdjęcie jest na nim powiększone. */
    fun covered(cover: FloatArray, w: Int, h: Int, left: Float, top: Float, right: Float, bottom: Float, zoom: Float = 1f): Float {
        fun inPhoto(at: Float) = 0.5f + (at - 0.5f) / zoom
        val x0 = (inPhoto(left) * w).toInt().coerceIn(0, w - 1); val x1 = (inPhoto(right) * w).toInt().coerceIn(x0, w - 1)
        val y0 = (inPhoto(top) * h).toInt().coerceIn(0, h - 1); val y1 = (inPhoto(bottom) * h).toInt().coerceIn(y0, h - 1)
        var sum = 0f
        for (y in y0..y1) for (x in x0..x1) sum += cover[y * w + x]
        return sum / ((x1 - x0 + 1) * (y1 - y0 + 1))
    }

    /** Postać może zasłonić kawałek zegara, ale godzina ma być czytelna. Gdy zasłania za dużo, zostaje za zegarem. [now] = co było dotąd. */
    fun beforeClock(covered: Float, now: Boolean?): Boolean = covered < when (now) {
        // Zapas w obie strony: zmiana minuty lekko zmienia szerokość cyfr, a postać nie ma przez to przeskakiwać.
        null -> 0.40f
        true -> 0.47f
        false -> 0.33f
    }
}
