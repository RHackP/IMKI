package id.imki.app.student

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import id.imki.app.ui.Block
import id.imki.app.ui.Md
import java.io.File

/**
 * Bikin PDF langsung di HP (tanpa Word): A4, font/spasi/margin sesuai format kampus,
 * sampul, daftar isi dengan nomor halaman, BAB di halaman baru, tabel, daftar pustaka menggantung.
 */
object PdfWriter {

    private const val PW = 595 // A4 dalam point
    private const val PH = 842
    private fun cm(v: Double) = (v * 28.3465).toFloat()

    private class Pager(val pdf: PdfDocument?, val f: DocFormat) {
        val left = cm(f.marginLeftCm); val right = PW - cm(f.marginRightCm)
        val top = cm(f.marginTopCm); val bottom = PH - cm(f.marginBottomCm)
        val width get() = (right - left).toInt()
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = top
        var number = 0
        var numbered = false

        fun newPage(showNumber: Boolean = true) {
            finish()
            number++
            numbered = showNumber
            if (pdf != null) {
                page = pdf.startPage(PdfDocument.PageInfo.Builder(PW, PH, number).create())
                canvas = page!!.canvas
            }
            y = top
        }

        fun finish() {
            val p = page ?: return
            if (numbered) {
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = f.sizePt - 1f; color = Color.BLACK; typeface = face(f) }
                val s = number.toString()
                canvas!!.drawText(s, (PW - tp.measureText(s)) / 2, PH - cm(f.marginBottomCm) / 2, tp)
            }
            pdf!!.finishPage(p)
            page = null; canvas = null
        }

        /** Gambar layout baris demi baris, pindah halaman kalau penuh. */
        fun draw(l: StaticLayout, x: Float = left, keepWithNext: Float = 0f) {
            if (y + l.getLineBottom(0) + keepWithNext > bottom && y > top) newPage()
            for (i in 0 until l.lineCount) {
                val lt = l.getLineTop(i).toFloat(); val lb = l.getLineBottom(i).toFloat()
                if (y + (lb - lt) > bottom) newPage()
                canvas?.let { c ->
                    c.save(); c.translate(x, y - lt); c.clipRect(0f, lt, l.width.toFloat(), lb); l.draw(c); c.restore()
                }
                y += lb - lt
            }
        }

        fun space(pt: Float) { y += pt; if (y > bottom) newPage() }
    }

    private fun face(f: DocFormat): Typeface {
        val n = f.font.lowercase()
        return when {
            "times" in n || "serif" in n && "sans" !in n || "cambria" in n || "georgia" in n -> Typeface.SERIF
            "courier" in n || "mono" in n -> Typeface.MONOSPACE
            else -> Typeface.SANS_SERIF
        }
    }

    private fun styled(text: String): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        for (r in Inline.runs(text)) {
            val s = sb.length
            sb.append(r.text)
            val st = when { r.bold && r.italic -> Typeface.BOLD_ITALIC; r.bold -> Typeface.BOLD; r.italic -> Typeface.ITALIC; else -> -1 }
            if (st >= 0) sb.setSpan(StyleSpan(st), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    private fun layout(
        p: Pager, text: CharSequence, size: Float = p.f.sizePt.toFloat(), bold: Boolean = false,
        align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, justify: Boolean = false,
        first: Int = 0, rest: Int = 0, width: Int = p.width, spacing: Float = p.f.spacing.toFloat(),
    ): StaticLayout {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; color = Color.BLACK
            typeface = Typeface.create(face(p.f), if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val sb = SpannableStringBuilder(text)
        if (first != 0 || rest != 0) sb.setSpan(LeadingMarginSpan.Standard(first, rest), 0, sb.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        val b = StaticLayout.Builder.obtain(sb, 0, sb.length, tp, width)
            .setAlignment(align)
            .setLineSpacing(0f, spacing)
            .setIncludePad(false)
        if (justify) b.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
        return b.build()
    }

    private fun lineGap(p: Pager) = p.f.sizePt * 0.5f

    // ------------------------------------------------------------------ isi

    private fun blocks(p: Pager, list: List<Block>, onHeading: () -> Unit = {}) {
        val indent = cm(1.25).toInt()
        for (b in list) {
            when (b) {
                is Block.Heading -> {
                    p.space(lineGap(p))
                    p.draw(layout(p, styled(b.text), bold = true), keepWithNext = p.f.sizePt * 3f)
                    onHeading()
                    p.space(lineGap(p) / 2)
                }
                is Block.Para -> b.text.split("\n").filter { it.isNotBlank() }.forEach {
                    p.draw(layout(p, styled(it.trim()), justify = true, first = indent))
                }
                is Block.Bullet -> b.items.forEachIndexed { i, item ->
                    val mark = if (b.ordered) "${i + 1}.  " else "•  "
                    val t = SpannableStringBuilder(mark).append(styled(item))
                    p.draw(layout(p, t, justify = true, first = indent, rest = indent + cm(0.63).toInt()))
                }
                is Block.Code -> p.draw(layout(p, b.text, size = p.f.sizePt - 2f, spacing = 1f))
                is Block.Table -> table(p, b)
            }
        }
    }

    private fun table(p: Pager, t: Block.Table) {
        val cols = maxOf(t.header.size, t.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
        val w = p.width.toFloat() / cols
        val pad = 4f
        val size = p.f.sizePt - 1f
        val line = Paint().apply { color = Color.BLACK; strokeWidth = 0.6f; style = Paint.Style.STROKE }
        val shade = Paint().apply { color = Color.rgb(230, 230, 240); style = Paint.Style.FILL }
        fun cells(row: List<String>, bold: Boolean) = (0 until cols).map { i ->
            layout(p, styled(row.getOrElse(i) { "" }), size = size, bold = bold, width = (w - 2 * pad).toInt().coerceAtLeast(10), spacing = 1f,
                align = if (bold) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
        }
        fun drawRow(ls: List<StaticLayout>, header: Boolean) {
            val h = ls.maxOf { it.height } + 2 * pad
            if (p.y + h > p.bottom) { p.newPage(); if (!header) drawRow(cells(t.header, true), true) }
            p.canvas?.let { c ->
                if (header) c.drawRect(p.left, p.y, p.right, p.y + h, shade)
                ls.forEachIndexed { i, l ->
                    val x = p.left + i * w
                    c.drawRect(x, p.y, x + w, p.y + h, line)
                    c.save(); c.translate(x + pad, p.y + pad); l.draw(c); c.restore()
                }
            }
            p.y += h
        }
        p.space(lineGap(p) / 2)
        drawRow(cells(t.header, true), true)
        t.rows.forEach { drawRow(cells(it, false), false) }
        p.space(lineGap(p))
    }

    private fun heading(p: Pager, s: DocSection) {
        if (s.centered) {
            p.draw(layout(p, s.heading, size = p.f.sizePt + 2f, bold = true, align = Layout.Alignment.ALIGN_CENTER, spacing = 1.15f))
            p.space(p.f.sizePt * 1.5f)
        } else {
            p.space(lineGap(p))
            p.draw(layout(p, s.heading.replace("\n", " "), bold = true), keepWithNext = p.f.sizePt * 3f)
            p.space(lineGap(p) / 2)
        }
    }

    private fun cover(p: Pager, d: StudentDoc) {
        val c = Layout.Alignment.ALIGN_CENTER
        fun center(t: String, bold: Boolean = false, size: Float = p.f.sizePt.toFloat(), after: Float = 0f) {
            p.draw(layout(p, t, size = size, bold = bold, align = c, spacing = 1.15f)); p.y += after
        }
        center(d.type.coverLabel, true, 14f, 14f)
        center(d.title.uppercase(), true, 14f, 40f)
        if (d.cover.subject.isNotBlank()) { center("Diajukan untuk memenuhi tugas mata kuliah"); center(d.cover.subject, true, after = 8f) }
        if (d.cover.lecturer.isNotBlank()) center("Dosen Pengampu: ${d.cover.lecturer}", after = 40f)
        if (d.cover.authors.isNotEmpty()) { p.y += 20f; center("Disusun oleh:", true); d.cover.authors.forEach { center(it) } }
        val foot = listOf(d.cover.faculty, d.cover.institution, d.cover.city, d.cover.year).filter { it.isNotBlank() }
        if (foot.isNotEmpty()) {
            p.y = maxOf(p.y + 40f, p.bottom - foot.size * p.f.sizePt * 1.6f)
            foot.forEach { center(it.uppercase(), true) }
        }
    }

    private data class TocLine(val text: String, val level: Int, val key: String)

    private fun tocLines(d: StudentDoc): List<TocLine> = buildList {
        d.sections.forEachIndexed { i, s ->
            if (!s.inToc) return@forEachIndexed
            add(TocLine(s.heading.replace("\n", " "), 0, "s$i"))
            Md.parse(s.markdown).filterIsInstance<Block.Heading>().forEachIndexed { j, h -> add(TocLine(h.text, 1, "s$i.$j")) }
        }
        if (d.references.isNotEmpty()) add(TocLine("DAFTAR PUSTAKA", 0, "ref"))
    }

    private fun toc(p: Pager, d: StudentDoc, pages: Map<String, Int>) {
        p.draw(layout(p, "DAFTAR ISI", size = p.f.sizePt + 2f, bold = true, align = Layout.Alignment.ALIGN_CENTER))
        p.space(p.f.sizePt * 1.5f)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = p.f.sizePt.toFloat(); typeface = face(p.f); color = Color.BLACK }
        for (l in tocLines(d)) {
            val num = (pages[l.key] ?: 0).toString()
            val numW = tp.measureText(num) + 6
            val indent = if (l.level == 0) 0 else cm(1.0).toInt()
            val lay = layout(p, Inline.plain(l.text), width = (p.width - numW - 10).toInt(), first = indent, rest = indent, spacing = 1.3f)
            p.draw(lay)
            p.canvas?.let { c ->
                val baseY = p.y - (lay.getLineBottom(lay.lineCount - 1) - lay.getLineBaseline(lay.lineCount - 1))
                val endX = p.left + lay.getLineRight(lay.lineCount - 1) + 4
                val startNum = p.right - tp.measureText(num)
                val dot = tp.measureText(". ")
                var x = endX
                while (x + dot < startNum - 2) { c.drawText(".", x, baseY, tp); x += dot }
                c.drawText(num, startNum, baseY, tp)
            }
        }
    }

    // ------------------------------------------------------------------ jalanin

    private fun render(pdf: PdfDocument?, d: StudentDoc, tocPages: Map<String, Int>): Map<String, Int> {
        val p = Pager(pdf, d.format)
        val pages = mutableMapOf<String, Int>()
        if (d.withCover) { p.newPage(showNumber = false); cover(p, d) }
        if (d.withToc) { p.newPage(); toc(p, d, tocPages) }
        if (!d.withCover) {
            p.newPage()
            p.draw(layout(p, d.title, size = 14f, bold = true, align = Layout.Alignment.ALIGN_CENTER, spacing = 1.15f))
            val by = d.cover.authors.joinToString(", ")
            if (by.isNotBlank()) p.draw(layout(p, by, align = Layout.Alignment.ALIGN_CENTER, spacing = 1.15f))
            p.space(p.f.sizePt * 1.5f)
        }
        d.sections.forEachIndexed { i, s ->
            if (s.pageBreak && !(i == 0 && !d.withCover && !d.withToc)) p.newPage()
            if (p.number == 0) p.newPage()
            heading(p, s)
            pages["s$i"] = p.number
            var hi = 0
            blocks(p, Md.parse(s.markdown)) { pages["s$i.${hi++}"] = p.number }
        }
        if (d.references.isNotEmpty()) {
            p.newPage()
            pages["ref"] = p.number
            p.draw(layout(p, "DAFTAR PUSTAKA", size = p.f.sizePt + 2f, bold = true, align = Layout.Alignment.ALIGN_CENTER))
            p.space(p.f.sizePt * 1.5f)
            val hang = cm(1.25).toInt()
            d.references.forEach { r ->
                p.draw(layout(p, styled(r), first = 0, rest = hang, spacing = 1f))
                p.space(p.f.sizePt * 0.6f)
            }
        }
        p.finish()
        return pages
    }

    fun write(d: StudentDoc, out: File) {
        val pages = render(null, d, emptyMap()) // hitung halaman dulu
        val pdf = PdfDocument()
        try {
            render(pdf, d, pages)
            out.parentFile?.mkdirs()
            out.outputStream().use { pdf.writeTo(it) }
        } finally { pdf.close() }
    }
}
