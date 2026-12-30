package app.nivert.launcher

import java.io.DataInputStream
import java.io.InputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Znajduje na zdjęciu to, co jest z przodu: postać, zwierzę, przedmiot. Liczy sieć U²-Net (wersja mała, licencja Apache 2.0)
 * w całości w telefonie. Zdjęcie nigdzie nie wychodzi. Gotowe biblioteki do tego ważą więcej niż cały launcher,
 * a sieć składa się z sześciu prostych działań, więc są tu napisane wprost.
 */
internal class PhotoCutout private constructor(private val ops: Array<Op>) {
    private class Op(
        val kind: Int, val inputs: IntArray, val channels: Int, val height: Int, val width: Int,
        val kernel: Int = 0, val dilation: Int = 1, val relu: Boolean = false, val bias: FloatArray? = null, val weights: FloatArray? = null
    )

    private class Tensor(val c: Int, val h: Int, val w: Int, val data: FloatArray)

    /** [rgb]: trzy płaszczyzny [SIZE]×[SIZE], wartości 0..1. Wynik: jak bardzo punkt należy do pierwszego planu, 0..1. */
    fun mask(rgb: FloatArray, stopped: () -> Boolean = { false }): FloatArray? {
        require(rgb.size == 3 * SIZE * SIZE)
        val input = FloatArray(rgb.size)
        for (c in 0 until 3) for (i in 0 until SIZE * SIZE) input[c * SIZE * SIZE + i] = (rgb[c * SIZE * SIZE + i] - MEAN[c]) / SPREAD[c]
        // Obraz pośredni jest zwalniany zaraz po ostatnim użyciu, bo wszystkie naraz zajęłyby setki megabajtów.
        val lastUse = IntArray(ops.size + 1)
        ops.forEachIndexed { i, op -> op.inputs.forEach { lastUse[it] = i } }
        val made = arrayOfNulls<Tensor>(ops.size + 1)
        made[0] = Tensor(3, SIZE, SIZE, input)
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_THREADS)
        val pool = Executors.newFixedThreadPool(threads) { job -> Thread(job, "wycinanie").apply { priority = Thread.MIN_PRIORITY + 1 } }
        try {
            ops.forEachIndexed { i, op ->
                if (stopped()) return null
                val from = op.inputs.map { made[it]!! }
                val out = Tensor(op.channels, op.height, op.width, FloatArray(op.channels * op.height * op.width))
                when (op.kind) {
                    CONV -> pool.each(op.channels) { conv(op, from[0], out, it) }
                    POOL -> pool.each(op.channels) { pool(from[0], out, it) }
                    RESIZE -> pool.each(op.channels) { resize(from[0], out, it) }
                    CONCAT -> from.fold(0) { at, t -> t.data.copyInto(out.data, at); at + t.data.size }
                    ADD -> for (k in out.data.indices) out.data[k] = from[0].data[k] + from[1].data[k]
                    SIGMOID -> for (k in out.data.indices) out.data[k] = 1f / (1f + exp(-from[0].data[k]))
                    else -> error("Nieznane działanie ${op.kind}")
                }
                made[i + 1] = out
                op.inputs.forEach { if (lastUse[it] == i) made[it] = null }
            }
        } finally {
            pool.shutdownNow()
        }
        return made[ops.size]!!.data
    }

    private inline fun ExecutorService.each(count: Int, crossinline work: (Int) -> Unit) {
        invokeAll(List(count) { i -> Callable { work(i) } }).forEach { it.get() }
    }

    private fun conv(op: Op, from: Tensor, out: Tensor, channel: Int) {
        val w = from.w
        val h = from.h
        val weights = op.weights!!
        val target = out.data
        val base = channel * w * h
        target.fill(op.bias!![channel], base, base + w * h)
        val k = op.kernel
        for (c in 0 until from.c) {
            val source = from.data
            val plane = c * w * h
            var at = (channel * from.c + c) * k * k
            for (ky in 0 until k) for (kx in 0 until k) {
                val weight = weights[at++]
                if (weight == 0f) continue
                val dy = (ky - k / 2) * op.dilation
                val dx = (kx - k / 2) * op.dilation
                val left = max(0, -dx)
                val right = min(w, w - dx)
                for (y in max(0, -dy) until min(h, h - dy)) addScaled(target, base + y * w + left, source, plane + (y + dy) * w + dx + left, right - left, weight)
            }
        }
        if (op.relu) for (i in base until base + w * h) if (target[i] < 0f) target[i] = 0f
    }

    /** Osobno, bo tak prostą pętlę telefon liczy po kilka liczb naraz. */
    private fun addScaled(target: FloatArray, to: Int, source: FloatArray, from: Int, count: Int, weight: Float) {
        for (i in 0 until count) target[to + i] += source[from + i] * weight
    }

    private fun pool(from: Tensor, out: Tensor, channel: Int) {
        val a = from.data
        for (y in 0 until out.h) for (x in 0 until out.w) {
            val row = channel * from.w * from.h + 2 * y * from.w
            var best = a[row + 2 * x]
            if (2 * x + 1 < from.w) best = max(best, a[row + 2 * x + 1])
            if (2 * y + 1 < from.h) {
                best = max(best, a[row + from.w + 2 * x])
                if (2 * x + 1 < from.w) best = max(best, a[row + from.w + 2 * x + 1])
            }
            out.data[channel * out.w * out.h + y * out.w + x] = best
        }
    }

    private fun resize(from: Tensor, out: Tensor, channel: Int) {
        val plane = channel * from.w * from.h
        val base = channel * out.w * out.h
        for (y in 0 until out.h) {
            val fy = if (out.h > 1) ((y + 0.5f) * from.h / out.h - 0.5f).coerceIn(0f, from.h - 1f) else 0f
            val y0 = fy.toInt()
            val y1 = min(y0 + 1, from.h - 1)
            for (x in 0 until out.w) {
                val fx = if (out.w > 1) ((x + 0.5f) * from.w / out.w - 0.5f).coerceIn(0f, from.w - 1f) else 0f
                val x0 = fx.toInt()
                val x1 = min(x0 + 1, from.w - 1)
                val top = from.data[plane + y0 * from.w + x0] * (1f - (fx - x0)) + from.data[plane + y0 * from.w + x1] * (fx - x0)
                val low = from.data[plane + y1 * from.w + x0] * (1f - (fx - x0)) + from.data[plane + y1 * from.w + x1] * (fx - x0)
                out.data[base + y * out.w + x] = top * (1f - (fy - y0)) + low * (fy - y0)
            }
        }
    }

    companion object {
        const val SIZE = 320
        private const val MAX_THREADS = 6
        private const val CONV = 1
        private const val POOL = 2
        private const val RESIZE = 3
        private const val CONCAT = 4
        private const val ADD = 5
        private const val SIGMOID = 6
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val SPREAD = floatArrayOf(0.229f, 0.224f, 0.225f)

        fun read(stream: InputStream): PhotoCutout = DataInputStream(stream.buffered(1 shl 16)).use { file ->
            class Head(val kind: Int, val inputs: IntArray, val c: Int, val h: Int, val w: Int, val kernel: Int, val dilation: Int, val relu: Boolean, val from: Int)
            val heads = List(file.readUnsignedShort()) {
                val kind = file.readUnsignedByte()
                val inputs = IntArray(file.readUnsignedByte()) { file.readUnsignedShort() }
                val c = file.readUnsignedShort()
                val h = file.readUnsignedShort()
                val w = file.readUnsignedShort()
                if (kind != CONV) Head(kind, inputs, c, h, w, 0, 1, false, 0)
                else Head(kind, inputs, c, h, w, file.readUnsignedByte(), file.readUnsignedByte(), file.readUnsignedByte() == 1, file.readUnsignedShort())
            }
            PhotoCutout(Array(heads.size) { i ->
                val head = heads[i]
                if (head.kind != CONV) Op(head.kind, head.inputs, head.c, head.h, head.w)
                else {
                    val bias = FloatArray(head.c) { file.readFloat() }
                    val weights = FloatArray(head.c * head.from * head.kernel * head.kernel) { half(file.readUnsignedShort()) }
                    Op(head.kind, head.inputs, head.c, head.h, head.w, head.kernel, head.dilation, head.relu, bias, weights)
                }
            })
        }

        /** Liczba zapisana w 16 bitach. */
        internal fun half(bits: Int): Float {
            val sign = if (bits and 0x8000 != 0) -1f else 1f
            val power = bits shr 10 and 0x1F
            val rest = bits and 0x3FF
            return sign * when (power) {
                0 -> rest / 16_777_216f
                31 -> if (rest == 0) Float.POSITIVE_INFINITY else Float.NaN
                else -> Float.fromBits((power + 112 shl 23) or (rest shl 13))
            }
        }
    }
}
