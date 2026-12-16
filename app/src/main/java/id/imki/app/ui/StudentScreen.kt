package id.imki.app.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.imki.app.Attachment
import id.imki.app.Attachments
import id.imki.app.FileActions
import id.imki.app.Imki
import id.imki.app.student.Citation
import id.imki.app.student.CoverInfo
import id.imki.app.student.DocFormat
import id.imki.app.student.DocType
import id.imki.app.student.DeckTheme
import id.imki.app.student.StudentJob
import id.imki.app.student.StudentRequest
import id.imki.app.student.StudentResult
import id.imki.app.student.StudentWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val SP = "student_form"

@Composable
fun StudentScreen(onBack: () -> Unit, toast: (String) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val running by StudentJob.running.collectAsState()
    val result by StudentJob.result.collectAsState()
    Column(Modifier.fillMaxSize().background(BgGradient).statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Kembali") }
            LiveFace(30.dp)
            Spacer(Modifier.width(8.dp))
            Column {
                Text("Mode Mahasiswa", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("Makalah, skripsi, jurnal, PPT, dan lainnya", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Buat baru") })
            Tab(tab == 1, { tab = 1 }, text = { Text("Hasil") })
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (tab == 0) {
                if (running) Working()
                else {
                    StudentJob.error.collectAsState().value?.let { Card { Text("Gagal: $it", color = Color(0xFFFF8A8A)) } }
                    result?.let { ResultCard(it, toast, startOpen = true, onDelete = { StudentJob.result.value = null }) }
                    Form(toast)
                }
            } else History(toast)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color(0x1AFFFFFF), RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun Label(t: String) = Text(t, fontWeight = FontWeight.Bold, color = ImkiCyan)

@Composable
private fun Hint(t: String) = Text(t, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(items: List<T>, selected: (T) -> Boolean, label: (T) -> String, onClick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { FilterChip(selected(it), { onClick(it) }, label = { Text(label(it)) }) }
    }
}

// ------------------------------------------------------------------ form

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Form(toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences(SP, Context.MODE_PRIVATE) }
    var type by remember { mutableStateOf(DocType.MAKALAH) }
    var topic by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var pages by remember { mutableFloatStateOf(sp.getInt("pages", 12).toFloat()) }
    var slides by remember { mutableFloatStateOf(sp.getInt("slides", 10).toFloat()) }
    var english by remember { mutableStateOf(false) }
    val outputs = remember { mutableStateListOf(*sp.getString("outputs", "docx")!!.split(",").filter { it.isNotBlank() }.toTypedArray()) }
    var pptImages by remember { mutableStateOf(sp.getBoolean("pptImages", true)) }
    var deckTheme by remember { mutableStateOf(sp.getString("deckTheme", "")!!) }
    var agenda by remember { mutableStateOf(sp.getBoolean("agenda", true)) }
    var review by remember { mutableStateOf(sp.getBoolean("review", true)) }
    val rewindImg = remember { Imki.prefs.rewindFor(id.imki.app.Prefs.FEATURE_IMAGE) }
    var citation by remember { mutableStateOf(sp.getString("citation", "APA")!!) }
    var font by remember { mutableStateOf(sp.getString("font", "Times New Roman")!!) }
    var size by remember { mutableIntStateOf(sp.getInt("size", 12)) }
    var spacing by remember { mutableStateOf(sp.getFloat("spacing", 1.5f).toDouble()) }
    var margins by remember { mutableStateOf(sp.getString("margins", "4-3-3-3")!!) }
    var subject by remember { mutableStateOf(sp.getString("subject", "")!!) }
    var lecturer by remember { mutableStateOf(sp.getString("lecturer", "")!!) }
    var authors by remember { mutableStateOf(sp.getString("authors", "")!!) }
    var faculty by remember { mutableStateOf(sp.getString("faculty", "")!!) }
    var campus by remember { mutableStateOf(sp.getString("campus", "")!!) }
    var city by remember { mutableStateOf(sp.getString("city", "")!!) }
    var year by remember { mutableStateOf(Calendar.getInstance().get(Calendar.YEAR).toString()) }
    val guide = remember { mutableStateListOf<Attachment>() }
    var useGuide by remember { mutableStateOf(true) }
    var showFormat by remember { mutableStateOf(false) }
    var showCover by remember { mutableStateOf(subject.isBlank()) }

    LaunchedEffect(Unit) {
        StudentJob.prefill.collect { p ->
            if (p != null) { type = p.first; topic = p.second; StudentJob.prefill.value = null }
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.take(3).forEach { u -> Attachments.import(ctx, u)?.let { guide += it } ?: toast("File gak kebaca") }
    }

    Card {
        Label("Jenis tugas")
        Chips(DocType.entries, { it == type }, { it.label }) { type = it }
        OutlinedTextField(topic, { topic = it }, Modifier.fillMaxWidth(), label = { Text("Topik / judul") },
            placeholder = { Text("mis. Pengaruh media sosial terhadap prestasi belajar mahasiswa") }, minLines = 2)
        OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Catatan tambahan (opsional)") },
            placeholder = { Text("mis. fokus ke Gen Z, metode kuantitatif, studi kasus di kampus X") }, minLines = 2)
        if (type == DocType.PPT) {
            Text("Jumlah slide isi: ${slides.toInt()}")
            Slider(slides, { slides = it }, valueRange = 5f..25f, steps = 19)
            SwitchLine("Tambah gambar ilustrasi",
                if (rewindImg) "Sampul + sampai 5 slide dikasih gambar AI (pakai Rewind)" else "Sampul + 2 slide dikasih gambar AI gratis (agak lama, ±1 menit per gambar)", pptImages) { pptImages = it }
        } else {
            Text("Perkiraan panjang: ${pages.toInt()} halaman")
            Slider(pages, { pages = it }, valueRange = 5f..60f, steps = 54)
        }
        Label("Bahasa")
        Chips(listOf(false, true), { it == english }, { if (it) "English" else "Indonesia" }) { english = it }
        if (type != DocType.PPT) {
            Label("Hasil file")
            Chips(listOf("docx", "pdf", "pptx"), { it in outputs }, { mapOf("docx" to "Word", "pdf" to "PDF", "pptx" to "PPT juga")[it]!! }) {
                if (it in outputs) { if (outputs.size > 1) outputs.remove(it) } else outputs += it
            }
            if ("pptx" in outputs) SwitchLine("Gambar di PPT", "", pptImages) { pptImages = it }
            SwitchLine("Cek ulang tiap bab", "AI baca ulang tiap bab kayak dosen: buang klaim/sitasi yang gak didukung, rapihin bahasa. Lebih bagus, tapi 2x lebih lama", review) { review = it }
        }
        if (type == DocType.PPT || "pptx" in outputs) {
            Label("Tampilan PPT")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(deckTheme.isBlank(), { deckTheme = "" }, label = { Text("Otomatis") })
                DeckTheme.ALL.forEach { th ->
                    FilterChip(deckTheme == th.name, { deckTheme = th.name }, label = { Text(th.name) }, leadingIcon = {
                        Row {
                            Box(Modifier.size(10.dp).background(Color(android.graphics.Color.parseColor("#" + th.accent)), RoundedCornerShape(5.dp)))
                            Box(Modifier.size(10.dp).background(Color(android.graphics.Color.parseColor("#" + th.accent2)), RoundedCornerShape(5.dp)))
                        }
                    })
                }
            }
            Hint("Otomatis = warna dipilihin sesuai topik. Slide-nya campur: poin, kartu, alur/proses, perbandingan, angka, tabel, gambar, plus catatan pembicara.")
            SwitchLine("Slide agenda", "Daftar isi singkat setelah slide judul", agenda) { agenda = it }
        }
    }

    Card {
        Row(Modifier.fillMaxWidth().clickable { showCover = !showCover }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Sampul")
                Hint(listOf(subject, campus).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "Isi data sampul (disimpan buat berikutnya)" })
            }
            Icon(if (showCover) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        if (showCover) {
            Field("Mata kuliah", subject) { subject = it }
            Field("Dosen pengampu", lecturer) { lecturer = it }
            OutlinedTextField(authors, { authors = it }, Modifier.fillMaxWidth(), label = { Text("Penulis (1 baris 1 orang, + NIM)") },
                placeholder = { Text("Casa (2101234567)") }, minLines = 2)
            Field("Fakultas / Prodi", faculty) { faculty = it }
            Field("Nama kampus", campus) { campus = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("Kota", city) { city = it } }
                Box(Modifier.weight(1f)) { Field("Tahun", year, number = true) { year = it } }
            }
        }
    }

    Card {
        Row(Modifier.fillMaxWidth().clickable { showFormat = !showFormat }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Format penulisan")
                Hint("$font $size pt • spasi $spacing • margin $margins cm • $citation")
            }
            Icon(if (showFormat) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        if (showFormat) {
            Text("Gaya sitasi")
            Chips(Citation.STYLES, { it == citation }, { it }) { citation = it }
            Text("Font")
            Chips(listOf("Times New Roman", "Arial", "Calibri"), { it == font }, { it }) { font = it }
            Text("Ukuran")
            Chips(listOf(11, 12), { it == size }, { "$it pt" }) { size = it }
            Text("Spasi")
            Chips(listOf(1.0, 1.15, 1.5, 2.0), { it == spacing }, { it.toString() }) { spacing = it }
            Text("Margin (kiri-atas-kanan-bawah, cm)")
            Chips(listOf("4-3-3-3", "3-3-3-3", "2.54-2.54-2.54-2.54"), { it == margins }, { it }) { margins = it }
        }
        Spacer(Modifier.height(4.dp))
        Label("Pedoman kampus (opsional)")
        Hint("Upload PDF/Word/foto pedoman penulisan. IMKI ikutin format & susunan babnya.")
        guide.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Description, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(a.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { guide.remove(a) }) { Icon(Icons.Outlined.Close, "Hapus") }
            }
        }
        OutlinedButton(onClick = {
            pick.launch(arrayOf("application/pdf", "image/*", "text/plain",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        }) { Icon(Icons.Outlined.AttachFile, null); Spacer(Modifier.width(6.dp)); Text("Upload pedoman") }
        if (guide.isNotEmpty()) SwitchLine("Pakai format dari pedoman", "Kalau pedoman nyebut font/spasi/margin/sitasi", useGuide) { useGuide = it }
    }

    Button(
        onClick = {
            if (topic.isBlank()) { toast("Isi topiknya dulu, ya"); return@Button }
            val m = margins.split("-").mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 4 } ?: listOf(4.0, 3.0, 3.0, 3.0)
            sp.edit().putInt("pages", pages.toInt()).putInt("slides", slides.toInt()).putString("outputs", outputs.joinToString(","))
                .putBoolean("pptImages", pptImages).putString("deckTheme", deckTheme).putBoolean("agenda", agenda).putBoolean("review", review)
                .putString("citation", citation).putString("font", font).putInt("size", size)
                .putFloat("spacing", spacing.toFloat()).putString("margins", margins).putString("subject", subject)
                .putString("lecturer", lecturer).putString("authors", authors).putString("faculty", faculty)
                .putString("campus", campus).putString("city", city).apply()
            StudentJob.start(
                StudentRequest(
                    type = type, topic = topic.trim(), notes = notes.trim(),
                    cover = CoverInfo(subject, lecturer, authors.lines().map { it.trim() }.filter { it.isNotBlank() }, campus, faculty, city, year),
                    format = DocFormat(font, size, spacing, m[0], m[1], m[2], m[3], citation),
                    pages = pages.toInt(), slides = slides.toInt(), english = english,
                    outputs = if (type == DocType.PPT) setOf("pptx") else outputs.toSet(),
                    pptImages = pptImages, guideline = guide.toList(), useGuidelineFormat = useGuide,
                    deckTheme = deckTheme, pptAgenda = agenda, review = review,
                )
            )
        },
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = ImkiPurple, contentColor = Color.White),
    ) { Text("Garap sekarang", fontWeight = FontWeight.Bold) }
    Hint("IMKI nyari jurnal & buku asli (OpenAlex/Crossref) buat sitasinya, jadi daftar pustakanya bukan karangan. Hasilnya draf: tetap dicek dan disesuaikan sendiri, ya.")
}

@Composable
private fun Field(label: String, value: String, number: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default)
}

@Composable
private fun SwitchLine(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Column(Modifier.weight(1f)) { Text(title); if (desc.isNotBlank()) Hint(desc) }
        Switch(checked, onChange)
    }
}

// ------------------------------------------------------------------ lagi jalan

@Composable
private fun Working() {
    val status by StudentJob.status.collectAsState()
    val progress by StudentJob.progress.collectAsState()
    val steps by StudentJob.steps.collectAsState()
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveFace(40.dp)
            Spacer(Modifier.width(10.dp))
            AnimatedContent(status, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "st") {
                Text(it, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = ImkiPurpleLight)
        Text("${(progress * 100).toInt()}%", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        steps.dropLast(1).forEach { Text("✓ $it", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Hint("Boleh keluar dari layar ini, IMKI tetap ngerjain dan kasih notifikasi kalau udah jadi.")
        TextButton(onClick = { StudentJob.cancel() }) { Text("Batalkan") }
    }
}

// ------------------------------------------------------------------ hasil

@Composable
private fun History(toast: (String) -> Unit) {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val list = remember(version, StudentJob.result.collectAsState().value) { StudentWriter.history(ctx) }
    if (list.isEmpty()) Hint("Belum ada hasil. Bikin dulu di tab \"Buat baru\".")
    list.forEach { r -> ResultCard(r, toast, startOpen = false, onDelete = { StudentWriter.delete(r); version++ }) }
}

@Composable
private fun ResultCard(r: StudentResult, toast: (String) -> Unit, startOpen: Boolean, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    var open by remember(r.dir) { mutableStateOf(startOpen) }
    Card {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.title, fontWeight = FontWeight.Bold)
                Hint("${r.type.label} • ${SimpleDateFormat("d MMM yyyy, HH:mm", Locale("id")).format(Date(r.time))} • ${r.refCount} sumber")
            }
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        r.files.forEach { f -> FileRow(f, ctx, toast) }
        if (open) {
            if (r.scores.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Label("Perkiraan mirip tulisan AI")
                Hint("Perkiraan kasar dari gaya tulisan, bukan hasil Turnitin atau detektor resmi. Bagian yang tinggi enaknya ditulis ulang pakai kata-kata lu sendiri.")
                r.scores.forEach { s ->
                    val c = when { s.score.percent < 30 -> Color(0xFF5BE49B); s.score.percent < 60 -> Color(0xFFFFC857); else -> Color(0xFFFF7A7A) }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.heading, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${s.score.percent}% • ${s.score.label}", fontSize = 12.sp, color = c)
                        }
                        LinearProgressIndicator(progress = { s.score.percent / 100f }, modifier = Modifier.fillMaxWidth().height(4.dp), color = c)
                        Text(s.score.reasons.joinToString(" • "), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            r.notes.forEach { Text("• $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            TextButton(onClick = onDelete) { Icon(Icons.Outlined.DeleteOutline, null); Spacer(Modifier.width(4.dp)); Text("Hapus") }
        }
    }
}

@Composable
private fun FileRow(f: File, ctx: Context, toast: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(0x14FFFFFF), RoundedCornerShape(12.dp)).padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Description, null, Modifier.size(20.dp), tint = ImkiPurpleLight)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
            Hint("${f.extension.uppercase()} • ${(f.length() / 1024).coerceAtLeast(1)} KB")
        }
        IconButton(onClick = { if (!FileActions.open(ctx, f)) toast("Gak ada aplikasi buat buka ${f.extension.uppercase()}. Install WPS/Google Docs dulu.") }) {
            Icon(Icons.Outlined.OpenInNew, "Buka")
        }
        IconButton(onClick = { FileActions.share(ctx, f) }) { Icon(Icons.Outlined.Share, "Bagikan") }
        IconButton(onClick = {
            val where = FileActions.saveToDevice(ctx, f)
            if (where != null) toast("Tersimpan di $where") else FileActions.share(ctx, f)
        }) { Icon(Icons.Outlined.Download, "Simpan") }
    }
}
