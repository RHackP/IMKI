package id.imki.app.student

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Bikin PowerPoint (.pptx) desain minimalis: latar putih, garis aksen ungu tipis,
 * judul tegas, poin rapi di kiri, gambar di kanan, tabel bersih.
 */
object PptxWriter {
    private const val W = 12192000L
    private const val H = 6858000L
    private const val IN = 914400L
    private const val ACCENT = "7B5CFF"
    private const val ACCENT2 = "2FB8E6"
    private const val DARK = "1F1B3A"
    private const val GRAY = "6B6880"
    private const val FONT_TITLE = "Calibri Light"
    private const val FONT_BODY = "Calibri"

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private var shapeId = 2

    private fun runs(text: String, size: Int, color: String, font: String, boldAll: Boolean = false): String =
        Inline.runs(text).joinToString("") { r ->
            val b = if (r.bold || boldAll) " b=\"1\"" else ""
            val i = if (r.italic) " i=\"1\"" else ""
            "<a:r><a:rPr lang=\"id-ID\" sz=\"${size * 100}\"$b$i dirty=\"0\"><a:solidFill><a:srgbClr val=\"$color\"/></a:solidFill>" +
                "<a:latin typeface=\"$font\"/><a:cs typeface=\"$font\"/></a:rPr><a:t>${esc(r.text)}</a:t></a:r>"
        }

    private fun textBox(
        x: Long, y: Long, w: Long, h: Long, paragraphs: List<String>, size: Int, color: String,
        font: String = FONT_BODY, bold: Boolean = false, bullets: Boolean = false, align: String = "l",
        anchor: String = "t", autofit: Boolean = true, spaceAfter: Int = 0,
    ): String {
        val id = shapeId++
        val paras = paragraphs.joinToString("") { p ->
            val bu = if (bullets) "<a:buClr><a:srgbClr val=\"$ACCENT\"/></a:buClr><a:buFont typeface=\"Arial\"/><a:buChar char=\"•\"/>"
            else "<a:buNone/>"
            val ind = if (bullets) " marL=\"342900\" indent=\"-342900\"" else ""
            "<a:p><a:pPr algn=\"$align\"$ind><a:spcBef><a:spcPts val=\"${if (bullets) 600 else 0}\"/></a:spcBef>" +
                "<a:spcAft><a:spcPts val=\"$spaceAfter\"/></a:spcAft>$bu</a:pPr>${runs(p, size, color, font, bold)}</a:p>"
        }
        val fit = if (autofit) "<a:normAutofit/>" else "<a:noAutofit/>"
        return "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Teks $id\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>" +
            "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/></p:spPr>" +
            "<p:txBody><a:bodyPr wrap=\"square\" lIns=\"0\" tIns=\"0\" rIns=\"0\" bIns=\"0\" anchor=\"$anchor\">$fit</a:bodyPr><a:lstStyle/>$paras</p:txBody></p:sp>"
    }

    private fun rect(x: Long, y: Long, w: Long, h: Long, color: String, geom: String = "rect"): String {
        val id = shapeId++
        return "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Bentuk $id\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>" +
            "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm><a:prstGeom prst=\"$geom\"><a:avLst/></a:prstGeom>" +
            "<a:solidFill><a:srgbClr val=\"$color\"/></a:solidFill><a:ln><a:noFill/></a:ln></p:spPr></p:sp>"
    }

    private fun picture(rId: String, x: Long, y: Long, w: Long, h: Long): String {
        val id = shapeId++
        return "<p:pic><p:nvPicPr><p:cNvPr id=\"$id\" name=\"Gambar $id\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>" +
            "<p:blipFill><a:blip r:embed=\"$rId\"/><a:srcRect/><a:stretch><a:fillRect/></a:stretch></p:blipFill>" +
            "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm><a:prstGeom prst=\"roundRect\"><a:avLst><a:gd name=\"adj\" fmla=\"val 6000\"/></a:avLst></a:prstGeom></p:spPr></p:pic>"
    }

    private fun table(rows: List<List<String>>, x: Long, y: Long, w: Long): String {
        val id = shapeId++
        val cols = rows.maxOf { it.size }.coerceAtLeast(1)
        val colW = w / cols
        val rowH = 420000L
        val size = if (rows.size > 7 || cols > 4) 12 else 14
        val grid = (0 until cols).joinToString("") { "<a:gridCol w=\"$colW\"/>" }
        val trs = rows.mapIndexed { ri, r ->
            val tcs = (0 until cols).joinToString("") { ci ->
                val fill = when {
                    ri == 0 -> "<a:solidFill><a:srgbClr val=\"$ACCENT\"/></a:solidFill>"
                    ri % 2 == 0 -> "<a:solidFill><a:srgbClr val=\"F3F1FF\"/></a:solidFill>"
                    else -> "<a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill>"
                }
                val color = if (ri == 0) "FFFFFF" else DARK
                val line = "<a:lnB w=\"6350\"><a:solidFill><a:srgbClr val=\"DDDAF0\"/></a:solidFill></a:lnB>"
                "<a:tc><a:txBody><a:bodyPr/><a:lstStyle/><a:p>${runs(r.getOrElse(ci) { "" }, size, color, FONT_BODY, ri == 0)}</a:p></a:txBody>" +
                    "<a:tcPr marL=\"91440\" marR=\"91440\" marT=\"45720\" marB=\"45720\" anchor=\"ctr\">$line$fill</a:tcPr></a:tc>"
            }
            "<a:tr h=\"$rowH\">$tcs</a:tr>"
        }.joinToString("")
        return "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"$id\" name=\"Tabel $id\"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp=\"1\"/></p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr>" +
            "<p:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"${rowH * rows.size}\"/></p:xfrm>" +
            "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/table\"><a:tbl><a:tblPr firstRow=\"1\" bandRow=\"1\"/>" +
            "<a:tblGrid>$grid</a:tblGrid>$trs</a:tbl></a:graphicData></a:graphic></p:graphicFrame>"
    }

    private fun slideXml(shapes: String): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<p:sld xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
            "<p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
            "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>" +
            shapes + "</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"

    private fun footer(deckTitle: String, n: Int, total: Int): String =
        rect(0, H - 60000, W, 60000, "EEEBFF") +
            textBox(IN / 2, H - 420000, W / 2, 260000, listOf(deckTitle), 10, GRAY, autofit = false) +
            textBox(W - IN / 2 - 1500000, H - 420000, 1500000, 260000, listOf("$n / $total"), 10, GRAY, align = "r", autofit = false)

    fun write(deck: Deck, out: File) {
        val slidesXml = mutableListOf<Pair<String, String?>>() // xml, image path
        val total = deck.slides.size + 2

        // 1. judul
        shapeId = 2
        slidesXml += slideXml(
            rect(0, 0, 180000, H, ACCENT) + rect(180000, 0, 60000, H, ACCENT2) +
                textBox(IN, H / 2 - 1500000, W - 2 * IN, 1500000, listOf(deck.title), 40, DARK, FONT_TITLE, bold = true, anchor = "b") +
                rect(IN, H / 2 + 120000, 1400000, 50000, ACCENT) +
                textBox(IN, H / 2 + 320000, W - 2 * IN, 1200000, deck.subtitle.split("\n"), 18, GRAY)
        ) to null

        // 2. isi
        deck.slides.forEachIndexed { i, s ->
            shapeId = 2
            val sb = StringBuilder()
            sb.append(textBox(IN / 2 + 100000, 380000, W - IN, 700000, listOf(s.title), 30, DARK, FONT_TITLE, bold = true, anchor = "b"))
            sb.append(rect(IN / 2 + 100000, 1120000, 900000, 40000, ACCENT))
            val top = 1400000L
            val bottom = H - 700000L
            val hasImg = s.imagePath != null && File(s.imagePath).exists()
            when {
                s.table != null && s.table.isNotEmpty() -> {
                    if (s.bullets.isNotEmpty()) sb.append(
                        textBox(IN / 2 + 100000, top, W - IN, 600000, s.bullets.take(2), 16, GRAY)
                    )
                    val ty = if (s.bullets.isNotEmpty()) top + 700000 else top
                    sb.append(table(s.table.take(9), IN / 2 + 100000, ty, W - IN - 200000))
                }
                else -> {
                    val textW = if (hasImg) (W * 0.52).toLong() else W - IN - 200000
                    val size = when {
                        s.bullets.size > 6 || s.bullets.sumOf { it.length } > 520 -> 16
                        s.bullets.size > 4 -> 18
                        else -> 20
                    }
                    sb.append(textBox(IN / 2 + 100000, top, textW, bottom - top, s.bullets, size, DARK, bullets = true, spaceAfter = 300))
                    if (hasImg) {
                        val ix = (W * 0.58).toLong()
                        val iw = W - ix - IN / 2
                        val ih = (iw * 3 / 4).coerceAtMost(bottom - top)
                        sb.append(picture("rIdImg", ix, top + ((bottom - top) - ih) / 2, iw, ih))
                    }
                }
            }
            sb.append(footer(deck.title, i + 2, total))
            slidesXml += slideXml(sb.toString()) to (if (hasImg) s.imagePath else null)
        }

        // 3. penutup
        shapeId = 2
        slidesXml += slideXml(
            rect(0, 0, W, H, "1F1B3A") + rect(0, H - 80000, W, 80000, ACCENT) +
                textBox(IN, H / 2 - 900000, W - 2 * IN, 1000000, listOf("Terima Kasih"), 48, "FFFFFF", FONT_TITLE, bold = true, align = "ctr", anchor = "b") +
                textBox(IN, H / 2 + 200000, W - 2 * IN, 600000, listOf(deck.title), 18, "C9C3FF", align = "ctr")
        ) to null

        ZipOutputStream(out.outputStream()).use { z ->
            fun put(name: String, body: String) {
                z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
            val n = slidesXml.size
            put("[Content_Types].xml", contentTypes(n))
            put("_rels/.rels", ROOT_RELS)
            put("docProps/core.xml", core(deck.title))
            put("ppt/presentation.xml", presentation(n))
            put("ppt/_rels/presentation.xml.rels", presentationRels(n))
            put("ppt/slideMasters/slideMaster1.xml", MASTER)
            put("ppt/slideMasters/_rels/slideMaster1.xml.rels", MASTER_RELS)
            put("ppt/slideLayouts/slideLayout1.xml", LAYOUT)
            put("ppt/slideLayouts/_rels/slideLayout1.xml.rels", LAYOUT_RELS)
            put("ppt/theme/theme1.xml", THEME)
            slidesXml.forEachIndexed { i, (xml, img) ->
                put("ppt/slides/slide${i + 1}.xml", xml)
                val imgRel = if (img != null) {
                    z.putNextEntry(ZipEntry("ppt/media/image${i + 1}.jpg")); File(img).inputStream().use { it.copyTo(z) }; z.closeEntry()
                    "<Relationship Id=\"rIdImg\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"../media/image${i + 1}.jpg\"/>"
                } else ""
                put(
                    "ppt/slides/_rels/slide${i + 1}.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                        "<Relationship Id=\"rIdLayout\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>$imgRel</Relationships>"
                )
            }
        }
    }

    private fun contentTypes(n: Int) = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>" +
        "<Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/>" +
        "<Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/>" +
        "<Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/>" +
        "<Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>" +
        "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>" +
        (1..n).joinToString("") { "<Override PartName=\"/ppt/slides/slide$it.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>" } +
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
        "<p:sldIdLst>" + (1..n).joinToString("") { "<p:sldId id=\"${255 + it}\" r:id=\"rIdS$it\"/>" } + "</p:sldIdLst>" +
        "<p:sldSz cx=\"$W\" cy=\"$H\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/>" +
        "<p:defaultTextStyle><a:defPPr><a:defRPr lang=\"id-ID\"/></a:defPPr></p:defaultTextStyle></p:presentation>"

    private fun presentationRels(n: Int) = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rIdMaster\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>" +
        "<Relationship Id=\"rIdTheme\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme\" Target=\"theme/theme1.xml\"/>" +
        (1..n).joinToString("") { "<Relationship Id=\"rIdS$it\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" Target=\"slides/slide$it.xml\"/>" } +
        "</Relationships>"

    private const val SP_TREE_EMPTY = "<p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>" +
        "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr></p:spTree>"

    private const val MASTER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<p:sldMaster xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">" +
        "<p:cSld><p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg>$SP_TREE_EMPTY</p:cSld>" +
        "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>" +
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

    private const val THEME = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
        "<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" name=\"IMKI\"><a:themeElements>" +
        "<a:clrScheme name=\"IMKI\"><a:dk1><a:srgbClr val=\"1F1B3A\"/></a:dk1><a:lt1><a:srgbClr val=\"FFFFFF\"/></a:lt1><a:dk2><a:srgbClr val=\"2B2650\"/></a:dk2><a:lt2><a:srgbClr val=\"F3F1FF\"/></a:lt2>" +
        "<a:accent1><a:srgbClr val=\"7B5CFF\"/></a:accent1><a:accent2><a:srgbClr val=\"2FB8E6\"/></a:accent2><a:accent3><a:srgbClr val=\"C04BFF\"/></a:accent3><a:accent4><a:srgbClr val=\"FFB547\"/></a:accent4>" +
        "<a:accent5><a:srgbClr val=\"3DD598\"/></a:accent5><a:accent6><a:srgbClr val=\"FF6B8B\"/></a:accent6><a:hlink><a:srgbClr val=\"7B5CFF\"/></a:hlink><a:folHlink><a:srgbClr val=\"6B6880\"/></a:folHlink></a:clrScheme>" +
        "<a:fontScheme name=\"IMKI\"><a:majorFont><a:latin typeface=\"Calibri Light\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont><a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme>" +
        "<a:fmtScheme name=\"IMKI\"><a:fillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:fillStyleLst>" +
        "<a:lnStyleLst><a:ln w=\"6350\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln><a:ln w=\"12700\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln><a:ln w=\"19050\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln></a:lnStyleLst>" +
        "<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>" +
        "<a:bgFillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:bgFillStyleLst></a:fmtScheme>" +
        "</a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>"
}
