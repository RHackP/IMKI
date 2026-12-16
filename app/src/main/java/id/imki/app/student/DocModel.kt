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

/** Isi kotak di slide kartu / proses / angka / perbandingan. */
data class SlideItem(val title: String, val body: String = "")

/**
 * Satu slide presentasi. [kind]:
 * bullets, cards, process, comparison, stat, quote, table, image, section, references.
 */
data class Slide(
    val title: String,
    val bullets: List<String> = emptyList(),
    val table: List<List<String>>? = null,
    val imagePath: String? = null,
    val notes: String = "",
    val kind: String = "bullets",
    val items: List<SlideItem> = emptyList(),
    val subtitle: String = "",
)

/** Palet warna presentasi. */
data class DeckTheme(
    val name: String,
    val accent: String, val accent2: String, val dark: String, val gray: String,
    val tint: String, val bg: String = "FFFFFF", val darkBg: String = "1F1B3A",
    val titleFont: String = "Calibri Light", val bodyFont: String = "Calibri",
) {
    companion object {
        val ALL = listOf(
            DeckTheme("Ungu", "7B5CFF", "2FB8E6", "1F1B3A", "6B6880", "F3F1FF"),
            DeckTheme("Biru Laut", "1E6FD9", "14B8A6", "0F2340", "5B6B80", "EEF5FF", darkBg = "0F2340"),
            DeckTheme("Hijau Alam", "2E9E5B", "A3C93A", "153A26", "5E7266", "EEF8F1", darkBg = "153A26"),
            DeckTheme("Jingga Hangat", "E8762C", "F2B33D", "3A2216", "7A6559", "FFF4EC", darkBg = "3A2216"),
            DeckTheme("Merah Marun", "B3263E", "E0A43A", "3A1119", "7A5F63", "FBEFF1", darkBg = "3A1119"),
            DeckTheme("Monokrom", "222222", "8A8A8A", "111111", "666666", "F2F2F2", darkBg = "111111"),
        )
        fun byName(n: String) = ALL.firstOrNull { it.name == n } ?: ALL[0]
    }
}

data class Deck(
    val title: String,
    val subtitle: String,
    val slides: List<Slide>,
    val theme: DeckTheme = DeckTheme.ALL[0],
    /** Slide daftar isi otomatis setelah judul. */
    val agenda: Boolean = true,
    /** Gambar sampul (opsional). */
    val coverImage: String? = null,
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
