package id.imki.app

import id.imki.app.student.*
import org.junit.Assert.*
import org.junit.Test

class StudentTest {
    private val refs = listOf(
        Ref(listOf("Budi Santoso", "Ani Wijaya"), 2021, "Literasi digital mahasiswa", "Jurnal Pendidikan", "5", "2", "10-20", "10.1234/abc"),
        Ref(listOf("John A. Smith", "Mary Lee", "Tom Ray"), 2019, "Digital literacy in higher education", "Computers & Education", "120", "", "1-15", "10.1016/x"),
    )

    @Test fun apaCitation() {
        val (t, used) = Citation.apply("APA", listOf("Kalimat satu [R2]. Kalimat dua [R1][R2]. Palsu [R9]."), refs)
        assertEquals("Kalimat satu (Smith et al., 2019). Kalimat dua (Santoso & Wijaya, 2021; Smith et al., 2019). Palsu.", t[0])
        assertEquals(2, used.size)
        assertEquals("Santoso, B., & Wijaya, A. (2021). Literasi digital mahasiswa. *Jurnal Pendidikan*, *5*(2), 10-20. https://doi.org/10.1234/abc",
            Citation.format("APA", used[0]))
    }

    @Test fun ieeeCitation() {
        val (t, used) = Citation.apply("IEEE", listOf("A [R2]. B [R1] [R2]."), refs)
        assertEquals("A [1]. B [2, 1].", t[0])
        assertTrue(Citation.format("IEEE", used[0], 1).startsWith("[1] J. A. Smith, M. Lee, and T. Ray, \"Digital literacy"))
    }

    @Test fun commaCitation() {
        val (t, used) = Citation.apply("IEEE", listOf("A [R1, R2]. B [R2; R9]. C [R7]."), refs)
        assertEquals("A [1, 2]. B [2]. C.", t[0])
        assertEquals(2, used.size)
    }

    @Test fun openAlexParse() {
        val json = """{"results":[{"title":"Hello <i>World</i> study","publication_year":2022,
          "authorships":[{"author":{"display_name":"Rina Putri"}}],
          "primary_location":{"source":{"display_name":"Jurnal X"}},
          "biblio":{"volume":"3","issue":"1","first_page":"5","last_page":"9"},
          "doi":"https://doi.org/10.1/abc","abstract_inverted_index":{"Ini":[0],"abstrak":[1]},"type":"article"}]}"""
        val r = RefSearch.parseOpenAlex(json).single()
        assertEquals("Hello World study", r.title); assertEquals("5-9", r.pages); assertEquals("10.1/abc", r.doi); assertEquals("Ini abstrak", r.abstract)
    }

    @Test fun aiScore() {
        val robotic = List(8) { "Di era digital ini teknologi memainkan peran penting dalam kehidupan masyarakat modern saat ini." }.joinToString(" ")
        val human = "Saya kaget. Waktu survei di kampus tahun 2023, hampir 40 dari 120 mahasiswa mengaku belum pernah mengecek sumber berita yang mereka bagikan. Kenapa? Sebagian bilang tidak sempat, yang lain malah tidak tahu caranya. Di kelas Bu Rina, misalnya, tugas pertama justru melacak asal satu foto viral sampai ketemu unggahan aslinya."
        assertTrue(AiDetect.score(robotic).percent > AiDetect.score(human).percent + 30)
    }
}
