package id.imki.app

import id.imki.app.student.*
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckPlanTest {
    private val refs = listOf(
        Ref(listOf("Budi Santoso"), 2021, "Literasi digital mahasiswa", abstract = "Sebanyak 64% mahasiswa memeriksa sumber berita."),
        Ref(listOf("Mary Lee"), 2019, "Digital literacy"),
    )

    @Test fun parse() {
        val arr = JSONArray("""
        [
          {"kind":"section","title":"Pendahuluan","subtitle":"Kenapa penting"},
          {"kind":"cards","title":"Pilar","items":[{"title":"Skill","body":"Pakai alat [R1]"},{"title":"Etika","body":"Hargai privasi [R2, R9]"}]},
          {"kind":"stat","title":"Angka","items":[{"title":"64%","body":"cek sumber"},{"title":"91%","body":"ngarang"}]},
          {"kind":"process","title":"Alur","items":[{"title":"Satu","body":""}]},
          {"kind":"weird","title":"Poin","bullets":["A [R2]","B"]},
          {"kind":"image","title":"Visual","items":[{"title":"X","body":"Y"}],"image":"a campus"},
          {"kind":"table","title":"Tabel kosong","bullets":["catatan"]},
          {"kind":"bullets","title":"Kosong"}
        ]""".trimIndent())
        val notes = mutableListOf<String>()
        val corpus = refs.joinToString(" ") { it.title + " " + it.abstract }.lowercase()
        val (slides, used) = DeckPlan.parse(arr, corpus, "IEEE", refs, notes)
        assertEquals(listOf("section", "cards", "bullets", "bullets", "image", "bullets"), slides.map { it.kind })
        assertEquals("Pakai alat [1]", slides[1].items[0].body)
        assertEquals("Hargai privasi [2]", slides[1].items[1].body)
        assertEquals(listOf("A [2]", "B"), slides[3].bullets)
        assertEquals(listOf("Satu"), slides[2].bullets) // proses 1 langkah -> poin
        assertEquals(listOf("X: Y"), slides[4].bullets)
        assertEquals(2, used.size)
        assertTrue(notes.any { "Angka" in it }) // 91% gak ada di sumber -> slide angka dibuang
    }
}
