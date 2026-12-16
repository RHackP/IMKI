package id.imki.app.tasks

import id.imki.app.TextParse
import java.util.Calendar

/** Ubah kalimat pengingat jadi (judul, waktu). Murni logika, bisa dites di JVM. */
object TaskParse {

    private val days = mapOf(
        "minggu" to Calendar.SUNDAY, "senin" to Calendar.MONDAY, "selasa" to Calendar.TUESDAY, "rabu" to Calendar.WEDNESDAY,
        "kamis" to Calendar.THURSDAY, "jumat" to Calendar.FRIDAY, "jum'at" to Calendar.FRIDAY, "sabtu" to Calendar.SATURDAY,
    )

    /** Waktu jatuh tempo dari teks, atau null kalau gak ada keterangan waktu. */
    fun due(t: String, now: Long = System.currentTimeMillis()): Long? {
        val cal = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        // "30 menit lagi", "1 jam lagi", "dalam 2 jam"
        if (Regex("(lagi|dari sekarang)\\b|\\bdalam \\d").containsMatchIn(t)) {
            TextParse.parseDuration(t)?.let { return now + it * 1000L }
        }
        var dayShift = 0
        var dayPicked = false
        when {
            Regex("\\blusa\\b").containsMatchIn(t) -> { dayShift = 2; dayPicked = true }
            Regex("\\bbesok\\b|\\btomorrow\\b").containsMatchIn(t) -> { dayShift = 1; dayPicked = true }
            Regex("\\bhari ini\\b|\\bnanti\\b|\\bentar\\b").containsMatchIn(t) -> dayPicked = true
        }
        var targetDow: Int? = null
        for ((k, v) in days) if (Regex("\\b(hari )?$k\\b").containsMatchIn(t) && !Regex("\\bhari minggu ini\\b").containsMatchIn(t)) { targetDow = v; break }
        val date = Regex("tanggal (\\d{1,2})").find(t)?.groupValues?.get(1)?.toInt()

        var clock = TextParse.parseClock(t)
        if (clock == null) {
            clock = when {
                Regex("\\bpagi\\b").containsMatchIn(t) -> 7 to 0
                Regex("\\bsiang\\b").containsMatchIn(t) -> 12 to 0
                Regex("\\bsore\\b").containsMatchIn(t) -> 16 to 0
                Regex("\\bmalam\\b").containsMatchIn(t) -> 19 to 0
                dayPicked || targetDow != null || date != null -> 8 to 0
                else -> return null
            }
        }
        val (h, m) = clock
        when {
            date != null -> {
                cal.set(Calendar.DAY_OF_MONTH, date.coerceIn(1, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
                cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m)
                if (cal.timeInMillis <= now) cal.add(Calendar.MONTH, 1)
            }
            targetDow != null -> {
                cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m)
                var add = (targetDow - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                if (add == 0 && cal.timeInMillis <= now) add = 7
                cal.add(Calendar.DAY_OF_YEAR, add)
            }
            else -> {
                cal.add(Calendar.DAY_OF_YEAR, dayShift)
                cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m)
                // jam tanpa keterangan yang sudah lewat: kalau bisa sore (jam 1-11), coba +12; kalau gak, besok
                if (cal.timeInMillis <= now && dayShift == 0) {
                    val ambiguous = !Regex("\\b(pagi|siang|sore|malam|subuh|petang)\\b").containsMatchIn(t) && h in 1..11
                    if (ambiguous && cal.timeInMillis + 12 * 3600_000L > now) cal.add(Calendar.HOUR_OF_DAY, 12)
                    else cal.add(Calendar.DAY_OF_YEAR, 1)
                }
            }
        }
        return cal.timeInMillis
    }

    /** Ambil isi pengingatnya: buang kata perintah & keterangan waktu. */
    fun title(t: String): String {
        var s = " " + t.trim() + " "
        val remove = listOf(
            "^\\s*(tolong |coba |imki )*(ingetin|ingatkan|ingetkan|ingatin|remind|reminder|tambah(in|kan)?|catat|masukin|bikin|buat)( ke)?( (aku|gua|gue|saya|gw|me|daftar))?( (to[- ]?do|todo|tugas|pengingat))?( (untuk|buat|biar|supaya|kalau|kalo|to))?\\s*:?",
            "\\b(\\d+(?:[.,]\\d+)?|setengah|seperempat)\\s*(jam|menit|mnt|detik)( lagi)?\\b", "\\bdari sekarang\\b", "\\bdalam\\b(?= )",
            "\\b(jam|pukul|pkl)\\s*\\d{1,2}([:.]\\d{2})?( (lewat|kurang) \\d{1,2})?\\b", "\\bsetengah \\d{1,2}\\b", "\\b\\d{1,2}[:.]\\d{2}\\b",
            "\\b(nanti |besok |hari ini )?(pagi|siang|sore|malam|subuh|petang)\\b", "\\b(besok|lusa|hari ini|nanti|entar)\\b",
            "\\b(hari )?(senin|selasa|rabu|kamis|jum'?at|sabtu|minggu)\\b", "\\btanggal \\d{1,2}\\b", "\\b(ya|dong|yah|deh)\\s*$",
        )
        for (r in remove) s = Regex(r, RegexOption.IGNORE_CASE).replace(s, " ")
        s = s.replace(Regex("^\\s*(untuk|buat|biar|supaya|kalau|kalo)\\s+"), " ")
        s = s.replace(Regex("\\s+"), " ").trim().trim(',', '.', ' ')
        s = s.replace(Regex("^(untuk|buat|biar|supaya) "), "")
        return s.replaceFirstChar { it.uppercase() }
    }
}
