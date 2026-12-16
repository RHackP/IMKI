package id.imki.app

import id.imki.app.tasks.TaskParse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class TaskParseTest {
    // Rabu 16 Des 2026, 10:00
    private val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 16, 10, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    private fun at(t: String): String {
        val d = TaskParse.due(t, now) ?: return "null"
        val c = Calendar.getInstance().apply { timeInMillis = d }
        return "%d/%d %02d:%02d".format(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }

    @Test fun times() {
        assertEquals("16/12 10:30", at("ingetin 30 menit lagi angkat jemuran"))
        assertEquals("17/12 07:00", at("ingetin besok jam 7 kuliah"))
        assertEquals("16/12 19:00", at("ingetin jam 7 malam minum obat"))
        assertEquals("16/12 21:00", at("ingetin jam 9 nonton bola")) // jam 9 sudah lewat -> malam
        assertEquals("18/12 16:00", at("ingatkan jumat sore kumpul tugas"))
        assertEquals("16/12 17:30", at("ingetin jam 17.30 jemput adik"))
        assertEquals("20/12 08:00", at("ingetin tanggal 20 bayar kos"))
        assertNull(TaskParse.due("ingetin beli susu", now))
    }

    @Test fun titles() {
        assertEquals("Angkat jemuran", TaskParse.title("ingetin 30 menit lagi angkat jemuran"))
        assertEquals("Kuliah", TaskParse.title("ingetin aku besok jam 7 buat kuliah"))
        assertEquals("Minum obat", TaskParse.title("ingetin jam 7 malam minum obat ya"))
        assertEquals("Beli susu", TaskParse.title("tambah to do beli susu"))
        assertEquals("Kumpul tugas", TaskParse.title("ingatkan jumat sore kumpul tugas"))
    }
}
