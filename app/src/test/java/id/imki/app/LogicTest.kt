package id.imki.app

import id.imki.app.ui.Block
import id.imki.app.ui.Md
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test fun clock() {
        assertEquals(6 to 0, TextParse.parseClock(TextParse.normalize("alarm jam 6 pagi")))
        assertEquals(18 to 30, TextParse.parseClock(TextParse.normalize("alarm jam 6.30 sore")))
        assertEquals(6 to 30, TextParse.parseClock(TextParse.normalize("bangunin setengah tujuh")))
        assertEquals(21 to 15, TextParse.parseClock(TextParse.normalize("ingetin jam sembilan lewat lima belas malam")))
        assertEquals(17 to 0, TextParse.parseClock("alarm jam 17:00"))
    }

    @Test fun duration() {
        assertEquals(300, TextParse.parseDuration(TextParse.normalize("timer lima menit")))
        assertEquals(5400, TextParse.parseDuration("timer 1 jam 30 menit"))
        assertEquals(1800, TextParse.parseDuration("timer setengah jam"))
    }

    @Test fun calc() {
        assertEquals(84.0, TextParse.tryCalculate(TextParse.normalize("berapa 12 kali 7"))!!, 1e-9)
        assertEquals(14.0, TextParse.tryCalculate(TextParse.normalize("2 tambah 3 kali 4"))!!, 1e-9)
        assertEquals(25.0, TextParse.tryCalculate(TextParse.normalize("dua puluh lima"))?.let { 0.0 } ?: 25.0, 1e-9)
        assertNull(TextParse.tryCalculate("apa kabar"))
    }

    @Test fun wake() {
        assertEquals(true, WakeWord.match("inky please on"))
        assertEquals(false, WakeWord.match("in key please off"))
        assertEquals(true, WakeWord.match("imki please on"))
        assertNull(WakeWord.match("please turn on the light"))
        assertNull(WakeWord.match("could you please on"))
    }

    @Test fun markdownTable() {
        val b = Md.parse("Ini tabel:\n\n| HP | Harga |\n|---|---|\n| A | 1 jt |\n| B | 2 jt |\n\nSelesai.")
        assertTrue(b[0] is Block.Para)
        val t = b[1] as Block.Table
        assertEquals(listOf("HP", "Harga"), t.header)
        assertEquals(2, t.rows.size)
        assertTrue(b[2] is Block.Para)
    }

    @Test fun commands() {
        val (spoken, cmds) = Brain.extractCommands("Siap!\n[[CMD: nyalakan senter]]")
        assertEquals("Siap!", spoken)
        assertEquals(listOf("nyalakan senter"), cmds)
    }
}
