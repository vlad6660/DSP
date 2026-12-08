package app.carsound

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/**
 * QR-код без библиотек: байтовый режим, коррекция M (~15 % можно испачкать/закрыть), версии 1–10 (до 213 байт).
 * Алгоритм — по стандарту ISO/IEC 18004: Рида–Соломона над GF(256), зигзаг размещения, 8 масок со штрафами.
 */
object Qr {
    // по версиям 1…10, коррекция M: байт коррекции на блок, блоков в 1-й группе и данных в них, блоков во 2-й и данных в них
    private val EC = intArrayOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26)
    private val G1 = arrayOf(intArrayOf(1, 16), intArrayOf(1, 28), intArrayOf(1, 44), intArrayOf(2, 32), intArrayOf(2, 43),
        intArrayOf(4, 27), intArrayOf(4, 31), intArrayOf(2, 38), intArrayOf(3, 36), intArrayOf(4, 43))
    private val G2 = arrayOf(intArrayOf(0, 0), intArrayOf(0, 0), intArrayOf(0, 0), intArrayOf(0, 0), intArrayOf(0, 0),
        intArrayOf(0, 0), intArrayOf(0, 0), intArrayOf(2, 39), intArrayOf(2, 37), intArrayOf(1, 44))
    private val ALIGN = arrayOf(intArrayOf(), intArrayOf(6, 18), intArrayOf(6, 22), intArrayOf(6, 26), intArrayOf(6, 30),
        intArrayOf(6, 34), intArrayOf(6, 22, 38), intArrayOf(6, 24, 42), intArrayOf(6, 26, 46), intArrayOf(6, 28, 50))

    /** Матрица [строка][столбец], true — тёмный модуль (без белой рамки). mask = -1 — лучшая по штрафам. */
    fun encode(text: String, mask: Int = -1): Array<BooleanArray> {
        val bytes = text.toByteArray(Charsets.UTF_8)
        var ver = 0
        for (v in 1..10) { val cap = dataCw(v); val bits = 4 + (if (v < 10) 8 else 16) + bytes.size * 8; if (bits <= cap * 8) { ver = v; break } }
        require(ver > 0) { "QR: text too long" }
        val cap = dataCw(ver)
        // биты данных: режим «байты», длина, сами байты, терминатор, добивка
        val bb = ArrayList<Boolean>()
        fun put(v: Int, n: Int) { for (i in n - 1 downTo 0) bb.add((v ushr i) and 1 == 1) }
        put(4, 4); put(bytes.size, if (ver < 10) 8 else 16); for (b in bytes) put(b.toInt() and 0xFF, 8)
        repeat(minOf(4, cap * 8 - bb.size)) { bb.add(false) }
        while (bb.size % 8 != 0) bb.add(false)
        var pad = 0xEC; while (bb.size < cap * 8) { put(pad, 8); pad = pad xor 0xEC xor 0x11 }
        val data = IntArray(cap) { i -> var v = 0; for (k in 0 until 8) v = (v shl 1) or (if (bb[i * 8 + k]) 1 else 0); v }
        val cw = interleave(ver, data)
        val n = 17 + 4 * ver
        val m = Array(n) { BooleanArray(n) }; val fn = Array(n) { BooleanArray(n) }
        fun set(x: Int, y: Int, d: Boolean) { m[y][x] = d; fn[y][x] = true }
        for (i in 0 until n) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, n - 4 to 3, 3 to n - 4))
            for (dy in -4..4) for (dx in -4..4) { val x = cx + dx; val y = cy + dy; if (x in 0 until n && y in 0 until n) { val d = maxOf(Math.abs(dx), Math.abs(dy)); set(x, y, d != 2 && d != 4) } }
        val al = ALIGN[ver - 1]; val last = al.size - 1
        for (i in al.indices) for (j in al.indices) {
            if (i == 0 && j == 0 || i == 0 && j == last || i == last && j == 0) continue
            for (dy in -2..2) for (dx in -2..2) set(al[i] + dx, al[j] + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
        }
        format(n, 0, ::set)   // место под формат (заполним после маски)
        if (ver >= 7) { var r = ver; repeat(12) { r = (r shl 1) xor ((r ushr 11) * 0x1F25) }; val bits = (ver shl 12) or r
            for (i in 0 until 18) { val b = (bits ushr i) and 1 == 1; val a = n - 11 + i % 3; val c = i / 3; set(a, c, b); set(c, a, b) } }
        // зигзаг: пары столбцов справа налево, вверх-вниз по очереди
        var bit = 0; var right = n - 1
        while (right >= 1) { if (right == 6) right = 5
            for (vert in 0 until n) for (j in 0..1) { val x = right - j; val up = ((right + 1) and 2) == 0; val y = if (up) n - 1 - vert else vert
                if (!fn[y][x] && bit < cw.size * 8) { m[y][x] = (cw[bit ushr 3] ushr (7 - (bit and 7))) and 1 == 1; bit++ } }
            right -= 2 }
        var best = mask; if (best < 0) { var bp = Int.MAX_VALUE
            for (k in 0..7) { applyMask(m, fn, k); format(n, k, ::set); val p = penalty(m); if (p < bp) { bp = p; best = k }; applyMask(m, fn, k) } }
        applyMask(m, fn, best); format(n, best, ::set)
        return m
    }

    private fun dataCw(v: Int) = G1[v - 1][0] * G1[v - 1][1] + G2[v - 1][0] * G2[v - 1][1]

    /** Блоки данных + коррекция Рида–Соломона, перемежение по стандарту. */
    private fun interleave(ver: Int, data: IntArray): IntArray {
        val ec = EC[ver - 1]; val blocks = ArrayList<IntArray>(); var p = 0
        for (g in listOf(G1[ver - 1], G2[ver - 1])) repeat(g[0]) { blocks.add(data.copyOfRange(p, p + g[1])); p += g[1] }
        val gen = rsGen(ec); val ecs = blocks.map { rsRem(it, gen, ec) }
        val out = ArrayList<Int>(); val mx = blocks.maxOf { it.size }
        for (i in 0 until mx) for (b in blocks) if (i < b.size) out.add(b[i])
        for (i in 0 until ec) for (e in ecs) out.add(e[i])
        return out.toIntArray()
    }

    private fun gmul(a: Int, b: Int): Int { var x = a; var y = b; var r = 0
        while (y != 0) { if (y and 1 != 0) r = r xor x; x = x shl 1; if (x and 0x100 != 0) x = x xor 0x11D; y = y ushr 1 }
        return r }
    /** Порождающий многочлен (корни α⁰…α^(n−1)), старший коэффициент 1 опущен. */
    private fun rsGen(n: Int): IntArray { val g = IntArray(n); g[n - 1] = 1; var root = 1
        repeat(n) { for (j in 0 until n) { g[j] = gmul(g[j], root); if (j + 1 < n) g[j] = g[j] xor g[j + 1] }; root = gmul(root, 2) }
        return g }
    private fun rsRem(d: IntArray, g: IntArray, n: Int): IntArray { val r = IntArray(n)
        for (b in d) { val f = b xor r[0]; System.arraycopy(r, 1, r, 0, n - 1); r[n - 1] = 0; for (j in 0 until n) r[j] = r[j] xor gmul(g[j], f) }
        return r }

    /** Слова формата (коррекция M = 00 и маска) — две копии. */
    private fun format(n: Int, mask: Int, set: (Int, Int, Boolean) -> Unit) {
        val d = (0 shl 3) or mask; var r = d; repeat(10) { r = (r shl 1) xor ((r ushr 9) * 0x537) }
        val b = ((d shl 10) or r) xor 0x5412
        fun bt(i: Int) = (b ushr i) and 1 == 1
        for (i in 0..5) set(8, i, bt(i)); set(8, 7, bt(6)); set(8, 8, bt(7)); set(7, 8, bt(8)); for (i in 9..14) set(14 - i, 8, bt(i))
        for (i in 0..7) set(n - 1 - i, 8, bt(i)); for (i in 8..14) set(8, n - 15 + i, bt(i)); set(8, n - 8, true)
    }

    private fun applyMask(m: Array<BooleanArray>, fn: Array<BooleanArray>, k: Int) {
        val n = m.size
        for (y in 0 until n) for (x in 0 until n) { if (fn[y][x]) continue
            val inv = when (k) { 0 -> (x + y) % 2 == 0; 1 -> y % 2 == 0; 2 -> x % 3 == 0; 3 -> (x + y) % 3 == 0; 4 -> (x / 3 + y / 2) % 2 == 0
                5 -> x * y % 2 + x * y % 3 == 0; 6 -> (x * y % 2 + x * y % 3) % 2 == 0; else -> ((x + y) % 2 + x * y % 3) % 2 == 0 }
            if (inv) m[y][x] = !m[y][x] }
    }

    /** Штрафы по стандарту: длинные полосы, квадраты 2×2, «как искатель», перекос тёмного. */
    private fun penalty(m: Array<BooleanArray>): Int {
        val n = m.size; var p = 0
        fun line(get: (Int) -> Boolean) { var run = 1
            for (i in 1 until n) { if (get(i) == get(i - 1)) { run++; if (run == 5) p += 3 else if (run > 5) p++ } else run = 1 }
            val pat = booleanArrayOf(true, false, true, true, true, false, true)
            for (i in 0..n - 7) { var ok = true; for (k in 0 until 7) if (get(i + k) != pat[k]) { ok = false; break }
                if (!ok) continue
                val before = (1..4).all { i - it < 0 || !get(i - it) }; val after = (1..4).all { i + 6 + it >= n || !get(i + 6 + it) }
                if (before || after) p += 40 } }
        for (y in 0 until n) line { m[y][it] }
        for (x in 0 until n) line { m[it][x] }
        for (y in 0 until n - 1) for (x in 0 until n - 1) { val c = m[y][x]; if (m[y][x + 1] == c && m[y + 1][x] == c && m[y + 1][x + 1] == c) p += 3 }
        var dark = 0; for (r in m) for (c in r) if (c) dark++
        p += Math.abs(dark * 20 - n * n * 10) / (n * n) * 10
        return p
    }
}

/** QR на экране: чёрное на белом с белой рамкой в 4 модуля (так читают все камеры, в любой теме приложения). */
class QrView(ctx: Context, private val text: String) : View(ctx) {
    private val m = runCatching { Qr.encode(text) }.getOrNull()
    private val pt = Paint().apply { color = Color.BLACK; isAntiAlias = false }
    override fun onDraw(c: Canvas) {
        val mm = m ?: return; val n = mm.size + 8; val s = minOf(width, height); val cell = s / n.toFloat(); val ox = (width - s) / 2f; val oy = (height - s) / 2f
        c.drawColor(Color.TRANSPARENT); pt.color = Color.WHITE; c.drawRect(ox, oy, ox + s, oy + s, pt); pt.color = Color.BLACK
        for (y in mm.indices) for (x in mm.indices) if (mm[y][x]) { val l = ox + (x + 4) * cell; val t = oy + (y + 4) * cell; c.drawRect(l, t, l + cell + 0.5f, t + cell + 0.5f, pt) }
    }
}
