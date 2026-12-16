package id.imki.app.student

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Bikin PowerPoint (.pptx) yang rapi: banyak tata letak (poin, kartu, proses, perbandingan, angka, kutipan,
 * tabel, gambar, pembatas bagian), tema warna, gambar dipotong pas (gak gepeng), ukuran huruf menyesuaikan isi,
 * dan catatan pembicara di tiap slide.
 */
object PptxWriter {
    private const val W = 12192000L
    private const val H = 6858000L
    private const val PT = 12700L
    private const val ML = 640000L // margin kiri/kanan
    private const val TITLE_Y = 380000L
    private const val TITLE_H = 820000L
    private const val TOP = 1520000L // awal area isi
    private const val BOTTOM = H - 620000L // akhir area isi (di atas footer)

    private lateinit var t: DeckTheme
    private var shapeId = 2

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    // ------------------------------------------------------------------ teks

    private class P(
        val text: String, val size: Double, val color: String, val bold: Boolean = false, val italic: Boolean = false,
        val align: String = "l", val bullet: Boolean = false, val font: String? = null, val after: Int = 0, val before: Int = 0,
        val lineSpacing: Int = 100,
    )

    private fun runs(p: P): String = Inline.runs(p.text).joinToString("") { r ->
        val b = if (r.bold || p.bold) " b=\"1\"" else ""
        val i = if (r.italic || p.italic) " i=\"1\"" else ""
        val f = p.font ?: t.bodyFont
        "<a:r><a:rPr lang=\"id-ID\" sz=\"${(p.size * 100).toInt()}\"$b$i dirty=\"0\"><a:solidFill><a:srgbClr val=\"${p.color}\"/></a:solidFill>" +
            "<a:latin typeface=\"$f\"/><a:cs typeface=\"$f\"/></a:rPr><a:t>${esc(r.text)}</a:t></a:r>"
    }

    private fun box(x: Long, y: Long, w: Long, h: Long, paras: List<P>, anchor: String = "t", inset: Long = 0): String {
        val id = shapeId++
        val body = paras.joinToString("") { p ->
            val bu = if (p.bullet) "<a:buClr><a:srgbClr val=\"${t.accent}\"/></a:buClr><a:buSzPct val=\"100000\"/><a:buFont typeface=\"Arial\"/><a:buChar char=\"•\"/>" else "<a:buNone/>"
            val ind = if (p.bullet) " marL=\"${(p.size * 1.25 * PT).toLong()}\" indent=\"-${(p.size * 1.25 * PT).toLong()}\"" else ""
            "<a:p><a:pPr algn=\"${p.align}\"$ind><a:lnSpc><a:spcPct val=\"${p.lineSpacing * 1000}\"/></a:lnSpc>" +
                "<a:spcBef><a:spcPts val=\"${p.before}\"/></a:spcBef><a:spcAft><a:spcPts val=\"${p.after}\"/></a:spcAft>$bu</a:pPr>${runs(p)}" +
                "<a:endParaRPr lang=\"id-ID\" sz=\"${(p.size * 100).toInt()}\"/></a:p>"
        }
        return "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Teks $id\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>" +
            "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/></p:spPr>" +
            "<p:txBody><a:bodyPr wrap=\"square\" lIns=\"$inset\" tIns=\"$inset\" rIns=\"$inset\" bIns=\"$inset\" anchor=\"$anchor\"><a:noAutofit/></a:bodyPr><a:lstStyle/>$body</p:txBody></p:sp>"
    }

    /**
     * Ukuran huruf terbesar (pt) yang muat di kotak. Perkiraan: lebar huruf rata-rata ±0.5 × ukuran,
     * tinggi baris ±1.2 × ukuran.
     */
    fun fit(texts: List<String>, w: Long, h: Long, max: Double, min: Double, bullet: Boolean = false, gapPt: Double = 6.0): Double {
        var s = max
        val wPt = w.toDouble() / PT; val hPt = h.toDouble() / PT
        while (s > min) {
            val usable = wPt - if (bullet) s * 1.25 else 0.0
            val cpl = max(4.0, usable / (s * 0.5))
            val lines = texts.sumOf { ceil(max(1, Inline.plain(it).length) / cpl) }
            val need = lines * s * 1.22 + (texts.size - 1).coerceAtLeast(0) * gapPt
            if (need <= hPt) return s
            s -= 1.0
        }
        return min
    }

    /** Perkiraan tinggi (EMU) teks pada ukuran huruf tertentu, pakai rumus yang sama dengan [fit]. */
    private fun textHeight(text: String, w: Long, size: Double, bullet: Boolean = false): Long {
        val usable = w.toDouble() / PT - if (bullet) size * 1.25 else 0.0
        val cpl = max(4.0, usable / (size * 0.5))
        val lines = text.split("\n").sumOf { ceil(max(1, Inline.plain(it).length) / cpl) }
        return (lines * size * 1.22 * PT).toLong()
    }

    // ------------------------------------------------------------------ bentuk & gambar

    private fun color(c: String, alpha: Int = 100) =
        if (alpha >= 100) "<a:srgbClr val=\"$c\"/>" else "<a:srgbClr val=\"$c\"><a:alpha val=\"${alpha * 1000}\"/></a:srgbClr>"

    private fun shape(x: Long, y: Long, w: Long, h: Long, fill: String?, geom: String = "rect", alpha: Int = 100, line: String? = null, adj: Int? = null): String {
        val id = shapeId++
        val av = if (adj != null) "<a:avLst><a:gd name=\"adj\" fmla=\"val $adj\"/></a:avLst>" else "<a:avLst/>"
        val f = if (fill == null) "<a:noFill/>" else "<a:solidFill>${color(fill, alpha)}</a:solidFill>"
        val ln = if (line == null) "<a:ln><a:noFill/></a:ln>" else "<a:ln w=\"19050\"><a:solidFill>${color(line)}</a:solidFill></a:ln>"
        return "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Bentuk $id\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>" +
            "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm><a:prstGeom prst=\"$geom\">$av</a:prstGeom>$f$ln</p:spPr></p:sp>"
    }

    /** Lebar & tinggi gambar dari header PNG/JPEG (tanpa library). */
    fun imageSize(f: File): Pair<Int, Int>? = runCatching {
        RandomAccessFile(f, "r").use { r ->
            val head = ByteArray(24); r.readFully(head)
            if (head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte()) {
                fun i(o: Int) = ((head[o].toInt() and 255) shl 24) or ((head[o + 1].toInt() and 255) shl 16) or ((head[o + 2].toInt() and 255) shl 8) or (head[o + 3].toInt() and 255)
                return i(16) to i(20)
            }
            if (head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()) {
                var pos = 2L
                while (pos < r.length()) {
                    r.seek(pos)
                    if (r.read() != 0xFF) return null
                    var marker = r.read()
                    while (marker == 0xFF) marker = r.read()
                    val len = (r.read() shl 8) or r.read()
                    if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                        r.read()
                        val hh = (r.read() shl 8) or r.read(); val ww = (r.read() shl 8) or r.read()
                        return ww to hh
                    }
                    pos += 2 + len
                }
            }
            null
        }
    }.getOrNull()

    private fun picture(rId: String, img: File, x: Long, y: Long, w: Long, h: Long, round: Boolean = true): String {
        val id = shapeId++
        // potong biar ngisi kotak tanpa gepeng
        var src = "<a:srcRect/>"
        imageSize(img)?.let { (iw, ih) ->
            val ia = iw.toDouble() / ih; val ba = w.toDouble() / h
            if (ia > ba) { val c = ((1 - ba / ia) / 2 * 100000).toInt(); src = "<a:srcRect l=\"$c\" r=\"$c\"/>" }
            else if (ia < ba) { val c = ((1 - ia / ba) / 2 * 100000).toInt(); src = "<a:srcRect t=\"$c\" b=\"$c\"/>" }
        }
        val geom = if (round) "<a:prstGeom prst=\"roundRect\"><a:avLst><a:gd name=\"adj\" fmla=\"val 5000\"/></a:avLst></a:prstGeom>"
        else "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>"
        return "<p:pic><p:nvPicPr><p:cNvPr id=\"$id\" name=\"Gambar $id\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>" +
            "<p:blipFill><a:blip r:embed=\"$rId\"/>$src<a:stretch><a:fillRect/></a:stretch></p:blipFill>" +
            "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm>$geom</p:spPr></p:pic>"
    }

    private fun table(rows: List<List<String>>, x: Long, y: Long, w: Long, maxH: Long): String {
        val id = shapeId++
        val cols = rows.maxOf { it.size }.coerceAtLeast(1)
        // lebar kolom sesuai panjang isi
        val weights = (0 until cols).map { c -> rows.maxOf { Inline.plain(it.getOrElse(c) { "" }).length.coerceIn(4, 40) }.toDouble() }
        val sumW = weights.sum()
        val colW = weights.map { (w * it / sumW).toLong() }
        val longest = rows.flatten().maxOfOrNull { Inline.plain(it).length } ?: 10
        val size = when { rows.size > 8 || cols > 5 || longest > 60 -> 12; rows.size > 6 || cols > 4 || longest > 36 -> 14; else -> 17 }
        val rowH = (maxH / rows.size).coerceIn(300000L, if (size >= 17) 640000L else 520000L)
        val grid = colW.joinToString("") { "<a:gridCol w=\"$it\"/>" }
        val trs = rows.mapIndexed { ri, r ->
            val tcs = (0 until cols).joinToString("") { ci ->
                val fill = when { ri == 0 -> t.accent; ri % 2 == 0 -> t.tint; else -> "FFFFFF" }
                val c = if (ri == 0) "FFFFFF" else t.dark
                val line = listOf("lnL", "lnR", "lnT").joinToString("") { "<a:$it w=\"0\"><a:noFill/></a:$it>" } +
                    "<a:lnB w=\"6350\"><a:solidFill><a:srgbClr val=\"DDDDE6\"/></a:solidFill></a:lnB>"
                val p = P(r.getOrElse(ci) { "" }, size.toDouble(), c, bold = ri == 0)
                "<a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p>${runs(p)}</a:p></a:txBody>" +
                    "<a:tcPr marL=\"91440\" marR=\"91440\" marT=\"45720\" marB=\"45720\" anchor=\"ctr\">$line<a:solidFill><a:srgbClr val=\"$fill\"/></a:solidFill></a:tcPr></a:tc>"
            }
            "<a:tr h=\"$rowH\">$tcs</a:tr>"
        }.joinToString("")
        return "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"$id\" name=\"Tabel $id\"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp=\"1\"/></p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr>" +
            "<p:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"${rowH * rows.size}\"/></p:xfrm>" +
            "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/table\"><a:tbl><a:tblPr firstRow=\"1\" bandRow=\"1\"/>" +
            "<a:tblGrid>$grid</a:tblGrid>$trs</a:tbl></a:graphicData></a:graphic></p:graphicFrame>"
    }

    // ------------------------------------------------------------------ potongan slide

    private fun slideXml(shapes: String, bg: String = t.bg): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<p:sld xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
            "<p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"$bg\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
            "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
            shapes + "</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"

    private fun titleBlock(title: String, kicker: String = ""): String {
        val size = fit(listOf(title), W - 2 * ML, TITLE_H, 32.0, 22.0)
        val sb = StringBuilder()
        if (kicker.isNotBlank()) sb.append(box(ML, TITLE_Y - 230000, W - 2 * ML, 260000, listOf(P(kicker.uppercase(), 11.0, t.accent, bold = true))))
        sb.append(box(ML, TITLE_Y, W - 2 * ML, TITLE_H, listOf(P(title, size, t.dark, bold = true, font = t.titleFont, lineSpacing = 95)), anchor = "b"))
        sb.append(shape(ML, TITLE_Y + TITLE_H + 110000, 720000, 50000, t.accent, "roundRect", adj = 50000))
        return sb.toString()
    }

    private fun footer(deckTitle: String, n: Int, total: Int, left: Long = ML): String =
        shape(left, H - 470000, W - ML - left, 9525, t.tint) +
            (if (left == ML) box(ML, H - 410000, W / 2, 260000, listOf(P(deckTitle, 10.0, t.gray))) else "") +
            box(W - ML - 1500000, H - 410000, 1500000, 260000, listOf(P("$n / $total", 10.0, t.gray, align = "r")))

    private fun bulletsBox(items: List<String>, x: Long, y: Long, w: Long, h: Long, maxSize: Double = 24.0): String {
        val size = fit(items, w, h, maxSize, 12.0, bullet = true, gapPt = 10.0)
        return box(x, y, w, h, items.map { P(it, size, t.dark, bullet = true, after = (size * 45).toInt(), lineSpacing = 105) })
    }

    // ------------------------------------------------------------------ tata letak

    private fun layoutBullets(s: Slide, img: File?): String {
        val sb = StringBuilder(titleBlock(s.title, s.subtitle))
        if (img != null) {
            val iw = (W * 0.40).toLong()
            val ix = W - ML - iw
            sb.append(bulletsBox(s.bullets, ML, TOP, ix - ML - 300000, BOTTOM - TOP, 20.0))
            sb.append(shape(ix + 120000, TOP + 120000, iw, BOTTOM - TOP, t.tint, "roundRect", adj = 5000))
            sb.append(picture("rIdImg", img, ix, TOP, iw, BOTTOM - TOP - 120000))
        } else if (s.bullets.size <= 4 && s.bullets.sumOf { it.length } < 340) {
            // sedikit poin: tampil lega dengan nomor besar
            val rowH = min(1300000L, (BOTTOM - TOP) / max(3, s.bullets.size))
            val size = s.bullets.minOf { fit(listOf(it), W - 2 * ML - 900000, rowH - 120000, 24.0, 14.0) }
            s.bullets.forEachIndexed { i, b ->
                val y = TOP + 100000 + i * rowH
                sb.append(shape(ML, y + 60000, W - 2 * ML, rowH - 120000, t.tint, "roundRect", adj = 12000))
                sb.append(shape(ML + 200000, y + rowH / 2 - 260000, 520000, 520000, if (i % 2 == 0) t.accent else t.accent2, "ellipse"))
                sb.append(box(ML + 200000, y + rowH / 2 - 260000, 520000, 520000, listOf(P("${i + 1}", 18.0, "FFFFFF", bold = true, align = "ctr")), anchor = "ctr"))
                sb.append(box(ML + 950000, y + 60000, W - 2 * ML - 1150000, rowH - 120000, listOf(P(b, size, t.dark)), anchor = "ctr"))
            }
        } else sb.append(bulletsBox(s.bullets, ML, TOP, W - 2 * ML, BOTTOM - TOP))
        return sb.toString()
    }

    private fun layoutCards(s: Slide): String {
        val sb = StringBuilder(titleBlock(s.title, s.subtitle))
        val items = s.items.take(4).ifEmpty { s.bullets.take(4).map { SlideItem(it) } }
        val n = items.size.coerceAtLeast(1)
        val gap = 240000L
        val twoRows = n == 4 && items.sumOf { it.body.length } > 360
        val cols = if (twoRows) 2 else n
        val rows = if (twoRows) 2 else 1
        val cw = (W - 2 * ML - gap * (cols - 1)) / cols
        val ch = (BOTTOM - TOP - gap * (rows - 1)) / rows
        val titleSize = items.minOf { fit(listOf(it.title), cw - 360000, 700000, 22.0, 13.0) }
        val bodySize = items.minOf { fit(listOf(it.body.ifBlank { " " }), cw - 360000, ch - 1250000, 19.0, 11.0) }
        val needBody = items.maxOf { textHeight(it.body, cw - 360000, bodySize) }
        val chFit = min(ch, max((ch * 0.6).toLong(), 1250000 + needBody + 350000))
        items.forEachIndexed { i, it ->
            val x = ML + (i % cols) * (cw + gap); val y = TOP + (i / cols) * (ch + gap)
            sb.append(shape(x, y, cw, if (rows == 1) chFit else ch, t.tint, "roundRect", adj = 7000))
            sb.append(shape(x, y, cw, 70000, if (i % 2 == 0) t.accent else t.accent2, "rect"))
            sb.append(shape(x + 180000, y + 230000, 440000, 440000, if (i % 2 == 0) t.accent else t.accent2, "ellipse"))
            sb.append(box(x + 180000, y + 230000, 440000, 440000, listOf(P("${i + 1}", 15.0, "FFFFFF", bold = true, align = "ctr")), anchor = "ctr"))
            sb.append(box(x + 180000, y + 780000, cw - 360000, 700000, listOf(P(it.title, titleSize, t.dark, bold = true))))
            if (it.body.isNotBlank()) sb.append(box(x + 180000, y + 1250000, cw - 360000, ch - 1350000, listOf(P(it.body, bodySize, t.gray, lineSpacing = 105))))
        }
        return sb.toString()
    }

    private fun layoutProcess(s: Slide): String {
        val sb = StringBuilder(titleBlock(s.title, s.subtitle))
        val items = s.items.take(5).ifEmpty { s.bullets.take(5).map { SlideItem(it) } }
        val n = items.size.coerceAtLeast(1)
        val colW = (W - 2 * ML) / n
        val d = 720000L
        val titleSize = items.minOf { fit(listOf(it.title), colW - 200000, 640000, 22.0, 12.0) }
        val bodySize = items.minOf { fit(listOf(it.body.ifBlank { " " }), colW - 200000, BOTTOM - TOP - 1900000, 18.0, 10.0) }
        val group = d + 860000 + items.maxOf { textHeight(it.body, colW - 200000, bodySize) }
        val cy = TOP + max(0L, (BOTTOM - TOP - group) / 2) + d / 2
        sb.append(shape(ML + colW / 2, cy - 12000, colW * (n - 1), 24000, t.accent2))
        items.forEachIndexed { i, it ->
            val x = ML + i * colW
            sb.append(shape(x + colW / 2 - d / 2, cy - d / 2, d, d, t.accent, "ellipse"))
            sb.append(box(x + colW / 2 - d / 2, cy - d / 2, d, d, listOf(P("${i + 1}", 20.0, "FFFFFF", bold = true, align = "ctr")), anchor = "ctr"))
            sb.append(box(x + 100000, cy + d / 2 + 180000, colW - 200000, 640000, listOf(P(it.title, titleSize, t.dark, bold = true, align = "ctr"))))
            if (it.body.isNotBlank()) sb.append(box(x + 100000, cy + d / 2 + 860000, colW - 200000, BOTTOM - cy - d / 2 - 860000,
                listOf(P(it.body, bodySize, t.gray, align = "ctr", lineSpacing = 105))))
        }
        return sb.toString()
    }

    private fun layoutComparison(s: Slide): String {
        val sb = StringBuilder(titleBlock(s.title, s.subtitle))
        val cols = s.items.take(2).ifEmpty { listOf(SlideItem("A", s.bullets.joinToString("\n"))) }
        val gap = 300000L
        val cw = (W - 2 * ML - gap) / 2
        fun linesOf(b: String) = b.split("\n").map { l -> l.trim().removePrefix("-").removePrefix("•").trim() }.filter { l -> l.isNotBlank() }
        val bSize = cols.minOf { fit(linesOf(it.body).ifEmpty { listOf(" ") }, cw - 440000, BOTTOM - TOP - 950000, 22.0, 12.0, bullet = true, gapPt = 10.0) }
        val need = cols.maxOf { c -> linesOf(c.body).sumOf { textHeight(it, cw - 440000, bSize, bullet = true) + (bSize * 0.45 * PT).toLong() } }
        val panelH = min(BOTTOM - TOP, max(((BOTTOM - TOP) * 0.6).toLong(), 800000 + need + 300000))
        cols.forEachIndexed { i, it ->
            val x = ML + i * (cw + gap)
            val col = if (i == 0) t.accent else t.accent2
            sb.append(shape(x, TOP, cw, panelH, t.tint, "roundRect", adj = 5000))
            sb.append(shape(x, TOP, cw, 620000, col, "roundRect", adj = 18000))
            sb.append(shape(x, TOP + 400000, cw, 220000, col))
            sb.append(box(x + 200000, TOP, cw - 400000, 620000, listOf(P(it.title, fit(listOf(it.title), cw - 400000, 560000, 20.0, 13.0), "FFFFFF", bold = true)), anchor = "ctr"))
            val lines = linesOf(it.body)
            sb.append(box(x + 220000, TOP + 800000, cw - 440000, panelH - 950000, lines.map { l -> P(l, bSize, t.dark, bullet = true, after = (bSize * 45).toInt(), lineSpacing = 105) }))
        }
        return sb.toString()
    }

    private fun layoutStat(s: Slide): String {
        val sb = StringBuilder(titleBlock(s.title, s.subtitle))
        val items = s.items.take(4)
        val n = items.size.coerceAtLeast(1)
        val gap = 260000L
        val cw = (W - 2 * ML - gap * (n - 1)) / n
        val hasNote = s.bullets.isNotEmpty()
        val ch = if (hasNote) (BOTTOM - TOP) * 2 / 3 else BOTTOM - TOP
        val numSize = items.minOf { fit(listOf(it.title), cw - 200000, 1100000, 54.0, 26.0) }
        items.forEachIndexed { i, it ->
            val x = ML + i * (cw + gap)
            sb.append(shape(x, TOP, cw, ch, t.tint, "roundRect", adj = 6000))
            sb.append(box(x + 100000, TOP + 250000, cw - 200000, 1200000, listOf(P(it.title, numSize, if (i % 2 == 0) t.accent else t.accent2, bold = true, align = "ctr", font = t.titleFont)), anchor = "ctr"))
            sb.append(box(x + 160000, TOP + 1500000, cw - 320000, ch - 1600000, listOf(P(it.body, fit(listOf(it.body), cw - 320000, ch - 1600000, 18.0, 11.0), t.gray, align = "ctr"))))
        }
        if (hasNote) sb.append(box(ML, TOP + ch + 150000, W - 2 * ML, BOTTOM - TOP - ch - 150000,
            listOf(P(s.bullets.first(), fit(listOf(s.bullets.first()), W - 2 * ML, BOTTOM - TOP - ch - 150000, 16.0, 11.0), t.gray, italic = true))))
        return sb.toString()
    }

    private fun layoutQuote(s: Slide): String {
        val q = s.items.firstOrNull()?.title?.takeIf { it.isNotBlank() } ?: s.bullets.firstOrNull() ?: s.title
        val src = s.items.firstOrNull()?.body?.takeIf { it.isNotBlank() } ?: s.subtitle
        val sb = StringBuilder()
        sb.append(shape(0, 0, W, H, t.tint))
        sb.append(box(ML + 200000, 700000, 1400000, 1400000, listOf(P("“", 140.0, t.accent, bold = true, font = "Georgia")), anchor = "t"))
        val size = fit(listOf(q), W - 2 * ML - 1200000, 3000000, 34.0, 18.0)
        sb.append(box(ML + 1000000, 1700000, W - 2 * ML - 1600000, 3000000, listOf(P(q, size, t.dark, italic = true, font = t.titleFont, lineSpacing = 110)), anchor = "ctr"))
        if (src.isNotBlank()) sb.append(box(ML + 1000000, 4850000, W - 2 * ML - 1600000, 500000, listOf(P("— $src", 16.0, t.gray, align = "r"))))
        if (s.title.isNotBlank() && s.title != q) sb.append(box(ML, 380000, W - 2 * ML, 400000, listOf(P(s.title.uppercase(), 12.0, t.accent, bold = true))))
        return sb.toString()
    }

    private fun layoutTable(s: Slide): String {
        val sb = StringBuilder(titleBlock(s.title, s.subtitle))
        var y = TOP
        if (s.bullets.isNotEmpty()) {
            val txt = s.bullets.take(2).joinToString(" ")
            sb.append(box(ML, TOP, W - 2 * ML, 520000, listOf(P(txt, fit(listOf(txt), W - 2 * ML, 520000, 16.0, 11.0), t.gray))))
            y += 620000
        }
        sb.append(table(s.table!!.take(10), ML, y, W - 2 * ML, BOTTOM - y))
        return sb.toString()
    }

    private fun layoutImage(s: Slide, img: File): String {
        val sb = StringBuilder()
        val iw = (W * 0.56).toLong()
        sb.append(picture("rIdImg", img, 0, 0, iw, H, round = false))
        sb.append(shape(iw, 0, 60000, H, t.accent))
        val x = iw + 500000; val w = W - x - ML
        if (s.subtitle.isNotBlank()) sb.append(box(x, 900000, w, 300000, listOf(P(s.subtitle.uppercase(), 11.0, t.accent, bold = true))))
        sb.append(box(x, 1200000, w, 1500000, listOf(P(s.title, fit(listOf(s.title), w, 1500000, 30.0, 20.0), t.dark, bold = true, font = t.titleFont)), anchor = "b"))
        sb.append(shape(x, 2820000, 600000, 50000, t.accent, "roundRect", adj = 50000))
        if (s.bullets.isNotEmpty()) sb.append(bulletsBox(s.bullets, x, 3050000, w, BOTTOM - 3050000, 18.0))
        return sb.toString()
    }

    private fun layoutSection(s: Slide, number: Int): String {
        val sb = StringBuilder()
        sb.append(shape(W - 3600000, -1200000, 4800000, 4800000, t.accent, "ellipse", alpha = 25))
        sb.append(shape(W - 2200000, 3900000, 3000000, 3000000, t.accent2, "ellipse", alpha = 20))
        sb.append(box(ML + 200000, 1500000, 3000000, 1400000, listOf(P("%02d".format(number), 72.0, t.accent2, bold = true, font = t.titleFont)), anchor = "b"))
        sb.append(box(ML + 200000, 3000000, W - 2 * ML - 2600000, 1500000, listOf(P(s.title, fit(listOf(s.title), W - 2 * ML - 2600000, 1500000, 40.0, 24.0), "FFFFFF", bold = true, font = t.titleFont)), anchor = "t"))
        if (s.subtitle.isNotBlank()) sb.append(box(ML + 200000, 4600000, W - 2 * ML - 2600000, 800000, listOf(P(s.subtitle, 18.0, "D9D6EE"))))
        return sb.toString()
    }

    private fun layoutReferences(s: Slide): String {
        val sb = StringBuilder(titleBlock(s.title))
        val size = fit(s.bullets, W - 2 * ML, BOTTOM - TOP, 18.0, 9.0, gapPt = 8.0)
        sb.append(box(ML, TOP, W - 2 * ML, BOTTOM - TOP, s.bullets.map { P(it, size, t.dark, after = (size * 50).toInt(), lineSpacing = 100) }))
        return sb.toString()
    }

    private fun layoutTitle(deck: Deck, img: File?): String {
        val sb = StringBuilder()
        val leftW = if (img != null) (W * 0.56).toLong() else W - 2 * ML
        if (img != null) {
            sb.append(picture("rIdImg", img, (W * 0.58).toLong(), 0, W - (W * 0.58).toLong(), H, round = false))
            sb.append(shape((W * 0.58).toLong() - 60000, 0, 60000, H, t.accent))
        } else {
            sb.append(shape(W - 4200000, -1600000, 5600000, 5600000, t.accent, "ellipse", alpha = 14))
            sb.append(shape(W - 2600000, 3700000, 3600000, 3600000, t.accent2, "ellipse", alpha = 16))
        }
        sb.append(shape(0, 0, 140000, H, t.accent))
        val ts = fit(listOf(deck.title), leftW - ML, 2200000, 44.0, 26.0)
        sb.append(box(ML + 200000, 900000, leftW - ML - 200000, 2500000, listOf(P(deck.title, ts, t.dark, bold = true, font = t.titleFont, lineSpacing = 95)), anchor = "b"))
        sb.append(shape(ML + 200000, 3560000, 900000, 60000, t.accent, "roundRect", adj = 50000))
        val subs = deck.subtitle.split("\n").filter { it.isNotBlank() }
        if (subs.isNotEmpty()) sb.append(box(ML + 200000, 3800000, leftW - ML - 200000, 2300000,
            subs.mapIndexed { i, l -> P(l, if (i == 0) 18.0 else 15.0, if (i == 0) t.dark else t.gray, bold = i == 0, after = 300) }))
        return sb.toString()
    }

    private fun layoutAgenda(titles: List<String>): String {
        val sb = StringBuilder(titleBlock("Agenda"))
        val list = titles.take(10)
        val perCol = if (list.size > 5) (list.size + 1) / 2 else list.size
        val cols = if (list.size > 5) 2 else 1
        val cw = (W - 2 * ML - 300000 * (cols - 1)) / cols
        val rh = ((BOTTOM - TOP) / max(perCol, 4)).coerceAtMost(950000)
        val top = TOP + max(0L, (BOTTOM - TOP - rh * perCol) / 2)
        val size = list.minOf { fit(listOf(it), cw - 800000, rh - 160000, 24.0, 13.0) }
        list.forEachIndexed { i, ti ->
            val x = ML + (i / perCol) * (cw + 300000); val y = top + (i % perCol) * rh
            val sq = 560000L
            sb.append(shape(x, y + (rh - sq) / 2, sq, sq, if (i % 2 == 0) t.accent else t.accent2, "roundRect", adj = 30000))
            sb.append(box(x, y + (rh - sq) / 2, sq, sq, listOf(P("%02d".format(i + 1), 16.0, "FFFFFF", bold = true, align = "ctr")), anchor = "ctr"))
            sb.append(box(x + 760000, y, cw - 800000, rh, listOf(P(ti, size, t.dark)), anchor = "ctr"))
        }
        return sb.toString()
    }

    private fun layoutClosing(deck: Deck): String {
        val sb = StringBuilder()
        sb.append(shape(-1500000, -1500000, 5000000, 5000000, t.accent, "ellipse", alpha = 25))
        sb.append(shape(W - 3000000, 3600000, 4200000, 4200000, t.accent2, "ellipse", alpha = 20))
        sb.append(box(ML, 2000000, W - 2 * ML, 1400000, listOf(P("Terima Kasih", 54.0, "FFFFFF", bold = true, align = "ctr", font = t.titleFont)), anchor = "b"))
        sb.append(shape(W / 2 - 450000, 3550000, 900000, 50000, t.accent2, "roundRect", adj = 50000))
        sb.append(box(ML, 3800000, W - 2 * ML, 1000000, listOf(
            P("Sesi tanya jawab", 20.0, "E6E3F5", align = "ctr", after = 400),
            P(deck.title, 14.0, "B9B4D6", align = "ctr"),
        )))
        return sb.toString()
    }

    // ------------------------------------------------------------------ tulis file

    private data class Built(val xml: String, val img: File?, val notes: String)

    fun write(deck: Deck, out: File) {
        t = deck.theme
        val built = mutableListOf<Built>()
        val content = deck.slides
        val cover = deck.coverImage?.let(::File)?.takeIf { it.exists() && it.length() > 1000 }
        val agendaTitles = content.filter { it.kind == "section" }.map { it.title }.takeIf { it.size >= 3 }
            ?: content.filter { it.kind !in setOf("section", "references", "quote") }.map { it.title }.distinct().take(8)
        val total = content.size + 2 + if (deck.agenda && agendaTitles.size >= 3) 1 else 0

        shapeId = 2
        built += Built(slideXml(layoutTitle(deck, cover)), cover, "Pembukaan: perkenalkan diri/kelompok, lalu sampaikan judul \"${deck.title}\" dan tujuan presentasi.")
        if (deck.agenda && agendaTitles.size >= 3) {
            shapeId = 2
            built += Built(slideXml(layoutAgenda(agendaTitles) + footer(deck.title, built.size + 1, total)), null,
                "Sampaikan alur presentasi secara singkat supaya audiens tahu apa saja yang akan dibahas.")
        }
        var sectionNo = 0
        content.forEach { s ->
            shapeId = 2
            val img = s.imagePath?.let(::File)?.takeIf { it.exists() && it.length() > 1000 }
            val n = built.size + 1
            val xml = when {
                s.kind == "section" -> slideXml(layoutSection(s, ++sectionNo), t.darkBg)
                s.kind == "quote" -> slideXml(layoutQuote(s))
                s.kind == "image" && img != null -> slideXml(layoutImage(s, img) + footer(deck.title, n, total, (W * 0.56).toLong() + 500000))
                s.kind == "table" && !s.table.isNullOrEmpty() -> slideXml(layoutTable(s) + footer(deck.title, n, total))
                s.kind == "cards" && (s.items.size >= 2 || s.bullets.size >= 2) -> slideXml(layoutCards(s) + footer(deck.title, n, total))
                s.kind == "process" && (s.items.size >= 2 || s.bullets.size >= 2) -> slideXml(layoutProcess(s) + footer(deck.title, n, total))
                s.kind == "comparison" && s.items.size >= 2 -> slideXml(layoutComparison(s) + footer(deck.title, n, total))
                s.kind == "stat" && s.items.isNotEmpty() -> slideXml(layoutStat(s) + footer(deck.title, n, total))
                s.kind == "references" -> slideXml(layoutReferences(s) + footer(deck.title, n, total))
                !s.table.isNullOrEmpty() -> slideXml(layoutTable(s) + footer(deck.title, n, total))
                else -> slideXml(layoutBullets(s, img) + footer(deck.title, n, total))
            }
            val usesImg = img != null && (s.kind == "image" || s.kind == "bullets" || s.kind.isBlank() ||
                (s.kind !in setOf("section", "quote", "table", "cards", "process", "comparison", "stat", "references")))
            built += Built(xml, if (usesImg && (s.kind != "table" || s.table.isNullOrEmpty())) img else null, s.notes)
        }
        shapeId = 2
        built += Built(slideXml(layoutClosing(deck), t.darkBg), null, "Ucapkan terima kasih dan buka sesi tanya jawab.")

        ZipOutputStream(out.outputStream()).use { z ->
            fun put(name: String, body: String) {
                z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
            val n = built.size
            put("[Content_Types].xml", contentTypes(n))
            put("_rels/.rels", ROOT_RELS)
            put("docProps/core.xml", core(deck.title))
            put("ppt/presentation.xml", presentation(n))
            put("ppt/_rels/presentation.xml.rels", presentationRels(n))
            put("ppt/slideMasters/slideMaster1.xml", MASTER)
            put("ppt/slideMasters/_rels/slideMaster1.xml.rels", MASTER_RELS)
            put("ppt/slideLayouts/slideLayout1.xml", LAYOUT)
            put("ppt/slideLayouts/_rels/slideLayout1.xml.rels", LAYOUT_RELS)
            put("ppt/theme/theme1.xml", theme())
            put("ppt/theme/theme2.xml", theme())
            put("ppt/notesMasters/notesMaster1.xml", NOTES_MASTER)
            put("ppt/notesMasters/_rels/notesMaster1.xml.rels", NOTES_MASTER_RELS)
            built.forEachIndexed { i, b ->
                val k = i + 1
                put("ppt/slides/slide$k.xml", b.xml)
                val imgRel = if (b.img != null) {
                    val ext = if (imageSize(b.img) != null && b.img.readBytes().take(2) == listOf(0x89.toByte(), 'P'.code.toByte())) "png" else "jpg"
                    z.putNextEntry(ZipEntry("ppt/media/image$k.$ext")); b.img.inputStream().use { it.copyTo(z) }; z.closeEntry()
                    "<Relationship Id=\"rIdImg\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"../media/image$k.$ext\"/>"
                } else ""
                put(
                    "ppt/slides/_rels/slide$k.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                        "<Relationship Id=\"rIdLayout\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>" +
                        "<Relationship Id=\"rIdNotes\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide\" Target=\"../notesSlides/notesSlide$k.xml\"/>$imgRel</Relationships>"
                )
                put("ppt/notesSlides/notesSlide$k.xml", notesSlide(b.notes))
                put(
                    "ppt/notesSlides/_rels/notesSlide$k.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                        "<Relationship Id=\"rIdNM\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesMaster\" Target=\"../notesMasters/notesMaster1.xml\"/>" +
                        "<Relationship Id=\"rIdSlide\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" Target=\"../slides/slide$k.xml\"/></Relationships>"
                )
            }
        }
    }

    private fun notesSlide(text: String): String {
        val paras = text.ifBlank { " " }.split("\n").joinToString("") { "<a:p><a:r><a:rPr lang=\"id-ID\" dirty=\"0\"/><a:t>${esc(it)}</a:t></a:r></a:p>" }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<p:notes xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
            "<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>" +
            "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Gambar Slide\"/><p:cNvSpPr><a:spLocks noGrp=\"1\" noRot=\"1\" noChangeAspect=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"sldImg\"/></p:nvPr></p:nvSpPr><p:spPr/></p:sp>" +
            "<p:sp><p:nvSpPr><p:cNvPr id=\"3\" name=\"Catatan\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"body\" idx=\"1\"/></p:nvPr></p:nvSpPr><p:spPr/>" +
            "<p:txBody><a:bodyPr/><a:lstStyle/>$paras</p:txBody></p:sp></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:notes>"
    }

    private fun contentTypes(n: Int) = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>" +
        "<Default Extension=\"png\" ContentType=\"image/png\"/>" +
        "<Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/>" +
        "<Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/>" +
        "<Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/>" +
        "<Override PartName=\"/ppt/notesMasters/notesMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.notesMaster+xml\"/>" +
        "<Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>" +
        "<Override PartName=\"/ppt/theme/theme2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>" +
        "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>" +
        (1..n).joinToString("") {
            "<Override PartName=\"/ppt/slides/slide$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>" +
                "<Override PartName=\"/ppt/notesSlides/notesSlide$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.notesSlide+xml\"/>"
        } +
        "</Types>"

    private const val ROOT_RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"ppt/presentation.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/></Relationships>"

    private fun core(title: String) = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">" +
        "<dc:title>${esc(title)}</dc:title><dc:creator>IMKI</dc:creator></cp:coreProperties>"

    private fun presentation(n: Int) = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<p:presentation xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" saveSubsetFonts=\"1\">" +
        "<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rIdMaster\"/></p:sldMasterIdLst>" +
        "<p:notesMasterIdLst><p:notesMasterId r:id=\"rIdNM\"/></p:notesMasterIdLst>" +
        "<p:sldIdLst>" + (1..n).joinToString("") { "<p:sldId id=\"${255 + it}\" r:id=\"rIdS$it\"/>" } + "</p:sldIdLst>" +
        "<p:sldSz cx=\"$W\" cy=\"$H\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/>" +
        "<p:defaultTextStyle><a:defPPr><a:defRPr lang=\"id-ID\"/></a:defPPr></p:defaultTextStyle></p:presentation>"

    private fun presentationRels(n: Int) = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rIdMaster\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>" +
        "<Relationship Id=\"rIdNM\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesMaster\" Target=\"notesMasters/notesMaster1.xml\"/>" +
        "<Relationship Id=\"rIdTheme\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme\" Target=\"theme/theme1.xml\"/>" +
        (1..n).joinToString("") { "<Relationship Id=\"rIdS$it\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" Target=\"slides/slide$it.xml\"/>" } +
        "</Relationships>"

    private const val SP_TREE_EMPTY = "<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
        "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr></p:spTree>"

    private const val CLR_MAP = "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>"

    private const val MASTER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<p:sldMaster xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
        "<p:cSld><p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg>$SP_TREE_EMPTY</p:cSld>$CLR_MAP" +
        "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rIdLayout\"/></p:sldLayoutIdLst>" +
        "<p:txStyles><p:titleStyle><a:lvl1pPr><a:defRPr sz=\"4000\"/></a:lvl1pPr></p:titleStyle><p:bodyStyle><a:lvl1pPr><a:defRPr sz=\"2000\"/></a:lvl1pPr></p:bodyStyle><p:otherStyle><a:lvl1pPr><a:defRPr sz=\"1800\"/></a:lvl1pPr></p:otherStyle></p:txStyles>" +
        "</p:sldMaster>"

    private const val MASTER_RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rIdLayout\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>" +
        "<Relationship Id=\"rIdTheme\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme\" Target=\"../theme/theme1.xml\"/></Relationships>"

    private const val LAYOUT = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<p:sldLayout xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" type=\"blank\" preserve=\"1\">" +
        "<p:cSld name=\"Kosong\">$SP_TREE_EMPTY</p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>"

    private const val LAYOUT_RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rIdMaster\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster\" Target=\"../slideMasters/slideMaster1.xml\"/></Relationships>"

    private const val NOTES_MASTER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<p:notesMaster xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
        "<p:cSld><p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
        "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
        "<p:sp><p:nvSpPr><p:cNvPr id=\"2\" name=\"Gambar Slide\"/><p:cNvSpPr><a:spLocks noGrp=\"1\" noRot=\"1\" noChangeAspect=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"sldImg\" idx=\"2\"/></p:nvPr></p:nvSpPr>" +
        "<p:spPr><a:xfrm><a:off x=\"381000\" y=\"685800\"/><a:ext cx=\"6096000\" cy=\"3429000\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:sp>" +
        "<p:sp><p:nvSpPr><p:cNvPr id=\"3\" name=\"Catatan\"/><p:cNvSpPr><a:spLocks noGrp=\"1\"/></p:cNvSpPr><p:nvPr><p:ph type=\"body\" sz=\"quarter\" idx=\"3\"/></p:nvPr></p:nvSpPr>" +
        "<p:spPr><a:xfrm><a:off x=\"685800\" y=\"4400550\"/><a:ext cx=\"5486400\" cy=\"3600450\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr>" +
        "<p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:endParaRPr lang=\"id-ID\"/></a:p></p:txBody></p:sp></p:spTree></p:cSld>$CLR_MAP" +
        "<p:notesStyle><a:lvl1pPr marL=\"0\" algn=\"l\"><a:defRPr sz=\"1200\"><a:solidFill><a:schemeClr val=\"tx1\"/></a:solidFill><a:latin typeface=\"+mn-lt\"/></a:defRPr></a:lvl1pPr></p:notesStyle>" +
        "</p:notesMaster>"

    private const val NOTES_MASTER_RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rIdTheme\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme\" Target=\"../theme/theme2.xml\"/></Relationships>"

    private fun theme() = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" name=\"IMKI\"><a:themeElements>" +
        "<a:clrScheme name=\"IMKI\"><a:dk1><a:srgbClr val=\"${t.dark}\"/></a:dk1><a:lt1><a:srgbClr val=\"FFFFFF\"/></a:lt1><a:dk2><a:srgbClr val=\"${t.darkBg}\"/></a:dk2><a:lt2><a:srgbClr val=\"${t.tint}\"/></a:lt2>" +
        "<a:accent1><a:srgbClr val=\"${t.accent}\"/></a:accent1><a:accent2><a:srgbClr val=\"${t.accent2}\"/></a:accent2><a:accent3><a:srgbClr val=\"C04BFF\"/></a:accent3><a:accent4><a:srgbClr val=\"FFB547\"/></a:accent4>" +
        "<a:accent5><a:srgbClr val=\"3DD598\"/></a:accent5><a:accent6><a:srgbClr val=\"FF6B8B\"/></a:accent6><a:hlink><a:srgbClr val=\"${t.accent}\"/></a:hlink><a:folHlink><a:srgbClr val=\"${t.gray}\"/></a:folHlink></a:clrScheme>" +
        "<a:fontScheme name=\"IMKI\"><a:majorFont><a:latin typeface=\"${t.titleFont}\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont><a:minorFont><a:latin typeface=\"${t.bodyFont}\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme>" +
        "<a:fmtScheme name=\"IMKI\"><a:fillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:fillStyleLst>" +
        "<a:lnStyleLst><a:ln w=\"6350\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln><a:ln w=\"12700\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln><a:ln w=\"19050\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln></a:lnStyleLst>" +
        "<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>" +
        "<a:bgFillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:bgFillStyleLst></a:fmtScheme>" +
        "</a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>"
}
