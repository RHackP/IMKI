package id.imki.app

import java.util.Locale

/** Alat bantu buat ngerti kalimat Bahasa Indonesia (angka, jam, durasi, hitungan). */
object TextParse {

    private val units = mapOf(
        "nol" to 0, "satu" to 1, "dua" to 2, "tiga" to 3, "empat" to 4, "lima" to 5,
        "enam" to 6, "tujuh" to 7, "delapan" to 8, "sembilan" to 9,
    )

    /** Normalisasi: huruf kecil, buang tanda baca yang gak perlu, ubah kata angka jadi digit. */
    fun normalize(s: String): String {
        var t = s.lowercase(Locale("id", "ID"))
            .replace(Regex("[!?\"“”]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        t = wordsToDigits(t)
        return t
    }

    /** "dua puluh lima" -> "25", "sebelas" -> "11", "seratus" -> "100" (cukup buat jam/menit/hitungan sederhana). */
    fun wordsToDigits(s: String): String {
        val tokens = s.split(" ")
        val out = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            val (value, used) = parseNumberWords(tokens, i)
            if (used > 0) {
                out += value.toString(); i += used
            } else {
                out += tokens[i]; i++
            }
        }
        return out.joinToString(" ")
    }

    private fun small(tok: String): Int? = when {
        tok in units -> units[tok]
        tok == "sepuluh" -> 10
        tok == "sebelas" -> 11
        tok == "seratus" -> 100
        tok == "seribu" -> 1000
        else -> null
    }

    private fun parseNumberWords(t: List<String>, start: Int): Pair<Int, Int> {
        var i = start
        var total = 0
        var current = 0
        var any = false
        while (i < t.size) {
            val tok = t[i]
            val v = small(tok)
            when {
                v == 100 || v == 1000 -> { current = (if (current == 0) 1 else current) * v; total += current; current = 0; any = true; i++ }
                v != null -> {
                    val next = t.getOrNull(i + 1)
                    when (next) {
                        "belas" -> { current += v + 10; i += 2 }
                        "puluh" -> { current += v * 10; i += 2 }
                        "ratus" -> { total += (current + v) * 100; current = 0; i += 2 }
                        "ribu" -> { total += (current + v) * 1000; current = 0; i += 2 }
                        else -> { current += v; i++ }
                    }
                    any = true
                }
                tok == "ribu" && any -> { total = (total + current) * 1000; current = 0; i++ }
                else -> break
            }
        }
        return if (any) (total + current) to (i - start) else 0 to 0
    }

    /** Ambil jam dari kalimat: "jam 6 pagi", "pukul 18.30", "setengah 7 malam", "jam 5 lewat 15". */
    fun parseClock(t: String): Pair<Int, Int>? {
        var hour: Int
        var minute = 0
        val half = Regex("setengah (\\d{1,2})").find(t)
        val m = Regex("(?:jam|pukul|pkl|at)\\s*(\\d{1,2})(?:[:.](\\d{2}))?").find(t)
            ?: Regex("\\b(\\d{1,2})[:.](\\d{2})\\b").find(t)
        when {
            half != null -> {
                hour = half.groupValues[1].toInt() - 1
                if (hour < 0) hour = 23
                minute = 30
            }
            m != null -> {
                hour = m.groupValues[1].toInt()
                if (m.groupValues.size > 2 && m.groupValues[2].isNotEmpty()) minute = m.groupValues[2].toInt()
                Regex("lewat (\\d{1,2})").find(t, m.range.last)?.let { minute = it.groupValues[1].toInt() }
                Regex("kurang (\\d{1,2})").find(t, m.range.last)?.let {
                    minute = 60 - it.groupValues[1].toInt(); hour -= 1
                    if (hour < 0) hour = 23
                }
            }
            else -> return null
        }
        when {
            Regex("\\b(sore|petang)\\b").containsMatchIn(t) && hour < 12 -> hour += 12
            Regex("\\bmalam\\b").containsMatchIn(t) -> if (hour == 12) hour = 0 else if (hour in 6..11) hour += 12
            Regex("\\bsiang\\b").containsMatchIn(t) && hour in 1..5 -> hour += 12
            Regex("\\b(pagi|subuh)\\b").containsMatchIn(t) && hour == 12 -> hour = 0
            Regex("\\bpm\\b").containsMatchIn(t) && hour < 12 -> hour += 12
        }
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    /** Durasi dalam detik: "5 menit", "1 jam 30 menit", "setengah jam", "90 detik". */
    fun parseDuration(t: String): Int? {
        var total = 0
        var found = false
        if (Regex("setengah jam").containsMatchIn(t)) { total += 1800; found = true }
        if (Regex("seperempat jam").containsMatchIn(t)) { total += 900; found = true }
        Regex("(\\d+(?:[.,]\\d+)?)\\s*(jam|hour|menit|mnt|minute|detik|dtk|second)s?").findAll(t).forEach {
            val n = it.groupValues[1].replace(',', '.').toDouble()
            total += when (it.groupValues[2]) {
                "jam", "hour" -> (n * 3600).toInt()
                "menit", "mnt", "minute" -> (n * 60).toInt()
                else -> n.toInt()
            }
            found = true
        }
        return if (found && total > 0) total else null
    }

    fun durationToWords(sec: Int): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts += "$h jam"
        if (m > 0) parts += "$m menit"
        if (s > 0) parts += "$s detik"
        return parts.joinToString(" ")
    }

    // ---------- Kalkulator offline ----------

    /** Coba ubah kalimat jadi ekspresi matematika lalu hitung. Null kalau bukan hitungan. */
    fun tryCalculate(t: String): Double? {
        var e = " $t "
        listOf("berapa", "hitung", "hasil", "dari", "adalah", "sama dengan", "=", "tolong", "coba").forEach {
            e = e.replace(" $it ", " ")
        }
        e = e.replace(Regex("(\\d),(\\d)"), "$1.$2")
            .replace(Regex("\\b(ditambah|tambah|plus|\\+)\\b"), " + ")
            .replace(Regex("\\b(dikurangi|dikurang|kurang|minus)\\b"), " - ")
            .replace(Regex("\\b(dikali|kali|times|x)\\b"), " * ")
            .replace("×", " * ")
            .replace(Regex("\\b(dibagi|bagi)\\b"), " / ")
            .replace(":", " / ")
            .replace("÷", " / ")
            .replace(Regex("\\bpangkat\\b"), " ^ ")
            .replace(Regex("\\b(kuadrat)\\b"), " ^ 2 ")
            .replace(Regex("\\b(akar|akar kuadrat)\\s+(\\d+(?:\\.\\d+)?)"), " sqrt($2) ")
            .replace(Regex("(\\d+(?:\\.\\d+)?)\\s*persen"), " ($1/100) ")
            .replace(Regex("\\bkurung buka\\b"), "(")
            .replace(Regex("\\bkurung tutup\\b"), ")")
            .trim()
        if (!Regex("^[\\d\\s.+\\-*/^()sqrt]+$").matches(e)) return null
        if (!Regex("\\d").containsMatchIn(e)) return null
        if (!Regex("[+\\-*/^]|sqrt").containsMatchIn(e)) return null
        return try {
            Calc(e.replace(" ", "")).parse()
        } catch (_: Exception) {
            null
        }
    }

    fun formatNumber(d: Double): String {
        if (d.isNaN() || d.isInfinite()) return "tidak terdefinisi"
        val r = Math.round(d)
        return if (Math.abs(d - r) < 1e-9 && Math.abs(d) < 1e15) {
            r.toString()
        } else {
            String.format(Locale("id", "ID"), "%.4f", d).trimEnd('0').trimEnd(',')
        }
    }

    /** Parser rekursif kecil: + - * / ^ ( ) sqrt */
    private class Calc(val s: String) {
        var pos = 0
        fun parse(): Double {
            val v = expr()
            if (pos != s.length) throw IllegalArgumentException("sisa")
            return v
        }

        private fun peek() = if (pos < s.length) s[pos] else '\u0000'

        private fun expr(): Double {
            var v = term()
            while (true) {
                when (peek()) {
                    '+' -> { pos++; v += term() }
                    '-' -> { pos++; v -= term() }
                    else -> return v
                }
            }
        }

        private fun term(): Double {
            var v = power()
            while (true) {
                when (peek()) {
                    '*' -> { pos++; v *= power() }
                    '/' -> { pos++; v /= power() }
                    else -> return v
                }
            }
        }

        private fun power(): Double {
            val b = unary()
            if (peek() == '^') { pos++; return Math.pow(b, power()) }
            return b
        }

        private fun unary(): Double {
            if (peek() == '-') { pos++; return -unary() }
            if (peek() == '+') { pos++; return unary() }
            return atom()
        }

        private fun atom(): Double {
            if (s.startsWith("sqrt", pos)) {
                pos += 4
                return Math.sqrt(atom())
            }
            if (peek() == '(') {
                pos++
                val v = expr()
                if (peek() != ')') throw IllegalArgumentException(")")
                pos++
                return v
            }
            val start = pos
            while (peek().isDigit() || peek() == '.') pos++
            if (start == pos) throw IllegalArgumentException("angka")
            return s.substring(start, pos).toDouble()
        }
    }
}
