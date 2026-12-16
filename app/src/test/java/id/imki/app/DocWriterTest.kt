package id.imki.app

import id.imki.app.student.*
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DocWriterTest {
    private val outDir = File("build/sample-docs").apply { mkdirs() }

    @Test fun docx() {
        val md = """
Latar belakang ini membahas **pentingnya** literasi digital & dampaknya <di> masyarakat (Putri, 2023).

### 1.1 Rumusan Masalah
- Bagaimana tingkat *literasi digital* mahasiswa?
- Apa faktor yang memengaruhinya?

| No | Faktor | Pengaruh |
|---|---|---|
| 1 | Akses internet | Tinggi |
| 2 | Pendidikan | Sedang |
""".trim()
        val d = StudentDoc(
            DocType.MAKALAH, "Literasi Digital pada Mahasiswa",
            CoverInfo("Bahasa Indonesia", "Dr. Budi", listOf("Casa (2101)", "Rina (2102)"), "Universitas Contoh", "Fakultas Teknik", "Jakarta", "2026"),
            DocFormat(),
            listOf(
                DocSection("KATA PENGANTAR", "Puji syukur kami panjatkan.", inToc = true),
                DocSection("BAB I\nPENDAHULUAN", md),
                DocSection("BAB II\nPEMBAHASAN", "Isi pembahasan.\n\n### 2.1 Definisi\nTeks."),
            ),
            listOf("Putri, A. (2023). *Literasi digital*. Jurnal Contoh, 1(2), 3-4."),
        )
        val f = File(outDir, "makalah.docx"); DocxWriter.write(d, f)
        assertTrue(f.length() > 1000)
    }

    @Test fun pptx() {
        val deck = Deck("Literasi Digital", "Kelompok 1", listOf(
            Slide("Latar Belakang", listOf("Poin **satu**", "Poin dua & tiga")),
            Slide("Data", table = listOf(listOf("Faktor", "Nilai"), listOf("Akses", "80%"))),
        ))
        val f = File(outDir, "deck.pptx"); PptxWriter.write(deck, f)
        assertTrue(f.length() > 1000)
    }

    /** PNG gradien sederhana (tanpa java.awt, karena tes jalan di atas android.jar). */
    private fun sampleImage(name: String, w: Int, h: Int, a: Int, b: Int): File {
        val raw = java.io.ByteArrayOutputStream()
        for (y in 0 until h) {
            raw.write(0)
            for (x in 0 until w) {
                val t = (x + y).toDouble() / (w + h)
                val dx = x - w / 2.0; val dy = y - h / 2.0
                val inCircle = dx * dx + dy * dy < (minOf(w, h) / 5.0).let { it * it }
                for (sh in intArrayOf(16, 8, 0)) raw.write(if (inCircle) 255 else (((a shr sh) and 255) * (1 - t) + ((b shr sh) and 255) * t).toInt())
            }
        }
        val out = java.io.ByteArrayOutputStream()
        fun chunk(type: String, data: ByteArray) {
            val d = java.io.DataOutputStream(out); d.writeInt(data.size)
            val crc = java.util.zip.CRC32(); val tb = type.toByteArray()
            d.write(tb); d.write(data); crc.update(tb); crc.update(data); d.writeInt(crc.value.toInt())
        }
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
        val ihdr = java.nio.ByteBuffer.allocate(13).putInt(w).putInt(h).put(8).put(2).put(0).put(0).put(0).array()
        chunk("IHDR", ihdr)
        val z = java.io.ByteArrayOutputStream(); java.util.zip.DeflaterOutputStream(z).use { it.write(raw.toByteArray()) }
        chunk("IDAT", z.toByteArray()); chunk("IEND", ByteArray(0))
        return File(outDir, name).also { it.writeBytes(out.toByteArray()) }
    }

    @Test fun pptxAllLayouts() {
        val wide = sampleImage("wide.png", 640, 360, 0x4F46E5, 0x06B6D4).path
        val tall = sampleImage("tall.png", 360, 640, 0x16A34A, 0xFACC15).path
        val slides = listOf(
            Slide("Pendahuluan", kind = "section", subtitle = "Mengapa literasi digital penting"),
            Slide("Latar Belakang", listOf(
                "Pengguna internet Indonesia terus bertambah setiap tahun, tetapi kemampuan memilah informasi belum merata [1].",
                "Mahasiswa menjadi kelompok paling aktif di media sosial dan paling sering terpapar hoaks.",
                "Kampus belum punya kurikulum literasi digital yang **terstruktur**.",
                "Dampaknya terlihat pada kualitas tugas dan rujukan yang dipakai mahasiswa.",
            ), imagePath = wide, notes = "Jelaskan konteks: pertumbuhan pengguna internet dan kesenjangan kemampuan."),
            Slide("Tujuan Penelitian", listOf("Mengukur tingkat literasi digital mahasiswa.", "Menemukan faktor yang paling berpengaruh.", "Menyusun rekomendasi program kampus.")),
            Slide("Empat Pilar Literasi Digital", kind = "cards", items = listOf(
                SlideItem("Digital Skills", "Kemampuan memakai perangkat, aplikasi, dan mesin pencari dengan efektif."),
                SlideItem("Digital Ethics", "Menghargai privasi, hak cipta, dan etika berkomunikasi daring."),
                SlideItem("Digital Safety", "Melindungi data pribadi dan mengenali penipuan daring."),
                SlideItem("Digital Culture", "Memakai ruang digital untuk memperkuat nilai kebangsaan."),
            )),
            Slide("Metode", kind = "section"),
            Slide("Alur Penelitian", kind = "process", items = listOf(
                SlideItem("Studi Pustaka", "Mengumpulkan teori dan penelitian terdahulu."),
                SlideItem("Survei", "Kuesioner ke 120 mahasiswa dari 4 fakultas."),
                SlideItem("Analisis", "Statistik deskriptif dan regresi sederhana."),
                SlideItem("Kesimpulan", "Merumuskan temuan dan saran."),
            )),
            Slide("Daring vs Luring", kind = "comparison", items = listOf(
                SlideItem("Pembelajaran Daring", "Fleksibel waktu dan tempat\nAkses materi lebih luas\nButuh disiplin tinggi"),
                SlideItem("Pembelajaran Luring", "Interaksi langsung dengan dosen\nDiskusi lebih hidup\nTerikat jadwal dan lokasi"),
            )),
            Slide("Hasil Survei", kind = "stat", items = listOf(
                SlideItem("78%", "mahasiswa memeriksa sumber sebelum membagikan berita"),
                SlideItem("41%", "pernah membagikan hoaks tanpa sadar"),
                SlideItem("3,2 jam", "rata-rata waktu media sosial per hari"),
            ), bullets = listOf("Sumber: survei kelompok, n = 120 (data contoh untuk uji tampilan).")),
            Slide("Rekap Faktor", kind = "table", table = listOf(
                listOf("No", "Faktor", "Pengaruh", "Keterangan"),
                listOf("1", "Akses internet", "Tinggi", "Kuota dan sinyal stabil"),
                listOf("2", "Pendidikan orang tua", "Sedang", "Kebiasaan membaca di rumah"),
                listOf("3", "Pelatihan kampus", "Tinggi", "Workshop literasi informasi"),
                listOf("4", "Lingkungan pertemanan", "Rendah", "Pengaruh tidak signifikan"),
            )),
            Slide("Ilustrasi Kampus Digital", kind = "image", bullets = listOf("Ruang belajar terhubung internet.", "Perpustakaan digital 24 jam."), imagePath = tall),
            Slide("Kutipan", kind = "quote", items = listOf(SlideItem("Literasi digital bukan soal bisa memakai gawai, tetapi soal bisa berpikir kritis di dalamnya.", "Contoh Tokoh, 2024"))),
            Slide("Kesimpulan", listOf("Literasi digital mahasiswa tergolong sedang.", "Pelatihan kampus adalah faktor terkuat.", "Perlu mata kuliah literasi digital wajib.", "Perpustakaan bisa jadi pusat pelatihan.", "Evaluasi berkala tiap semester.")),
            Slide("Daftar Pustaka", kind = "references", bullets = listOf(
                "Putri, A. (2023). Literasi digital mahasiswa. *Jurnal Contoh*, 1(2), 3-4.",
                "Santoso, B. (2022). Hoaks di media sosial. *Jurnal Komunikasi*, 5(1), 10-20.",
            )),
        )
        DeckTheme.ALL.forEachIndexed { i, th ->
            val f = File(outDir, "deck-all-$i.pptx")
            PptxWriter.write(Deck("Literasi Digital pada Mahasiswa di Era Media Sosial", "Kelompok 1 · Bahasa Indonesia", slides, th), f)
            assertTrue(f.length() > 5000)
        }
    }
}
