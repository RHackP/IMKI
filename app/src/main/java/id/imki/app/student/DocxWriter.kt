package id.imki.app.student

import id.imki.app.ui.Block
import id.imki.app.ui.Md
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

/** Bikin file Word (.docx) rapi sesuai format penulisan kampus, tanpa library tambahan. */
object DocxWriter {

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun cm(v: Double) = (v * 567).roundToInt()

    private class Ctx(val f: DocFormat) {
        val sb = StringBuilder()
        val line get() = (240 * f.spacing).roundToInt()
        val halfPt get() = f.sizePt * 2
    }

    private fun runsXml(text: String, size: Int? = null, forceBold: Boolean = false): String =
        Inline.runs(text).joinToString("") { r ->
            val props = StringBuilder()
            if (r.bold || forceBold) props.append("<w:b/>")
            if (r.italic) props.append("<w:i/>")
            if (size != null) props.append("<w:sz w:val=\"$size\"/><w:szCs w:val=\"$size\"/>")
            val rpr = if (props.isNotEmpty()) "<w:rPr>$props</w:rPr>" else ""
            "<w:r>$rpr<w:t xml:space=\"preserve\">${esc(r.text)}</w:t></w:r>"
        }

    private fun para(
        c: Ctx, text: String, align: String = "both", firstLine: Int = 0, hanging: Int = 0, left: Int = 0,
        style: String? = null, size: Int? = null, bold: Boolean = false, before: Int = 0, after: Int = 0,
        pageBreakBefore: Boolean = false, line: Int? = null,
    ) {
        c.sb.append("<w:p><w:pPr>")
        if (style != null) c.sb.append("<w:pStyle w:val=\"$style\"/>")
        if (pageBreakBefore) c.sb.append("<w:pageBreakBefore/>")
        c.sb.append("<w:spacing w:before=\"$before\" w:after=\"$after\" w:line=\"${line ?: c.line}\" w:lineRule=\"auto\"/>")
        if (firstLine > 0 || hanging > 0 || left > 0) {
            c.sb.append("<w:ind w:left=\"$left\"")
            if (firstLine > 0) c.sb.append(" w:firstLine=\"$firstLine\"")
            if (hanging > 0) c.sb.append(" w:hanging=\"$hanging\"")
            c.sb.append("/>")
        }
        c.sb.append("<w:jc w:val=\"$align\"/></w:pPr>")
        c.sb.append(runsXml(text, size, bold))
        c.sb.append("</w:p>")
    }

    private fun pageBreak(c: Ctx) {
        c.sb.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
    }

    private fun table(c: Ctx, t: Block.Table) {
        val cols = t.header.size.coerceAtLeast(1)
        val border = "<w:top w:val=\"single\" w:sz=\"4\" w:color=\"000000\"/><w:left w:val=\"single\" w:sz=\"4\" w:color=\"000000\"/>" +
            "<w:bottom w:val=\"single\" w:sz=\"4\" w:color=\"000000\"/><w:right w:val=\"single\" w:sz=\"4\" w:color=\"000000\"/>" +
            "<w:insideH w:val=\"single\" w:sz=\"4\" w:color=\"000000\"/><w:insideV w:val=\"single\" w:sz=\"4\" w:color=\"000000\"/>"
        c.sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"5000\" w:type=\"pct\"/><w:jc w:val=\"center\"/><w:tblBorders>$border</w:tblBorders>")
        c.sb.append("<w:tblCellMar><w:left w:w=\"80\" w:type=\"dxa\"/><w:right w:w=\"80\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr><w:tblGrid>")
        val usable = 11906 - cm(c.f.marginLeftCm) - cm(c.f.marginRightCm)
        repeat(cols) { c.sb.append("<w:gridCol w:w=\"${usable / cols}\"/>") }
        c.sb.append("</w:tblGrid>")
        val small = (c.f.sizePt - 1).coerceAtLeast(9) * 2
        (listOf(t.header) + t.rows).forEachIndexed { ri, row ->
            c.sb.append("<w:tr>")
            if (ri == 0) c.sb.append("<w:trPr><w:tblHeader/></w:trPr>")
            for (ci in 0 until cols) {
                c.sb.append("<w:tc><w:tcPr><w:tcW w:w=\"0\" w:type=\"auto\"/>")
                if (ri == 0) c.sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"E7E6F7\"/>")
                c.sb.append("</w:tcPr>")
                para(c, row.getOrElse(ci) { "" }, align = if (ri == 0) "center" else "left", size = small, bold = ri == 0, line = 240)
                c.sb.append("</w:tc>")
            }
            c.sb.append("</w:tr>")
        }
        c.sb.append("</w:tbl>")
        para(c, "", line = 240)
    }

    private fun blocks(c: Ctx, md: String) {
        for (b in Md.parse(md)) {
            when (b) {
                is Block.Heading -> para(
                    c, b.text, align = "left", style = if (b.level <= 3) "Heading2" else "Heading3",
                    bold = true, before = 120, after = 60
                )
                is Block.Para -> b.text.split("\n").filter { it.isNotBlank() }.forEach {
                    para(c, it.trim(), firstLine = cm(1.25))
                }
                is Block.Bullet -> b.items.forEachIndexed { i, item ->
                    val mark = if (b.ordered) "${i + 1}." else "•"
                    para(c, "$mark\t$item", left = cm(1.25), hanging = cm(0.63))
                }
                is Block.Code -> b.text.lines().forEach { para(c, it, align = "left", line = 240) }
                is Block.Table -> table(c, b)
            }
        }
    }

    private fun cover(c: Ctx, d: StudentDoc) {
        val big = 28
        para(c, d.type.coverLabel, align = "center", bold = true, size = big, after = 240)
        para(c, d.title.uppercase(), align = "center", bold = true, size = 28, after = 480)
        if (d.cover.subject.isNotBlank()) {
            para(c, "Diajukan untuk memenuhi tugas mata kuliah", align = "center")
            para(c, d.cover.subject, align = "center", bold = true, after = 120)
        }
        if (d.cover.lecturer.isNotBlank()) para(c, "Dosen Pengampu: ${d.cover.lecturer}", align = "center", after = 480)
        if (d.cover.authors.isNotEmpty()) {
            para(c, "Disusun oleh:", align = "center", bold = true, before = 480)
            d.cover.authors.forEach { para(c, it, align = "center") }
        }
        listOf(d.cover.faculty, d.cover.institution, d.cover.city, d.cover.year).filter { it.isNotBlank() }
            .forEachIndexed { i, l -> para(c, l.uppercase(), align = "center", bold = true, before = if (i == 0) 960 else 0) }
    }

    private fun toc(c: Ctx, d: StudentDoc) {
        para(c, "DAFTAR ISI", align = "center", style = "TOCHeading", bold = true, pageBreakBefore = true, after = 240)
        c.sb.append("<w:p><w:r><w:fldChar w:fldCharType=\"begin\" w:dirty=\"true\"/></w:r>")
        c.sb.append("<w:r><w:instrText xml:space=\"preserve\"> TOC \\o \"1-2\" \\h \\z \\u </w:instrText></w:r>")
        c.sb.append("<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r></w:p>")
        d.sections.filter { it.inToc }.forEach { s ->
            para(c, s.heading.replace("\n", " "), align = "left")
            Md.parse(s.markdown).filterIsInstance<Block.Heading>().forEach { h -> para(c, h.text, align = "left", left = cm(1.0)) }
        }
        if (d.references.isNotEmpty()) para(c, "DAFTAR PUSTAKA", align = "left")
        c.sb.append("<w:p><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p>")
    }

    fun write(d: StudentDoc, out: File) {
        val c = Ctx(d.format)
        if (d.withCover) cover(c, d) else para(c, d.title, align = "center", bold = true, size = 28, after = 240)
        if (d.withToc) toc(c, d)
        d.sections.forEachIndexed { i, s ->
            val lines = s.heading.split("\n")
            val breakBefore = s.pageBreak && (d.withCover || d.withToc || i > 0)
            lines.forEachIndexed { li, l ->
                para(
                    c, l, align = if (s.centered) "center" else "left",
                    style = if (li == lines.lastIndex) "Heading1" else null,
                    bold = true, pageBreakBefore = breakBefore && li == 0,
                    before = if (!breakBefore && li == 0) 240 else 0, after = if (li == lines.lastIndex) 240 else 0
                )
            }
            blocks(c, s.markdown)
        }
        if (d.references.isNotEmpty()) {
            para(c, "DAFTAR PUSTAKA", align = "center", style = "Heading1", bold = true, pageBreakBefore = d.withToc, before = 240, after = 240)
            d.references.forEach { para(c, it, align = "left", left = cm(1.25), hanging = cm(1.25)) }
        }

        val f = d.format
        val sect = "<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rIdFooter\"/>" +
            "<w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
            "<w:pgMar w:top=\"${cm(f.marginTopCm)}\" w:right=\"${cm(f.marginRightCm)}\" w:bottom=\"${cm(f.marginBottomCm)}\" " +
            "w:left=\"${cm(f.marginLeftCm)}\" w:header=\"709\" w:footer=\"709\" w:gutter=\"0\"/>" +
            "<w:titlePg/></w:sectPr>"

        val ns = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""
        val document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:document $ns><w:body>${c.sb}$sect</w:body></w:document>"

        val font = esc(f.font)
        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="$font" w:hAnsi="$font" w:eastAsia="$font" w:cs="$font"/><w:sz w:val="${c.halfPt}"/><w:szCs w:val="${c.halfPt}"/><w:lang w:val="id-ID"/></w:rPr></w:rPrDefault>
<w:pPrDefault><w:pPr><w:spacing w:after="0" w:line="${c.line}" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>
<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/></w:style>
<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/><w:pPr><w:keepNext/><w:outlineLvl w:val="0"/></w:pPr><w:rPr><w:b/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/><w:pPr><w:keepNext/><w:outlineLvl w:val="1"/></w:pPr><w:rPr><w:b/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/><w:pPr><w:keepNext/><w:outlineLvl w:val="2"/></w:pPr><w:rPr><w:b/><w:i/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="TOCHeading"><w:name w:val="TOC Heading"/><w:basedOn w:val="Normal"/><w:rPr><w:b/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Footer"><w:name w:val="footer"/><w:basedOn w:val="Normal"/></w:style>
</w:styles>"""

        val footer = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:pPr><w:pStyle w:val="Footer"/><w:jc w:val="center"/></w:pPr><w:r><w:fldChar w:fldCharType="begin"/></w:r><w:r><w:instrText xml:space="preserve"> PAGE </w:instrText></w:r><w:r><w:fldChar w:fldCharType="separate"/></w:r><w:r><w:t>1</w:t></w:r><w:r><w:fldChar w:fldCharType="end"/></w:r></w:p></w:ftr>"""

        val settings = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:settings xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:updateFields w:val="true"/><w:defaultTabStop w:val="709"/><w:compat><w:compatSetting w:name="compatibilityMode" w:uri="http://schemas.microsoft.com/office/word" w:val="15"/></w:compat></w:settings>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
<Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/>
<Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
</Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
</Relationships>"""

        val docRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
<Relationship Id="rIdSettings" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings" Target="settings.xml"/>
<Relationship Id="rIdFooter" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
</Relationships>"""

        val author = esc(d.cover.authors.firstOrNull() ?: "IMKI")
        val core = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"><dc:title>${esc(d.title)}</dc:title><dc:creator>$author</dc:creator></cp:coreProperties>"""

        ZipOutputStream(out.outputStream()).use { z ->
            fun put(name: String, body: String) {
                z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
            put("[Content_Types].xml", contentTypes)
            put("_rels/.rels", rels)
            put("docProps/core.xml", core)
            put("word/document.xml", document)
            put("word/styles.xml", styles)
            put("word/settings.xml", settings)
            put("word/footer1.xml", footer)
            put("word/_rels/document.xml.rels", docRels)
        }
    }
}
