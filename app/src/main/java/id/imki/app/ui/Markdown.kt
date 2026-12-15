package id.imki.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Potongan isi jawaban. */
sealed class Block {
    data class Para(val text: String) : Block()
    data class Heading(val level: Int, val text: String) : Block()
    data class Bullet(val items: List<String>, val ordered: Boolean) : Block()
    data class Code(val text: String) : Block()
    data class Table(val header: List<String>, val rows: List<List<String>>) : Block()
}

object Md {
    private val sepRow = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")

    fun cells(line: String): List<String> {
        var l = line.trim()
        if (l.startsWith("|")) l = l.substring(1)
        if (l.endsWith("|")) l = l.dropLast(1)
        return l.split("|").map { it.trim() }
    }

    fun parse(text: String): List<Block> {
        val lines = text.replace("\r", "").split("\n")
        val out = mutableListOf<Block>()
        val para = StringBuilder()
        fun flush() {
            if (para.isNotBlank()) out += Block.Para(para.toString().trim())
            para.clear()
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val tr = line.trim()
            when {
                tr.startsWith("```") -> {
                    flush()
                    val sb = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) {
                        sb.append(lines[i]).append('\n'); i++
                    }
                    out += Block.Code(sb.toString().trimEnd())
                }
                tr.contains("|") && i + 1 < lines.size && sepRow.matches(lines[i + 1]) -> {
                    flush()
                    val header = cells(tr)
                    i += 2
                    val rows = mutableListOf<List<String>>()
                    while (i < lines.size && lines[i].trim().contains("|") && lines[i].isNotBlank()) {
                        val c = cells(lines[i])
                        rows += List(header.size) { c.getOrElse(it) { "" } }
                        i++
                    }
                    out += Block.Table(header, rows)
                    continue
                }
                Regex("^#{1,6}\\s+").containsMatchIn(tr) -> {
                    flush()
                    val level = tr.takeWhile { it == '#' }.length
                    out += Block.Heading(level, tr.drop(level).trim())
                }
                Regex("^([-*•]|\\d+[.)])\\s+").containsMatchIn(tr) -> {
                    flush()
                    val ordered = Regex("^\\d+[.)]\\s+").containsMatchIn(tr)
                    val items = mutableListOf<String>()
                    while (i < lines.size) {
                        val l = lines[i].trim()
                        val m = Regex("^([-*•]|\\d+[.)])\\s+(.*)$").find(l)
                        if (m != null) items += m.groupValues[2]
                        else if (l.isNotEmpty() && items.isNotEmpty() && lines[i].startsWith("  ")) {
                            items[items.lastIndex] = items.last() + " " + l
                        } else break
                        i++
                    }
                    out += Block.Bullet(items, ordered)
                    continue
                }
                tr.isEmpty() -> flush()
                else -> {
                    if (para.isNotEmpty()) para.append('\n')
                    para.append(line)
                }
            }
            i++
        }
        flush()
        return out
    }

    /** **tebal**, *miring*, `kode` */
    fun inline(text: String, codeBg: Color): AnnotatedString = buildAnnotatedString {
        val re = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|\\*([^*\\s][^*]*?)\\*")
        var last = 0
        for (m in re.findAll(text)) {
            append(text.substring(last, m.range.first))
            when {
                m.groups[1] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
                m.groups[2] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[2]) }
                m.groups[3] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(m.groupValues[3]) }
                m.groups[4] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(m.groupValues[4]) }
            }
            last = m.range.last + 1
        }
        append(text.substring(last))
    }

    fun plain(s: String) = s.replace(Regex("\\*\\*|__|`"), "")
}

@Composable
fun MarkdownView(text: String, onCopy: (String, String) -> Unit) {
    val blocks = remember(text) { Md.parse(text) }
    val codeBg = Color(0x33FFFFFF)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { b ->
            when (b) {
                is Block.Para -> SelectionContainer { Text(Md.inline(b.text, codeBg), style = MaterialTheme.typography.bodyLarge) }
                is Block.Heading -> Text(
                    Md.inline(b.text, codeBg),
                    style = if (b.level <= 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                is Block.Bullet -> SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        b.items.forEachIndexed { i, it ->
                            Row {
                                Text(if (b.ordered) "${i + 1}." else "•", modifier = Modifier.width(22.dp), style = MaterialTheme.typography.bodyLarge)
                                Text(Md.inline(it, codeBg), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                is Block.Code -> Box(
                    Modifier.fillMaxWidth().background(Color(0x55000000), RoundedCornerShape(10.dp)).padding(10.dp)
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("kode", fontSize = 11.sp, color = Color(0xAAFFFFFF), modifier = Modifier.weight(1f))
                            IconButton(onClick = { onCopy(b.text, "Kode disalin") }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Outlined.ContentCopy, "Salin kode", modifier = Modifier.size(16.dp))
                            }
                        }
                        SelectionContainer {
                            Text(b.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                                modifier = Modifier.horizontalScroll(rememberScrollState()))
                        }
                    }
                }
                is Block.Table -> TableView(b, onCopy)
            }
        }
    }
}

/**
 * Tabel jawaban:
 * - ikon salin = salin seluruh tabel (format TSV, bisa langsung di-paste ke Excel/Sheets/Word)
 * - ikon centang = mode pilih: ketuk sel / nomor baris buat milih, lalu salin yang dipilih
 */
@Composable
fun TableView(t: Block.Table, onCopy: (String, String) -> Unit) {
    var selecting by remember { mutableStateOf(false) }
    var selected by remember(t) { mutableStateOf(setOf<Pair<Int, Int>>()) } // (row, col), row -1 = header
    val border = Color(0x44FFFFFF)
    val headBg = Color(0x337B5CFF)
    val selBg = Color(0x662FD3FF)

    fun tsv(rows: List<List<String>>) = rows.joinToString("\n") { r -> r.joinToString("\t") { Md.plain(it) } }

    Column(
        Modifier.fillMaxWidth().border(1.dp, border, RoundedCornerShape(10.dp)).padding(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (selecting) "Ketuk sel / nomor baris" else "Tabel • ${t.rows.size} baris",
                fontSize = 11.sp, color = Color(0xAAFFFFFF), modifier = Modifier.weight(1f).padding(start = 6.dp)
            )
            if (selecting) {
                TextButton(onClick = {
                    if (selected.isNotEmpty()) {
                        val rowsIdx = selected.map { it.first }.distinct().sorted()
                        val colsIdx = selected.map { it.second }.distinct().sorted()
                        val all = listOf(t.header) + t.rows
                        val text = rowsIdx.joinToString("\n") { r ->
                            colsIdx.filter { (r to it) in selected }.joinToString("\t") { c -> Md.plain(all[r + 1][c]) }
                        }
                        onCopy(text, "${selected.size} sel disalin")
                    }
                    selecting = false; selected = emptySet()
                }) { Text("Salin pilihan (${selected.size})", fontSize = 12.sp) }
                IconButton(onClick = { selecting = false; selected = emptySet() }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.Close, "Batal", modifier = Modifier.size(18.dp))
                }
            } else {
                IconButton(onClick = { selecting = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.CheckBox, "Pilih sebagian", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onCopy(tsv(listOf(t.header) + t.rows), "Tabel disalin") }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.ContentCopy, "Salin tabel", modifier = Modifier.size(18.dp))
                }
            }
        }
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            val all = listOf(t.header) + t.rows
            val colW = t.header.indices.map { c ->
                (all.maxOf { Md.plain(it.getOrElse(c) { "" }).length } * 8 + 20).coerceIn(70, 220).dp
            }
            all.forEachIndexed { ri, row ->
                val r = ri - 1
                Row(Modifier.height(IntrinsicSize.Min)) {
                    if (selecting) {
                        Box(
                            Modifier.width(30.dp).fillMaxHeight().padding(2.dp)
                                .clickable {
                                    val rowCells = row.indices.map { r to it }.toSet()
                                    selected = if (selected.containsAll(rowCells)) selected - rowCells else selected + rowCells
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) { Text(if (r < 0) "#" else "${r + 1}", fontSize = 11.sp, color = Color(0xAAFFFFFF)) }
                    }
                    row.forEachIndexed { ci, cell ->
                        val isSel = (r to ci) in selected
                        Box(
                            Modifier
                                .width(colW.getOrElse(ci) { 100.dp })
                                .fillMaxHeight()
                                .border(0.5.dp, border)
                                .background(if (isSel) selBg else if (r < 0) headBg else Color.Transparent)
                                .then(if (selecting) Modifier.clickable {
                                    selected = if (isSel) selected - (r to ci) else selected + (r to ci)
                                } else Modifier)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text(
                                Md.inline(cell, Color(0x33FFFFFF)),
                                fontSize = 14.sp,
                                fontWeight = if (r < 0) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.size(2.dp))
    }
}
