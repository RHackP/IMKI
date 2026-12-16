package id.imki.app.student

/** Jenis tugas kuliah, masing-masing punya kerangka sendiri. */
enum class DocType(val label: String, val coverLabel: String) {
    MAKALAH("Makalah", "MAKALAH"),
    SKRIPSI("Skripsi", "SKRIPSI"),
    JURNAL("Jurnal", "ARTIKEL JURNAL"),
    PROPOSAL("Proposal Penelitian", "PROPOSAL PENELITIAN"),
    LAPORAN("Laporan Praktikum", "LAPORAN PRAKTIKUM"),
    ESAI("Esai", "ESAI"),
    PPT("Presentasi (PPT)", "PRESENTASI"),
}

data class DocFormat(
    val font: String = "Times New Roman",
    val sizePt: Int = 12,
    val spacing: Double = 1.5,
    val marginLeftCm: Double = 4.0,
    val marginTopCm: Double = 3.0,
    val marginRightCm: Double = 3.0,
    val marginBottomCm: Double = 3.0,
    /** APA, IEEE, Harvard, MLA */
    val citation: String = "APA",
)

data class CoverInfo(
    val subject: String = "",
    val lecturer: String = "",
    /** Satu baris per anggota, misal "Casa (2101234567)". */
    val authors: List<String> = emptyList(),
    val institution: String = "",
    val faculty: String = "",
    val city: String = "",
    val year: String = "",
)

/** Satu bagian/BAB. [markdown] boleh berisi ### subjudul, paragraf, daftar, tabel. */
data class DocSection(
    val heading: String,
    val markdown: String,
    /** Mulai di halaman baru (tiap BAB). */
    val pageBreak: Boolean = true,
    /** Judul di tengah (gaya BAB). */
    val centered: Boolean = true,
    /** Masuk daftar isi. */
    val inToc: Boolean = true,
)

data class StudentDoc(
    val type: DocType,
    val title: String,
    val cover: CoverInfo,
    val format: DocFormat,
    val sections: List<DocSection>,
    /** Daftar pustaka yang sudah diformat. */
    val references: List<String>,
    val withCover: Boolean = true,
    val withToc: Boolean = true,
)

/** Satu slide presentasi. */
data class Slide(
    val title: String,
    val bullets: List<String> = emptyList(),
    val table: List<List<String>>? = null,
    val imagePath: String? = null,
    val notes: String = "",
)

data class Deck(
    val title: String,
    val subtitle: String,
    val slides: List<Slide>,
)

/** Bagian kecil teks berformat (tebal/miring). */
data class Run(val text: String, val bold: Boolean = false, val italic: Boolean = false)

object Inline {
    private val re = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|\\*([^*\\s][^*]*?)\\*|_([^_\\s][^_]*?)_")

    fun runs(text: String): List<Run> {
        val out = mutableListOf<Run>()
        var last = 0
        for (m in re.findAll(text)) {
            if (m.range.first > last) out += Run(text.substring(last, m.range.first))
            when {
                m.groups[1] != null -> out += Run(m.groupValues[1], bold = true)
                m.groups[2] != null -> out += Run(m.groupValues[2], bold = true)
                m.groups[3] != null -> out += Run(m.groupValues[3], italic = true)
                m.groups[4] != null -> out += Run(m.groupValues[4], italic = true)
            }
            last = m.range.last + 1
        }
        if (last < text.length) out += Run(text.substring(last))
        return out.map { it.copy(text = it.text.replace("`", "")) }
    }

    fun plain(text: String) = runs(text).joinToString("") { it.text }
}
