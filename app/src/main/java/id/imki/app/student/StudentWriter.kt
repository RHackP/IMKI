package id.imki.app.student

import android.content.Context
import id.imki.app.Attachment
import id.imki.app.CloudAi
import id.imki.app.Msg
import id.imki.app.Prefs
import id.imki.app.media.ImageTools
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StudentRequest(
    val type: DocType,
    val topic: String,
    val notes: String = "",
    val cover: CoverInfo = CoverInfo(),
    val format: DocFormat = DocFormat(),
    val pages: Int = 12,
    val slides: Int = 10,
    val english: Boolean = false,
    /** "docx", "pdf", "pptx" */
    val outputs: Set<String> = setOf("docx"),
    val pptImages: Boolean = true,
    /** Pedoman kampus (PDF/Word/foto) kalau ada. */
    val guideline: List<Attachment> = emptyList(),
    /** Pakai format dari pedoman kalau AI nemu. */
    val useGuidelineFormat: Boolean = true,
    /** Tema PPT (nama [DeckTheme]); kosong = dipilihin AI sesuai topik. */
    val deckTheme: String = "",
    /** Slide agenda/daftar isi setelah judul. */
    val pptAgenda: Boolean = true,
    /** Tiap bab dicek ulang & diperbaiki AI (lebih bagus, lebih lama). */
    val review: Boolean = true,
)

data class SectionScore(val heading: String, val score: AiDetect.Score)

data class StudentResult(
    val dir: File,
    val title: String,
    val type: DocType,
    val time: Long,
    val files: List<File>,
    val scores: List<SectionScore>,
    val refCount: Int,
    val notes: List<String>,
)

/** Satu bagian kerangka. */
private data class TSec(
    val heading: String,
    val subs: List<String> = emptyList(),
    val weight: Double = 1.0,
    val flexible: Boolean = false, // AI boleh nentuin subbab
    val data: Boolean = false, // butuh data asli -> pakai placeholder
    val late: Boolean = false, // ditulis paling akhir (abstrak, kata pengantar)
    val cite: Boolean = true,
    val pageBreak: Boolean = true,
    val centered: Boolean = true,
)

/**
 * Mesin penulis tugas kuliah:
 * kerangka -> cari sumber asli -> tulis per bagian (sitasi cuma dari sumber asli) -> perkiraan "mirip AI" -> Word/PDF/PPT.
 */
class StudentWriter(private val context: Context, private val prefs: Prefs) {

    private val ai = CloudAi(prefs)

    fun run(req: StudentRequest, onStatus: (String) -> Unit, onProgress: (Float) -> Unit): StudentResult {
        if (!prefs.hasCloudKey) throw IllegalStateException("Mode Mahasiswa butuh AI online. Isi API key dulu di Setelan, ya.")
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "student/$stamp").apply { mkdirs() }
        val notes = mutableListOf<String>()

        // 1. Kerangka
        onStatus("Baca topik & nyusun kerangka…"); onProgress(0.03f)
        val tpl = template(req.type, req.english)
        val outline = outline(req, tpl)
        val title = outline.optString("title").ifBlank { req.topic }.trim()
        var format = req.format
        if (req.useGuidelineFormat && req.guideline.isNotEmpty()) {
            outline.optJSONObject("format")?.let { f ->
                format = format.copy(
                    font = f.optString("font").ifBlank { format.font },
                    sizePt = f.optInt("size", format.sizePt).takeIf { it in 9..16 } ?: format.sizePt,
                    spacing = f.optDouble("spacing", format.spacing).takeIf { it in 1.0..2.5 } ?: format.spacing,
                    marginLeftCm = f.optDouble("margin_left", format.marginLeftCm).takeIf { it in 1.0..6.0 } ?: format.marginLeftCm,
                    marginTopCm = f.optDouble("margin_top", format.marginTopCm).takeIf { it in 1.0..6.0 } ?: format.marginTopCm,
                    marginRightCm = f.optDouble("margin_right", format.marginRightCm).takeIf { it in 1.0..6.0 } ?: format.marginRightCm,
                    marginBottomCm = f.optDouble("margin_bottom", format.marginBottomCm).takeIf { it in 1.0..6.0 } ?: format.marginBottomCm,
                    citation = f.optString("citation").takeIf { it in Citation.STYLES } ?: format.citation,
                )
                notes += "Format diambil dari pedoman kampus: ${format.font} ${format.sizePt}pt, spasi ${format.spacing}, sitasi ${format.citation}."
            }
        }
        val plan = mergePlan(tpl, outline.optJSONArray("plan"))

        // 2. Sumber asli
        onStatus("Nyari jurnal & buku asli…"); onProgress(0.1f)
        val queries = buildList {
            outline.optJSONArray("queries_en")?.let { a -> for (i in 0 until a.length()) add(a.optString(i)) }
            outline.optJSONArray("queries_id")?.let { a -> for (i in 0 until a.length()) add(a.optString(i)) }
            if (isEmpty()) add(req.topic)
        }
        val refs = runCatching { RefSearch.search(queries, perQuery = 6, max = 14) }.getOrElse {
            notes += "Pencarian sumber gagal (${it.message}). Dokumen ditulis tanpa sitasi, tambahkan sumber sendiri."
            emptyList()
        }
        if (refs.isEmpty() && notes.none { it.startsWith("Pencarian") }) notes += "Gak nemu sumber yang cocok, jadi belum ada sitasi. Tambahkan sumber sendiri, ya."
        onStatus("Dapat ${refs.size} sumber asli, mulai nulis…"); onProgress(0.15f)

        val outlineText = plan.joinToString("\n") { s -> s.heading.replace("\n", " ") + s.subs.joinToString("") { "\n  - $it" } }

        // 3a. PPT saja
        if (req.type == DocType.PPT) {
            val deck = deckFrom(req, title, outlineText, refs, null, onStatus, onProgress, dir, format.citation)
            val file = File(dir, safeName(title) + ".pptx")
            PptxWriter.write(deck.first, file)
            notes += deck.second
            onProgress(1f); onStatus("Selesai!")
            return save(StudentResult(dir, title, req.type, System.currentTimeMillis(), listOf(file), emptyList(), refs.size, notes))
        }

        // 3b. Tulis per bagian
        val written = MutableList(plan.size) { "" }
        val order = plan.indices.sortedBy { if (plan[it].late) 1 else 0 }
        val bodyWords = ((req.pages - 3).coerceAtLeast(2) * 270)
        val totalW = plan.sumOf { it.weight }
        order.forEachIndexed { n, i ->
            val s = plan[i]
            val words = (bodyWords * s.weight / totalW).toInt().coerceIn(120, 2600)
            onStatus("Nulis ${shortLabel(s.heading)}…")
            val context = if (s.late) written.filter { it.isNotBlank() }.joinToString("\n\n").take(6000) else ""
            var count = 0
            val text = ask(
                systemWriter(req, format.citation),
                sectionPrompt(req, title, outlineText, s, words, refs, context),
                deep = true,
            ) { chunk ->
                val c = Regex("\\s+").split(chunk).size
                if (c / 40 != count / 40) onStatus("Nulis ${shortLabel(s.heading)}… ($c kata)")
                count = c
            }
            written[i] = cleanSection(text, s)
            if (req.review && !s.late && s.cite) {
                onStatus("Cek ulang ${shortLabel(s.heading)}…"); onProgress(0.15f + 0.65f * (n + 0.6f) / plan.size)
                runCatching { review(req, title, s, written[i], refs) }
                    .onSuccess { written[i] = it }
                    .onFailure { notes += "${shortLabel(s.heading)} gak sempat dicek ulang (${it.message?.take(80)})." }
            }
            onProgress(0.15f + 0.65f * (n + 1) / plan.size)
        }

        // 4. Sitasi + daftar pustaka
        onStatus("Rapihin sitasi & daftar pustaka…"); onProgress(0.82f)
        val (cited, usedRefs) = Citation.apply(format.citation, written, refs)
        val refLines = Citation.formatAll(format.citation, usedRefs)

        // 5. Perkiraan mirip AI
        onStatus("Ngecek perkiraan tulisan mirip AI…")
        val scores = plan.indices.filter { plan[it].cite || plan[it].late }.map { i ->
            SectionScore(plan[i].heading.replace("\n", " "), AiDetect.score(cited[i]))
        }

        val doc = StudentDoc(
            type = req.type, title = title, cover = req.cover, format = format,
            sections = plan.mapIndexed { i, s ->
                DocSection(s.heading, cited[i], pageBreak = s.pageBreak, centered = s.centered, inToc = true)
            },
            references = refLines,
            withCover = req.type != DocType.JURNAL && req.type != DocType.ESAI,
            withToc = req.type !in setOf(DocType.JURNAL, DocType.ESAI),
        )

        // 6. File
        val files = mutableListOf<File>()
        val base = safeName(title)
        if ("docx" in req.outputs || req.outputs.isEmpty()) {
            onStatus("Bikin file Word…"); onProgress(0.86f)
            files += File(dir, "$base.docx").also { DocxWriter.write(doc, it) }
        }
        if ("pdf" in req.outputs) {
            onStatus("Bikin file PDF…"); onProgress(0.9f)
            files += File(dir, "$base.pdf").also { PdfWriter.write(doc, it) }
        }
        if ("pptx" in req.outputs) {
            val summary = plan.indices.joinToString("\n\n") { "## ${plan[it].heading.replace("\n", " ")}\n" + cited[it].take(1800) }
            val deck = deckFrom(req, title, outlineText, usedRefs, summary, onStatus, onProgress, dir, format.citation)
            files += File(dir, "$base.pptx").also { PptxWriter.write(deck.first, it) }
            notes += deck.second
        }
        if (plan.any { it.data }) notes += "Bagian hasil/data sengaja diisi tanda [ … ]. Isi pakai data penelitian lu sendiri, jangan dikarang."
        notes += "Ini draf. Cek ulang isi & sumbernya, lalu sesuaikan sama gaya tulisan lu sendiri."
        onProgress(1f); onStatus("Selesai!")
        return save(StudentResult(dir, title, req.type, System.currentTimeMillis(), files, scores, usedRefs.size, notes))
    }

    // ---------------------------------------------------------------- AI helpers

    private fun ask(system: String, user: String, deep: Boolean = false, attachments: List<Attachment> = emptyList(), onText: ((String) -> Unit)? = null): String {
        val sb = StringBuilder()
        val r = ai.ask(system, listOf(Msg(fromUser = true, text = user, attachments = attachments)), deep, { c ->
            sb.append(c); onText?.invoke(sb.toString())
        }, Prefs.FEATURE_STUDENT)
        return r.text
    }

    private fun json(text: String): JSONObject {
        val t = text.replace(Regex("```(json)?"), "")
        val a = t.indexOf('{'); val b = t.lastIndexOf('}')
        if (a < 0 || b <= a) throw IllegalStateException("AI gak ngasih kerangka yang valid, coba lagi.")
        return JSONObject(t.substring(a, b + 1))
    }

    private fun lang(req: StudentRequest) = if (req.english) "English" else "Bahasa Indonesia baku (EYD/PUEBI)"

    private fun outline(req: StudentRequest, tpl: List<TSec>): JSONObject {
        val list = tpl.mapIndexed { i, s ->
            "$i. ${s.heading.replace("\n", " ")}" + when {
                s.flexible -> " (subbab: TENTUKAN SENDIRI 3-5 subbab bernomor sesuai topik)"
                s.subs.isNotEmpty() -> " (subbab tetap: ${s.subs.joinToString("; ")})"
                else -> ""
            }
        }.joinToString("\n")
        val guide = if (req.guideline.isNotEmpty())
            "\nTerlampir pedoman penulisan kampus. Baca, lalu isi \"format\" sesuai pedoman (font, size, spacing, margin_left/top/right/bottom dalam cm, citation salah satu APA/IEEE/Harvard/MLA). Kalau pedoman juga mengatur susunan bab, sesuaikan subbab di plan."
        else ""
        val prompt = """
Jenis tugas: ${req.type.label}
Topik: ${req.topic}
Catatan dari mahasiswa: ${req.notes.ifBlank { "-" }}
Bahasa: ${lang(req)}
Susunan bagian (urutan tetap):
$list
$guide

Balas HANYA JSON valid tanpa penjelasan:
{"title":"judul akademik yang spesifik (maks 20 kata)",
 "queries_en":["3-4 kata kunci pencarian jurnal dalam bahasa Inggris, masing-masing 2-5 kata"],
 "queries_id":["2 kata kunci dalam bahasa Indonesia"],
 "plan":[{"i":0,"subs":["1.1 ..."],"notes":"poin isi penting bagian ini, 1-2 kalimat"}],
 "format":null}
Untuk bagian dengan subbab tetap, salin subbab itu. Jangan menambah atau menghapus bagian.
""".trim()
        val sys = "Kamu dosen pembimbing yang teliti. Kamu menyusun kerangka tugas kuliah yang logis, spesifik pada topik, dan sesuai kaidah penulisan ilmiah di Indonesia."
        val txt = ask(sys, prompt, deep = false, attachments = req.guideline)
        return json(txt)
    }

    private fun mergePlan(tpl: List<TSec>, plan: JSONArray?): List<TSec> {
        if (plan == null) return tpl
        val byI = (0 until plan.length()).mapNotNull { plan.optJSONObject(it) }.associateBy { it.optInt("i", -1) }
        return tpl.mapIndexed { i, s ->
            val p = byI[i] ?: return@mapIndexed s
            val subs = p.optJSONArray("subs")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
            val note = p.optString("notes")
            if (note.isNotBlank()) notesFor[s.heading] = note
            s.copy(subs = if (s.flexible && subs.isNotEmpty()) subs.take(6) else if (s.subs.isEmpty()) subs.take(6) else s.subs)
        }
    }

    private val notesFor = mutableMapOf<String, String>()

    private fun systemWriter(req: StudentRequest, style: String) = """
Kamu penulis akademik berpengalaman yang membantu mahasiswa Indonesia menyusun draf ${req.type.label}.
Tulis dalam ${lang(req)} yang alami dan enak dibaca, seperti tulisan mahasiswa yang rajin, bukan seperti mesin:
- Variasikan panjang kalimat (ada yang pendek, ada yang panjang). Jangan semua paragraf dibuka dengan pola yang sama.
- Hindari frasa klise seperti "di era digital ini", "memainkan peran penting", "tidak dapat dipungkiri", "secara keseluruhan", "penting untuk dicatat".
- Utamakan paragraf yang mengalir. Pakai daftar poin hanya kalau memang berupa rincian.
- Pakai contoh konkret yang relevan dengan konteks Indonesia bila cocok.
- JANGAN mengarang data, angka statistik, kutipan langsung, nama peneliti, atau sumber.
- Sitasi: tandai kalimat yang didukung sumber dengan [R1], [R2], dst. HANYA dari daftar sumber yang diberikan dan hanya bila isi kalimat sesuai judul/abstrak sumber itu. Jangan menulis nama penulis atau tahun sendiri; sistem yang mengubah [R#] jadi format $style.
- Format jawaban: markdown. Subbab pakai "### " diikuti nomor dan judul subbab. Jangan menulis ulang judul bagian/BAB-nya. Tabel boleh pakai tabel markdown.
- Langsung tulis isinya tanpa pembuka/penutup basa-basi.
""".trim()

    private fun sectionPrompt(req: StudentRequest, title: String, outline: String, s: TSec, words: Int, refs: List<Ref>, written: String): String {
        val refText = if (refs.isEmpty() || !s.cite) "(tidak ada — jangan pakai sitasi di bagian ini)" else refs.mapIndexed { i, r ->
            "R${i + 1}: ${r.authors.take(3).joinToString(", ")}${if (r.authors.size > 3) " dkk." else ""} (${r.year}). ${r.title}. ${r.venue}." +
                if (r.abstract.isNotBlank()) "\n   Abstrak: ${r.abstract.take(500)}" else ""
        }.joinToString("\n")
        val special = buildString {
            if (s.data) append("\nBagian ini butuh data penelitian asli yang belum ada. Buat struktur lengkapnya, lalu isi angka/hasil dengan placeholder seperti [isi data hasil penelitian], [isi jumlah responden], dan tabel dengan sel [ … ]. Boleh menjelaskan cara membaca/menganalisis data, tapi JANGAN mengarang hasil.")
            if (s.late) append("\nBagian ini merangkum isi dokumen yang sudah ditulis di bawah. Jangan pakai sitasi.")
            val h = s.heading.uppercase()
            if ("KATA PENGANTAR" in h || "PREFACE" in h) append("\nKata pengantar singkat (3-4 paragraf): syukur, tujuan penulisan, terima kasih kepada dosen pengampu${if (req.cover.lecturer.isNotBlank()) " (${req.cover.lecturer})" else ""} dan pihak yang membantu, harapan kritik dan saran. Akhiri dengan baris kota & tahun lalu 'Penulis'. Tanpa subbab.")
            if ("ABSTRAK" in h || "ABSTRACT" in h) append("\nAbstrak 1 paragraf 150-250 kata (latar, tujuan, metode, hasil/pembahasan utama, simpulan) lalu baris 'Kata kunci: ...' 3-5 kata. Tanpa subbab.${if (req.type == DocType.JURNAL && !req.english) " Setelah itu tulis versi bahasa Inggrisnya dengan judul '### Abstract' dan 'Keywords: ...'." else ""}")
            if ("SISTEMATIKA" in s.subs.joinToString().uppercase()) append("\nSubbab Sistematika Penulisan menjelaskan isi tiap bab secara singkat.")
            if ("PENELITIAN TERDAHULU" in s.subs.joinToString().uppercase()) append("\nPenelitian terdahulu disajikan dalam tabel (No | Peneliti & Tahun | Judul | Hasil | Perbedaan) HANYA dari daftar sumber, peneliti ditulis sebagai [R#].")
            if ("JADWAL" in s.subs.joinToString().uppercase()) append("\nJadwal penelitian berupa tabel kegiatan per bulan dengan tanda ✓.")
        }
        val note = notesFor[s.heading].orEmpty()
        return """
Judul: $title
Jenis: ${req.type.label}
Topik & catatan mahasiswa: ${req.topic}${if (req.notes.isNotBlank()) " — ${req.notes}" else ""}

Kerangka seluruh dokumen:
$outline

TULIS SEKARANG bagian: ${s.heading.replace("\n", " ")}
${if (s.subs.isNotEmpty()) "Subbab yang harus ada: ${s.subs.joinToString("; ")}" else ""}
${if (note.isNotBlank()) "Fokus isi: $note" else ""}
Panjang sekitar $words kata.$special

Daftar sumber asli yang boleh disitasi:
$refText
${if (written.isNotBlank()) "\nIsi dokumen yang sudah ditulis:\n$written" else ""}
""".trim()
    }

    /** Baca ulang satu bagian kayak dosen penguji: buang klaim/sitasi yang gak didukung, rapihin alur & bahasa. */
    private fun review(req: StudentRequest, title: String, s: TSec, text: String, refs: List<Ref>): String {
        val refText = if (refs.isEmpty()) "(tidak ada — hapus semua [R#])" else refs.mapIndexed { i, r ->
            "R${i + 1}: ${r.authors.take(2).joinToString(", ")} (${r.year}). ${r.title}." + if (r.abstract.isNotBlank()) " Abstrak: ${r.abstract.take(400)}" else ""
        }.joinToString("\n")
        val prompt = """
Periksa lalu perbaiki draf bagian "${s.heading.replace("\n", " ")}" dari ${req.type.label} berjudul "$title".
Yang dicek:
1. Isi: perbaiki atau hapus klaim yang keliru, terlalu umum, atau tidak didukung. JANGAN menambah angka, data, kutipan, nama tokoh, atau sumber baru.
2. Sitasi: [R#] hanya untuk kalimat yang memang sesuai isi sumber di daftar. Hapus [R#] yang tidak cocok. Jangan membuat nomor di luar daftar.
3. Kelengkapan: ${if (s.subs.isNotEmpty()) "subbab ${s.subs.joinToString("; ")} harus ada dan isinya menjawab judul subbabnya" else "isi menjawab judul bagian"}.
4. Alur & bahasa: logis antarparagraf, tidak mengulang, kalimat efektif, ${lang(req)}, hindari frasa klise.
5. Pertahankan format markdown (### subbab, tabel, placeholder [ … ]) dan panjang kurang lebih sama.
Balas HANYA teks bagian yang sudah diperbaiki, tanpa komentar atau penjelasan.

Daftar sumber:
$refText

Draf:
$text
""".trim()
        val revised = cleanSection(ask("Kamu dosen penguji yang teliti sekaligus editor bahasa akademik.", prompt, deep = true), s)
        val before = Regex("\\s+").split(text).size
        val after = Regex("\\s+").split(revised).size
        // jaga-jaga: kalau hasil revisi kepotong/kebanyakan dibuang, pakai draf awal
        return if (after < before * 0.6 || revised.isBlank()) text else revised
    }

    private fun cleanSection(text: String, s: TSec): String {
        var t = text.trim().replace(Regex("^```(markdown)?\\s*|```$"), "").trim()
        // buang judul bab yang ikut ditulis AI
        val first = t.lineSequence().firstOrNull().orEmpty()
        val f = first.trim().trimStart('#', ' ', '*').trimEnd('*', ' ').uppercase()
        val parts = s.heading.uppercase().split("\n").map { it.trim() }
        if (f.isNotBlank() && (f == parts.joinToString(" ") || f in parts))
            t = t.lines().drop(1).joinToString("\n").trim()
        // baris kedua judul BAB ("PENDAHULUAN") kadang ikut juga
        val f2 = t.lineSequence().firstOrNull().orEmpty().trim().trimStart('#', ' ', '*').trimEnd('*', ' ').uppercase()
        if (f2.isNotBlank() && f2 in parts) t = t.lines().drop(1).joinToString("\n").trim()
        return t.replace(Regex("^# ", RegexOption.MULTILINE), "### ").replace(Regex("^## ", RegexOption.MULTILINE), "### ")
    }

    private fun shortLabel(h: String): String {
        val parts = h.split("\n")
        return if (parts.size > 1 && parts[0].startsWith("BAB")) parts[0] + " (" + parts[1].lowercase().replaceFirstChar { it.uppercase() } + ")"
        else h.lowercase().replaceFirstChar { it.uppercase() }
    }

    // ---------------------------------------------------------------- PPT

    private fun deckFrom(
        req: StudentRequest, title: String, outline: String, refs: List<Ref>, source: String?,
        onStatus: (String) -> Unit, onProgress: (Float) -> Unit, dir: File, style: String,
    ): Pair<Deck, List<String>> {
        val notes = mutableListOf<String>()
        onStatus("Ngerancang slide…")
        val n = req.slides.coerceIn(4, 25)
        val rewindImg = prefs.rewindFor(Prefs.FEATURE_IMAGE)
        val imgBudget = when { !req.pptImages -> 0; rewindImg -> 6; else -> 3 } // termasuk gambar sampul
        val slideImgs = (imgBudget - 1).coerceAtLeast(0)
        val refText = refs.mapIndexed { i, r -> "R${i + 1}: ${r.authors.firstOrNull().orEmpty()} (${r.year}). ${r.title}." + if (r.abstract.isNotBlank()) " Abstrak: ${r.abstract.take(350)}" else "" }.joinToString("\n")
        val themes = DeckTheme.ALL.joinToString("|") { it.name }
        val prompt = """
Rancang presentasi $n slide isi (slide judul, agenda, dan penutup dibuat otomatis, JANGAN dibuat) tentang: $title
Topik/catatan mahasiswa: ${req.topic}${if (req.notes.isNotBlank()) " — ${req.notes}" else ""}
Bahasa: ${lang(req)}
${if (source != null) "Ringkas dari dokumen ini:\n${source.take(12000)}" else "Kerangka:\n$outline"}

Sumber asli (sitasi pakai [R#] di akhir poin/body yang memakai isi sumber; jangan mengarang sumber):
${refText.ifBlank { "(tidak ada — jangan pakai [R#])" }}

Jenis slide ("kind"):
- "section": pembatas bagian besar. "title" maks 4 kata, "subtitle" 1 kalimat pengantar. ${if (n >= 8) "Pakai 2-4 kali untuk membagi presentasi (misal Pendahuluan, Pembahasan, Penutup)." else "Boleh tidak dipakai."}
- "bullets": 3-5 poin di "bullets", tiap poin maks 16 kata.
- "cards": 3-4 konsep/jenis/faktor yang setara. "items": [{"title":"maks 4 kata","body":"1 kalimat maks 18 kata"}].
- "process": 3-5 langkah/tahapan berurutan. "items" seperti cards, body maks 12 kata.
- "comparison": membandingkan 2 hal. "items": 2 item, "body" berisi 3-4 poin singkat dipisah \n.
- "stat": 2-4 angka penting. "items": [{"title":"angka singkat, misal 64%","body":"arti angka maks 10 kata"}], "bullets": ["Sumber: ..."]. HANYA kalau angkanya tertulis di dokumen/abstrak di atas. Jangan mengarang angka.
- "table": data terstruktur. "table": baris pertama header, maks 6 baris x 4 kolom, sel singkat. "bullets": opsional 1 kalimat pengantar.
- "quote": 1 kalimat kunci/pesan utama. "items": [{"title":"kalimatnya","body":"sumber atau kosong"}]. Kutipan tokoh hanya kalau persis ada di sumber.
- "image": slide visual, gambar besar + 2-3 poin singkat di "bullets". Wajib isi "image".

Aturan:
1. Variasikan: minimal 4 jenis berbeda, jangan lebih dari 2 slide "bullets" berturut-turut.
2. Isi padat, akurat, sesuai level mahasiswa, tanpa basa-basi. Judul slide spesifik (bukan "Poin 1").
3. "image": deskripsi ilustrasi dalam bahasa Inggris (subjek konkret, tanpa tulisan/huruf). Isi di ${if (slideImgs > 0) "$slideImgs slide (jenis bullets atau image) yang paling cocok" else "0 slide"}; lainnya "".
4. "notes": catatan pembicara 3-4 kalimat dengan bahasa lisan yang natural, menjelaskan isi slide.
5. Slide terakhir: kesimpulan/ringkasan.
6. "theme": pilih yang paling cocok dengan topik: $themes.
7. "cover_image": deskripsi ilustrasi sampul dalam bahasa Inggris (tanpa tulisan).

Balas HANYA JSON valid:
{"subtitle":"...","theme":"...","cover_image":"...","slides":[{"kind":"...","title":"...","subtitle":"","bullets":[],"items":[],"table":null,"image":"","notes":"..."}]}
""".trim()
        val sys = "Kamu desainer presentasi akademik yang rapi, modern, dan paham isi materi. Kamu menyusun alur cerita slide yang jelas."
        val o = runCatching { json(ask(sys, prompt, deep = true)) }.getOrElse {
            onStatus("Ngerancang ulang slide…")
            json(ask(sys, prompt + "\n\nPENTING: balas JSON valid saja, tanpa teks lain.", deep = false))
        }
        onProgress(if (source == null) 0.55f else 0.93f)
        val arr = o.optJSONArray("slides") ?: JSONArray()
        val corpus = (source.orEmpty() + "\n" + refs.joinToString("\n") { it.title + " " + it.abstract }).lowercase()

        val (raws, used) = DeckPlan.parse(arr, corpus, style, refs, notes)
        if (raws.isEmpty()) throw IllegalStateException("AI gak ngasih rancangan slide yang valid, coba lagi.")

        // 3. gambar: sampul dulu, lalu slide yang minta gambar
        val th = req.deckTheme.takeIf { it.isNotBlank() }?.let { DeckTheme.byName(it) } ?: DeckTheme.byName(o.optString("theme"))
        val palette = when (th.name) {
            "Biru Laut" -> "blue and teal"; "Hijau Alam" -> "green and lime"; "Jingga Hangat" -> "warm orange and amber"
            "Merah Marun" -> "maroon and gold"; "Monokrom" -> "black, white and soft grey"; else -> "soft purple and cyan"
        }
        val look = "clean modern flat illustration, minimal, soft lighting, $palette palette, no text, no letters, no watermark"
        val wanted = raws.indices.filter { raws[it].image.isNotBlank() && raws[it].kind in setOf("bullets", "image") }.take(slideImgs)
        val jobs = imgBudget.coerceAtMost(wanted.size + 1)
        var done = 0
        fun drawImg(desc: String, w: Int, h: Int, name: String, label: String): String? = runCatching {
            onStatus("Bikin gambar $label…")
            ImageTools.draw("$desc, $look", w, h, File(dir, name), { st -> onStatus("Gambar $label: $st") }).absolutePath
        }.getOrElse { notes += "Gambar $label gagal dibuat: ${it.message}"; null }.also {
            done++; onProgress((if (source == null) 0.55f else 0.93f) + (if (source == null) 0.4f else 0.05f) * done / jobs.coerceAtLeast(1))
        }
        val cover = if (imgBudget > 0) drawImg(o.optString("cover_image").ifBlank { title }, 768, 1024, "cover.jpg", "sampul") else null
        val imgs = wanted.associateWith { i -> drawImg(raws[i].image, 1024, 1024, "img_$i.jpg", "slide ${i + 1}") }
        raws.forEachIndexed { i, r -> if (r.kind == "image" && imgs[i] == null) r.kind = "bullets" }

        // 4. jadi slide
        val clean = Regex("\\s*\\[R[\\d,;\\sR]*]")
        val slides = raws.mapIndexed { i, r ->
            Slide(r.title, r.bullets, r.table, imgs[i], r.notes.replace(clean, ""), r.kind, r.items, r.subtitle)
        }.toMutableList()
        if (used.isNotEmpty()) {
            Citation.formatAll(style, used).chunked(6).forEachIndexed { i, part ->
                slides += Slide(if (i == 0) "Daftar Pustaka" else "Daftar Pustaka (lanjutan)", part, kind = "references",
                    notes = "Sebutkan bahwa semua sumber di presentasi ini bisa dicek di daftar pustaka.")
            }
        }
        onProgress(0.97f)
        val sub = o.optString("subtitle").ifBlank {
            listOf(req.cover.subject, req.cover.authors.joinToString(", ")).filter { it.isNotBlank() }.joinToString("\n")
        }
        val subtitle = listOf(sub, req.cover.authors.joinToString(", ").takeIf { it.isNotBlank() && it !in sub }, req.cover.institution.takeIf { it.isNotBlank() })
            .filterNotNull().filter { it.isNotBlank() }.joinToString("\n")
        return Deck(title, subtitle, slides, th, req.pptAgenda, cover) to notes
    }

    // ---------------------------------------------------------------- simpan & riwayat

    private fun save(r: StudentResult): StudentResult {
        val o = JSONObject()
            .put("title", r.title).put("type", r.type.name).put("time", r.time).put("refs", r.refCount)
            .put("files", JSONArray(r.files.map { it.name }))
            .put("notes", JSONArray(r.notes))
            .put("scores", JSONArray(r.scores.map {
                JSONObject().put("h", it.heading).put("p", it.score.percent).put("l", it.score.label).put("r", JSONArray(it.score.reasons))
            }))
        File(r.dir, "result.json").writeText(o.toString())
        return r
    }

    companion object {
        fun safeName(t: String) = t.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(60).ifBlank { "Dokumen" }

        fun history(context: Context): List<StudentResult> {
            val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "student")
            return root.listFiles().orEmpty().filter { File(it, "result.json").exists() }.mapNotNull { d ->
                runCatching {
                    val o = JSONObject(File(d, "result.json").readText())
                    val files = o.getJSONArray("files").let { a -> (0 until a.length()).map { File(d, a.getString(it)) } }.filter { it.exists() }
                    val sc = o.optJSONArray("scores") ?: JSONArray()
                    StudentResult(
                        d, o.getString("title"), DocType.valueOf(o.getString("type")), o.getLong("time"), files,
                        (0 until sc.length()).map { i ->
                            val s = sc.getJSONObject(i)
                            val rs = s.optJSONArray("r") ?: JSONArray()
                            SectionScore(s.getString("h"), AiDetect.Score(s.getInt("p"), s.getString("l"), (0 until rs.length()).map { rs.getString(it) }))
                        },
                        o.optInt("refs"),
                        o.optJSONArray("notes")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                    )
                }.getOrNull()
            }.sortedByDescending { it.time }
        }

        fun delete(r: StudentResult) { r.dir.deleteRecursively() }
    }

    // ---------------------------------------------------------------- kerangka per jenis

    private fun template(t: DocType, en: Boolean): List<TSec> {
        fun h(id: String, e: String) = if (en) e else id
        val kp = TSec(h("KATA PENGANTAR", "PREFACE"), late = true, cite = false, weight = 0.5)
        return when (t) {
            DocType.MAKALAH -> listOf(
                kp,
                TSec(h("BAB I\nPENDAHULUAN", "CHAPTER I\nINTRODUCTION"),
                    listOf(h("1.1 Latar Belakang", "1.1 Background"), h("1.2 Rumusan Masalah", "1.2 Problem Formulation"), h("1.3 Tujuan Penulisan", "1.3 Objectives"), h("1.4 Manfaat Penulisan", "1.4 Benefits")), 1.3),
                TSec(h("BAB II\nPEMBAHASAN", "CHAPTER II\nDISCUSSION"), flexible = true, weight = 3.0),
                TSec(h("BAB III\nPENUTUP", "CHAPTER III\nCLOSING"), listOf(h("3.1 Kesimpulan", "3.1 Conclusion"), h("3.2 Saran", "3.2 Suggestions")), 0.7, cite = false),
            )
            DocType.SKRIPSI -> listOf(
                TSec(h("ABSTRAK", "ABSTRACT"), late = true, cite = false, weight = 0.4),
                kp,
                TSec(h("BAB I\nPENDAHULUAN", "CHAPTER I\nINTRODUCTION"),
                    listOf("1.1 Latar Belakang", "1.2 Rumusan Masalah", "1.3 Tujuan Penelitian", "1.4 Manfaat Penelitian", "1.5 Batasan Masalah", "1.6 Sistematika Penulisan"), 1.6),
                TSec(h("BAB II\nTINJAUAN PUSTAKA", "CHAPTER II\nLITERATURE REVIEW"),
                    listOf("2.1 Landasan Teori", "2.2 Penelitian Terdahulu", "2.3 Kerangka Pemikiran", "2.4 Hipotesis"), 2.4),
                TSec(h("BAB III\nMETODE PENELITIAN", "CHAPTER III\nRESEARCH METHOD"),
                    listOf("3.1 Jenis dan Pendekatan Penelitian", "3.2 Lokasi dan Waktu Penelitian", "3.3 Populasi dan Sampel", "3.4 Variabel dan Definisi Operasional", "3.5 Teknik Pengumpulan Data", "3.6 Teknik Analisis Data"), 1.6),
                TSec(h("BAB IV\nHASIL DAN PEMBAHASAN", "CHAPTER IV\nRESULTS AND DISCUSSION"),
                    listOf("4.1 Gambaran Umum Objek Penelitian", "4.2 Hasil Penelitian", "4.3 Pembahasan"), 1.6, data = true),
                TSec(h("BAB V\nPENUTUP", "CHAPTER V\nCLOSING"), listOf("5.1 Kesimpulan", "5.2 Saran"), 0.6, data = true, cite = false),
            )
            DocType.PROPOSAL -> listOf(
                TSec(h("BAB I\nPENDAHULUAN", "CHAPTER I\nINTRODUCTION"),
                    listOf("1.1 Latar Belakang", "1.2 Rumusan Masalah", "1.3 Tujuan Penelitian", "1.4 Manfaat Penelitian", "1.5 Batasan Masalah"), 1.6),
                TSec(h("BAB II\nTINJAUAN PUSTAKA", "CHAPTER II\nLITERATURE REVIEW"),
                    listOf("2.1 Landasan Teori", "2.2 Penelitian Terdahulu", "2.3 Kerangka Pemikiran", "2.4 Hipotesis"), 2.2),
                TSec(h("BAB III\nMETODE PENELITIAN", "CHAPTER III\nRESEARCH METHOD"),
                    listOf("3.1 Jenis dan Pendekatan Penelitian", "3.2 Lokasi dan Waktu Penelitian", "3.3 Populasi dan Sampel", "3.4 Teknik Pengumpulan Data", "3.5 Teknik Analisis Data", "3.6 Jadwal Penelitian"), 1.6),
            )
            DocType.JURNAL -> listOf(
                TSec(h("Abstrak", "Abstract"), late = true, cite = false, weight = 0.5, pageBreak = false, centered = false),
                TSec(h("1. Pendahuluan", "1. Introduction"), weight = 1.4, pageBreak = false, centered = false),
                TSec(h("2. Tinjauan Pustaka", "2. Literature Review"), flexible = true, weight = 1.4, pageBreak = false, centered = false),
                TSec(h("3. Metode Penelitian", "3. Method"), weight = 0.9, pageBreak = false, centered = false),
                TSec(h("4. Hasil dan Pembahasan", "4. Results and Discussion"), weight = 1.6, data = true, pageBreak = false, centered = false),
                TSec(h("5. Kesimpulan", "5. Conclusion"), weight = 0.5, cite = false, pageBreak = false, centered = false),
            )
            DocType.LAPORAN -> listOf(
                TSec(h("BAB I\nPENDAHULUAN", "CHAPTER I\nINTRODUCTION"), listOf("1.1 Latar Belakang", "1.2 Tujuan Praktikum"), 0.9),
                TSec(h("BAB II\nDASAR TEORI", "CHAPTER II\nTHEORY"), flexible = true, weight = 1.8),
                TSec(h("BAB III\nMETODOLOGI", "CHAPTER III\nMETHODOLOGY"), listOf("3.1 Waktu dan Tempat", "3.2 Alat dan Bahan", "3.3 Prosedur Kerja"), 1.0, cite = false),
                TSec(h("BAB IV\nHASIL DAN PEMBAHASAN", "CHAPTER IV\nRESULTS AND DISCUSSION"), listOf("4.1 Hasil Pengamatan", "4.2 Pembahasan"), 1.5, data = true),
                TSec(h("BAB V\nPENUTUP", "CHAPTER V\nCLOSING"), listOf("5.1 Kesimpulan", "5.2 Saran"), 0.5, cite = false),
            )
            DocType.ESAI -> listOf(
                TSec(h("Pendahuluan", "Introduction"), weight = 1.0, pageBreak = false, centered = false),
                TSec(h("Pembahasan", "Discussion"), flexible = true, weight = 3.0, pageBreak = false, centered = false),
                TSec(h("Penutup", "Conclusion"), weight = 0.8, cite = false, pageBreak = false, centered = false),
            )
            DocType.PPT -> listOf(
                TSec(h("Pendahuluan", "Introduction"), flexible = true),
                TSec(h("Pembahasan", "Discussion"), flexible = true),
                TSec(h("Penutup", "Closing"), flexible = true),
            )
        }
    }
}

/** Satu slide hasil rancangan AI (sebelum dikasih gambar). */
internal data class PlannedSlide(
    var kind: String, val title: String, val subtitle: String, var bullets: List<String>, var items: List<SlideItem>,
    val table: List<List<String>>?, val image: String, val notes: String,
)

/** Baca & rapihin rancangan slide dari AI: jenis slide dicek, angka dicek ke sumber, [R#] jadi sitasi. */
internal object DeckPlan {
    fun parse(arr: JSONArray, corpus: String, style: String, refs: List<Ref>, notes: MutableList<String>): Pair<List<PlannedSlide>, List<Ref>> {
        fun strings(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotBlank() && it != "null" }
        fun itemsOf(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
            when (val v = a.opt(i)) {
                is JSONObject -> SlideItem(v.optString("title").trim(), v.optString("body").trim().replace("\\n", "\n"))
                is String -> SlideItem(v.trim())
                else -> null
            }
        }.filter { it.title.isNotBlank() || it.body.isNotBlank() }

        // 1. baca & rapihin rancangan
        val kinds = setOf("section", "bullets", "cards", "process", "comparison", "stat", "table", "quote", "image")
        val raws = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { j ->
            val table = j.optJSONArray("table")?.let { t ->
                (0 until t.length()).mapNotNull { r -> t.optJSONArray(r)?.let { row -> (0 until row.length()).map { row.optString(it).trim() } } }
            }?.takeIf { it.size >= 2 }
            val r = PlannedSlide(j.optString("kind").lowercase().trim().takeIf { it in kinds } ?: "bullets", j.optString("title").trim(), j.optString("subtitle").trim(),
                strings(j.optJSONArray("bullets")), itemsOf(j.optJSONArray("items")), table, j.optString("image").trim(), j.optString("notes").trim())
            when (r.kind) {
                "stat" -> {
                    // angka harus ada di dokumen/sumber, kalau gak ada dibuang (biar gak ngarang data)
                    r.items = r.items.filter { it -> Regex("\\d+(?:[.,]\\d+)?").find(it.title)?.value?.let { num -> num in corpus } == true }
                    if (r.items.size < 2) { notes += "Slide angka \"${r.title}\" dibuang karena angkanya gak ketemu di sumber."; return@mapNotNull null }
                }
                "cards", "process" -> if (r.items.size < 2) { r.bullets = r.bullets.ifEmpty { r.items.map { listOf(it.title, it.body).filter { s -> s.isNotBlank() }.joinToString(": ") } }; r.kind = "bullets" }
                "comparison" -> if (r.items.size < 2) { r.bullets = r.bullets.ifEmpty { r.items.map { it.title + ": " + it.body } }; r.kind = "bullets" }
                "table" -> if (table == null) r.kind = "bullets"
                "quote" -> if (r.items.isEmpty() && r.bullets.isEmpty()) r.kind = "bullets"
            }
            if (r.kind in setOf("bullets", "image") && r.bullets.isEmpty()) r.bullets = r.items.map { listOf(it.title, it.body).filter { x -> x.isNotBlank() }.joinToString(": ") }
        if (r.kind == "bullets" && r.bullets.isEmpty()) return@mapNotNull null
            r
        }

        // 2. sitasi [R#] di semua teks slide
        val pieces = mutableListOf<String>()
        raws.forEach { r -> pieces += r.bullets; r.items.forEach { pieces += it.title; pieces += it.body } }
        val (cited, used) = Citation.apply(style, pieces, refs)
        var k = 0
        raws.forEach { r ->
            r.bullets = r.bullets.map { cited[k++] }
            r.items = r.items.map { SlideItem(cited[k++], cited[k++]) }
        }
        return raws to used
    }
}
