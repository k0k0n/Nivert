package app.nivert.launcher

import kotlin.math.abs

/**
 * Jak czysto postać jest wycięta ze zdjęcia. Przy wyraźnej postaci sieć zostawia wąski, miękki brzeg. Gdy zdjęcie zlewa się w jedno,
 * zostaje z niej mgła i strzępy: na samej tapecie tego nie widać, ale na nieprzezroczystej karcie wyglądają jak brud.
 * Progi pochodzą z pomiarów na kilkudziesięciu bardzo różnych zdjęciach.
 */
internal class CutQuality(
    /** Siatka [W] na dowolną wysokość: 1 tam, gdzie wycięcie zostaje, 0 na mgle i strzępach. */
    val keep: FloatArray, val h: Int,
    /** Jaka część wycięcia to mgła i strzępy. */
    val lost: Float,
    /** To samo i wyrazistość brzegu w siatce [DepthPhoto.COVER_W]×[DepthPhoto.COVER_H], zob. [CutMap]. */
    val map: CutMap
) {
    companion object {
        const val W = 393

        /** Powyżej tego postać jest zgadywana: zdjęcie rusza się wtedy w całości i nic nie wchodzi przed zegar. */
        const val TOO_VAGUE = 0.12f

        /** [alpha] i trzy płaszczyzny [rgb] w rozmiarze [W]×[h]. */
        fun of(alpha: FloatArray, rgb: Array<FloatArray>, h: Int): CutQuality {
            val w = W
            val n = w * h
            val r = w / 60
            fun soft(i: Int) = alpha[i] > 0.08f && alpha[i] < 0.92f
            // Miękki pas szerszy niż zwykły brzeg to mgła. Druga średnia wraca z niej do krawędzi pasa.
            val middle = DepthLayers.box(FloatArray(n) { if (soft(it)) 1f else 0f }, w, h, r)
            val fog = DepthLayers.box(FloatArray(n) { if (middle[it] > 0.8f) 1f else 0f }, w, h, r)
            val clean = FloatArray(n) { if (fog[it] > 0.02f && alpha[it] < 0.92f) 0f else alpha[it] }
            val scrap = DepthLayers.box(scraps(clean, w, h), w, h, 3)
            for (i in 0 until n) if (scrap[i] > 0.001f) clean[i] = 0f
            val total = alpha.sum().coerceAtLeast(1f)

            val inside = BooleanArray(n) { clean[it] > 0.5f }
            fun grown(by: Int) = DepthLayers.box(FloatArray(n) { if (inside[it]) 1f else 0f }, w, h, by)
            val near = grown(3); val far = grown(9)
            // Kolory po obu stronach brzegu, bez samego pasa przejścia.
            val within = FloatArray(n) { if (near[it] > 0.999f && far[it] < 0.999f) 1f else 0f }
            val beyond = FloatArray(n) { if (near[it] < 0.001f && far[it] > 0.001f) 1f else 0f }
            val inSum = DepthLayers.box(within, w, h, LOOK); val outSum = DepthLayers.box(beyond, w, h, LOOK)
            val inRgb = Array(3) { c -> DepthLayers.box(FloatArray(n) { rgb[c][it] * within[it] }, w, h, LOOK) }
            val outRgb = Array(3) { c -> DepthLayers.box(FloatArray(n) { rgb[c][it] * beyond[it] }, w, h, LOOK) }
            val map = CutMap()
            for (i in 0 until n) {
                val cell = (i / w * DepthPhoto.COVER_H / h) * DepthPhoto.COVER_W + i % w * DepthPhoto.COVER_W / w
                map.raw[cell] += alpha[i]
                map.lost[cell] += alpha[i] - clean[i]
                val isEdge = inside[i] && (i % w > 0 && !inside[i - 1] || i % w < w - 1 && !inside[i + 1] || i >= w && !inside[i - w] || i < n - w && !inside[i + w])
                if (!isEdge || inSum[i] < 0.03f || outSum[i] < 0.03f) continue
                map.edge[cell] += 1f
                if ((0 until 3).maxOf { abs(inRgb[it][i] / inSum[i] - outRgb[it][i] / outSum[i]) } < FAINT) map.faint[cell] += 1f
            }
            val keep = DepthLayers.box(FloatArray(n) { if (alpha[it] > 0f && clean[it] == 0f) 0f else 1f }, w, h, 1)
            return CutQuality(keep, h, 1f - clean.sum() / total, map)
        }

        /** 1 na kawałkach dużo mniejszych od największego: oderwany guzik albo plama w rogu to nie jest druga postać. */
        private fun scraps(alpha: FloatArray, w: Int, h: Int): FloatArray {
            val part = IntArray(w * h)
            val sizes = arrayListOf(0)
            val queue = IntArray(w * h)
            for (start in alpha.indices) {
                if (part[start] != 0 || alpha[start] <= 0.3f) continue
                val id = sizes.size
                var end = 1
                queue[0] = start
                part[start] = id
                var at = 0
                while (at < end) {
                    val i = queue[at++]
                    fun visit(j: Int) { if (part[j] == 0 && alpha[j] > 0.3f) { part[j] = id; queue[end++] = j } }
                    if (i % w > 0) visit(i - 1)
                    if (i % w < w - 1) visit(i + 1)
                    if (i >= w) visit(i - w)
                    if (i < alpha.size - w) visit(i + w)
                }
                sizes += end
            }
            val least = sizes.max() * 0.06f
            return FloatArray(w * h) { if (part[it] != 0 && sizes[part[it]] < least) 1f else 0f }
        }

        private const val LOOK = 12
        private const val FAINT = 0.10f
    }
}

/** Jakość wycięcia miejsce po miejscu, żeby ocenić sam kawałek pod kartą. */
internal class CutMap {
    val raw = FloatArray(SIZE)
    val lost = FloatArray(SIZE)
    val edge = FloatArray(SIZE)
    val faint = FloatArray(SIZE)

    val all: List<FloatArray> get() = listOf(raw, lost, edge, faint)

    /** Czy w tym polu (ułamki ekranu, jak w [DepthLayers.covered]) postać ma czysty i wyraźny brzeg, więc może stanąć na obcym tle. */
    fun isCrisp(left: Float, top: Float, right: Float, bottom: Float, zoom: Float): Boolean {
        fun sum(of: FloatArray) = DepthLayers.covered(of, DepthPhoto.COVER_W, DepthPhoto.COVER_H, left, top, right, bottom, zoom)
        return sum(lost) <= 0.03f * sum(raw) && sum(faint) <= 0.30f * sum(edge)
    }

    companion object {
        const val SIZE = DepthPhoto.COVER_W * DepthPhoto.COVER_H
    }
}
