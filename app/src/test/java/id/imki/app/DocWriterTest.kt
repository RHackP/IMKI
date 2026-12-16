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
}
