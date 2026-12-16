package id.imki.app.media

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Hapus objek di HP (offline), mirip "content-aware fill":
 * PatchMatch multi-skala (Wexler dkk.) — lubang diisi potongan tekstur dari sekitar foto.
 * Input/output ARGB IntArray biar bisa dites di JVM.
 */
object Inpaint {

    private const val R = 3 // radius patch -> 7x7

    private class Level(val w: Int, val h: Int, val r: IntArray, val g: IntArray, val b: IntArray, val hole: BooleanArray)

    fun run(argb: IntArray, w: Int, h: Int, mask: BooleanArray, onProgress: (Float) -> Unit = {}): IntArray {
        val out = argb.copyOf()
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x]) {
            minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
        }
        if (maxX < 0) return out
        // perlebar lubang sedikit biar tepi objek ikut hilang
        val hole = dilate(mask, w, h, 2)
        // potong area kerja di sekitar lubang
        val hw = maxX - minX + 1; val hh = maxY - minY + 1
        val margin = max(48, (max(hw, hh) * 1.2).toInt())
        val cx0 = max(0, minX - margin); val cy0 = max(0, minY - margin)
        val cx1 = min(w, maxX + margin + 1); val cy1 = min(h, maxY + margin + 1)
        val cw = cx1 - cx0; val ch = cy1 - cy0
        val r = IntArray(cw * ch); val g = IntArray(cw * ch); val b = IntArray(cw * ch); val hm = BooleanArray(cw * ch)
        for (y in 0 until ch) for (x in 0 until cw) {
            val c = argb[(y + cy0) * w + x + cx0]; val i = y * cw + x
            r[i] = (c shr 16) and 255; g[i] = (c shr 8) and 255; b[i] = c and 255
            hm[i] = hole[(y + cy0) * w + x + cx0]
        }
        val res = solve(Level(cw, ch, r, g, b, hm), onProgress)
        for (y in 0 until ch) for (x in 0 until cw) {
            val i = y * cw + x
            if (hm[i]) {
                val o = (y + cy0) * w + x + cx0
                out[o] = (argb[o] and 0xFF000000.toInt()) or (res.r[i] shl 16) or (res.g[i] shl 8) or res.b[i]
            }
        }
        onProgress(1f)
        return out
    }

    fun dilate(m: BooleanArray, w: Int, h: Int, rad: Int): BooleanArray {
        if (rad <= 0) return m.copyOf()
        val tmp = BooleanArray(m.size); val out = BooleanArray(m.size)
        for (y in 0 until h) {
            var last = -10_000
            for (x in 0 until w) { if (m[y * w + x]) last = x; if (x - last <= rad) tmp[y * w + x] = true }
            last = 10_000
            for (x in w - 1 downTo 0) { if (m[y * w + x]) last = x; if (last - x <= rad) tmp[y * w + x] = true }
        }
        for (x in 0 until w) {
            var last = -10_000
            for (y in 0 until h) { if (tmp[y * w + x]) last = y; if (y - last <= rad) out[y * w + x] = true }
            last = 10_000
            for (y in h - 1 downTo 0) { if (tmp[y * w + x]) last = y; if (last - y <= rad) out[y * w + x] = true }
        }
        return out
    }

    private fun down(l: Level): Level {
        val w = max(1, l.w / 2); val h = max(1, l.h / 2)
        val r = IntArray(w * h); val g = IntArray(w * h); val b = IntArray(w * h); val hole = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var sr = 0; var sg = 0; var sb = 0; var n = 0; var any = false
            for (dy in 0..1) for (dx in 0..1) {
                val xx = min(l.w - 1, x * 2 + dx); val yy = min(l.h - 1, y * 2 + dy); val i = yy * l.w + xx
                if (l.hole[i]) any = true else { sr += l.r[i]; sg += l.g[i]; sb += l.b[i]; n++ }
            }
            val o = y * w + x
            hole[o] = any
            if (n > 0) { r[o] = sr / n; g[o] = sg / n; b[o] = sb / n }
        }
        return Level(w, h, r, g, b, hole)
    }

    /** Isi awal lubang di level paling kasar: rata-rata tetangga, dari tepi ke dalam. */
    private fun onionFill(l: Level) {
        val known = BooleanArray(l.w * l.h) { !l.hole[it] }
        var remaining = l.hole.count { it }
        var guard = 0
        while (remaining > 0 && guard++ < 4096) {
            val newly = mutableListOf<Int>()
            for (y in 0 until l.h) for (x in 0 until l.w) {
                val i = y * l.w + x
                if (known[i]) continue
                var sr = 0; var sg = 0; var sb = 0; var n = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= l.w || yy >= l.h) continue
                    val j = yy * l.w + xx
                    if (known[j]) { sr += l.r[j]; sg += l.g[j]; sb += l.b[j]; n++ }
                }
                if (n > 0) { l.r[i] = sr / n; l.g[i] = sg / n; l.b[i] = sb / n; newly += i }
            }
            if (newly.isEmpty()) break
            newly.forEach { known[it] = true }
            remaining -= newly.size
        }
    }

    private fun solve(full: Level, onProgress: (Float) -> Unit): Level {
        val pyr = mutableListOf(full)
        while (true) {
            val l = pyr.last()
            if (min(l.w, l.h) < 4 * (2 * R + 1)) break
            val holeCount = l.hole.count { it }
            // cukup kasar kalau lubangnya sudah kecil
            if (pyr.size > 1 && holeCount < 60) break
            pyr += down(l)
        }
        onionFill(pyr.last())
        var nnf: IntArray? = null
        var prev: Level? = null
        val rnd = Random(7)
        for (li in pyr.indices.reversed()) {
            val l = pyr[li]
            val valid = validCenters(l)
            val validList = valid.indices.filter { valid[it] }.toIntArray()
            if (validList.isEmpty()) { if (li == 0) onionFill(l); continue }
            val region = dilate(l.hole, l.w, l.h, R) // pusat patch yang menyentuh lubang
            val cur = IntArray(l.w * l.h) { -1 }
            for (i in region.indices) if (region[i]) {
                var q = -1
                val pv = nnf; val pl = prev
                if (pv != null && pl != null) {
                    val x = i % l.w; val y = i / l.w
                    val px = min(pl.w - 1, x / 2); val py = min(pl.h - 1, y / 2)
                    val pq = pv[py * pl.w + px]
                    if (pq >= 0) {
                        val qx = min(l.w - 1, (pq % pl.w) * 2 + (x and 1)); val qy = min(l.h - 1, (pq / pl.w) * 2 + (y and 1))
                        val c = qy * l.w + qx
                        if (valid[c]) q = c
                    }
                }
                cur[i] = if (q >= 0) q else validList[rnd.nextInt(validList.size)]
            }
            if (prev != null) vote(l, region, cur)
            val holeN = l.hole.count { it }
            val em = when { li == 0 && holeN > 60_000 -> 2; li == 0 -> 3; else -> 5 }
            val pm = if (holeN > 60_000) 2 else 4
            repeat(em) { e ->
                val dist = IntArray(l.w * l.h)
                for (i in region.indices) if (region[i]) dist[i] = patchDist(l, i, cur[i], Int.MAX_VALUE)
                repeat(pm) { it2 -> patchMatch(l, region, valid, validList, cur, dist, (it2 + e) % 2 == 1, rnd) }
                vote(l, region, cur, dist)
                onProgress(((pyr.size - 1 - li) + (e + 1f) / em) / pyr.size * 0.95f)
            }
            nnf = cur; prev = l
        }
        return pyr[0]
    }

    private fun validCenters(l: Level): BooleanArray {
        // integral image dari lubang
        val w = l.w; val h = l.h
        val s = IntArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0
            for (x in 0 until w) {
                if (l.hole[y * w + x]) row++
                s[(y + 1) * (w + 1) + x + 1] = s[y * (w + 1) + x + 1] + row
            }
        }
        val v = BooleanArray(w * h)
        for (y in R until h - R) for (x in R until w - R) {
            val x0 = x - R; val y0 = y - R; val x1 = x + R + 1; val y1 = y + R + 1
            val c = s[y1 * (w + 1) + x1] - s[y0 * (w + 1) + x1] - s[y1 * (w + 1) + x0] + s[y0 * (w + 1) + x0]
            v[y * w + x] = c == 0
        }
        return v
    }

    private fun patchDist(l: Level, p: Int, q: Int, cap: Int): Int {
        val w = l.w
        val px = p % w; val py = p / w; val qx = q % w; val qy = q / w
        var d = 0
        for (dy in -R..R) {
            val ty = py + dy
            if (ty < 0 || ty >= l.h) continue
            val sy = qy + dy
            for (dx in -R..R) {
                val tx = px + dx
                if (tx < 0 || tx >= w) continue
                val t = ty * w + tx; val s = sy * w + qx + dx
                val dr = l.r[t] - l.r[s]; val dg = l.g[t] - l.g[s]; val db = l.b[t] - l.b[s]
                d += dr * dr + dg * dg + db * db
            }
            if (d >= cap) return d
        }
        return d
    }

    private fun patchMatch(
        l: Level, region: BooleanArray, valid: BooleanArray, validList: IntArray,
        nnf: IntArray, dist: IntArray, reverse: Boolean, rnd: Random,
    ) {
        val w = l.w; val h = l.h
        val step = if (reverse) -1 else 1
        val ys = if (reverse) (h - 1 downTo 0) else (0 until h)
        val xs = if (reverse) (w - 1 downTo 0) else (0 until w)
        for (y in ys) for (x in xs) {
            val i = y * w + x
            if (!region[i]) continue
            var best = nnf[i]; var bd = dist[i]
            // propagasi
            val nx = x - step
            if (nx in 0 until w && region[y * w + nx] && nnf[y * w + nx] >= 0) {
                val c = nnf[y * w + nx] + step
                if (c in valid.indices && c / w == nnf[y * w + nx] / w && valid[c]) {
                    val d = patchDist(l, i, c, bd); if (d < bd) { bd = d; best = c }
                }
            }
            val ny = y - step
            if (ny in 0 until h && region[ny * w + x] && nnf[ny * w + x] >= 0) {
                val c = nnf[ny * w + x] + step * w
                if (c in valid.indices && valid[c]) {
                    val d = patchDist(l, i, c, bd); if (d < bd) { bd = d; best = c }
                }
            }
            // cari acak, radius makin kecil
            var rad = max(w, h)
            val bx = best % w; val by = best / w
            while (rad >= 1) {
                val cx = bx + rnd.nextInt(-rad, rad + 1); val cy = by + rnd.nextInt(-rad, rad + 1)
                if (cx in 0 until w && cy in 0 until h) {
                    val c = cy * w + cx
                    if (valid[c]) { val d = patchDist(l, i, c, bd); if (d < bd) { bd = d; best = c } }
                }
                rad /= 2
            }
            if (bd == Int.MAX_VALUE) { best = validList[rnd.nextInt(validList.size)]; bd = patchDist(l, i, best, Int.MAX_VALUE) }
            nnf[i] = best; dist[i] = bd
        }
    }

    /** Warna tiap piksel lubang = rata-rata berbobot dari semua patch yang menutupinya. */
    private fun vote(l: Level, region: BooleanArray, nnf: IntArray, dist: IntArray? = null) {
        val w = l.w; val h = l.h
        val n = w * h
        val ar = FloatArray(n); val ag = FloatArray(n); val ab = FloatArray(n); val aw = FloatArray(n)
        val area = (2 * R + 1) * (2 * R + 1)
        // skala bobot dari median jarak
        var sigma = 1f
        if (dist != null) {
            val ds = region.indices.filter { region[it] }.map { dist[it] }.sorted()
            if (ds.isNotEmpty()) sigma = max(1f, ds[(ds.size * 3) / 4].toFloat() / area)
        }
        for (p in 0 until n) {
            if (!region[p]) continue
            val q = nnf[p]; if (q < 0) continue
            val wgt = if (dist != null) exp(-(dist[p].toFloat() / area) / (2f * sigma)).coerceAtLeast(1e-4f) else 1f
            val px = p % w; val py = p / w; val qx = q % w; val qy = q / w
            for (dy in -R..R) {
                val ty = py + dy; if (ty < 0 || ty >= h) continue
                for (dx in -R..R) {
                    val tx = px + dx; if (tx < 0 || tx >= w) continue
                    val t = ty * w + tx
                    if (!l.hole[t]) continue
                    val s = (qy + dy) * w + qx + dx
                    ar[t] += l.r[s] * wgt; ag[t] += l.g[s] * wgt; ab[t] += l.b[s] * wgt; aw[t] += wgt
                }
            }
        }
        for (t in 0 until n) if (l.hole[t] && aw[t] > 0f) {
            l.r[t] = (ar[t] / aw[t]).toInt().coerceIn(0, 255)
            l.g[t] = (ag[t] / aw[t]).toInt().coerceIn(0, 255)
            l.b[t] = (ab[t] / aw[t]).toInt().coerceIn(0, 255)
        }
    }
}
