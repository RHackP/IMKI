package id.imki.app.student

import kotlin.math.sqrt

/**
 * Perkiraan kasar "seberapa mirip tulisan AI" per bagian, dihitung offline.
 * Cuma indikator buat bahan cek ulang, BUKAN hasil detektor resmi (Turnitin dll).
 */
object AiDetect {

    data class Score(val percent: Int, val label: String, val reasons: List<String>)

    private val cliches = listOf(
        "di era digital", "di era modern", "memainkan peran penting", "peran yang sangat penting",
        "penting untuk dicatat", "perlu dicatat bahwa", "secara keseluruhan", "dengan demikian dapat disimpulkan",
        "tidak dapat dipungkiri", "dalam konteks ini", "hal ini menunjukkan bahwa", "lebih jauh lagi",
        "seiring dengan perkembangan", "tentunya", "sangatlah penting", "berbagai aspek", "aspek yang krusial",
        "lanskap", "menavigasi", "mendalami", "selain itu,", "oleh karena itu,", "pada akhirnya",
        "it is important to note", "in today's", "plays a crucial role", "delve", "furthermore,", "moreover,",
        "in conclusion", "overall,", "landscape", "navigate", "multifaceted", "pivotal",
    )

    fun score(markdown: String): Score {
        val text = markdown.lines()
            .filterNot { it.trim().startsWith("|") || it.trim().startsWith("#") }
            .joinToString(" ")
            .replace(Regex("[*_`]"), "")
            .replace(Regex("\\([^)]*\\d{4}[^)]*\\)|\\[\\d+(, ?\\d+)*]"), "")
        val sentences = text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.split(" ").size >= 3 }
        if (sentences.size < 3) return Score(0, "Terlalu pendek", listOf("Teks terlalu pendek buat diperkirakan"))
        val lower = text.lowercase()
        val reasons = mutableListOf<String>()
        var s = 0.0

        // 1. Panjang kalimat terlalu seragam (tulisan manusia biasanya naik-turun).
        val lens = sentences.map { it.split(Regex("\\s+")).size.toDouble() }
        val mean = lens.average()
        val cv = sqrt(lens.sumOf { (it - mean) * (it - mean) } / lens.size) / mean
        val burst = ((0.55 - cv) / 0.35).coerceIn(0.0, 1.0)
        s += burst * 35
        if (burst > 0.5) reasons += "Panjang kalimat terlalu seragam"

        // 2. Frasa khas AI.
        val words = lower.split(Regex("\\s+")).size.coerceAtLeast(1)
        val hits = cliches.sumOf { c -> Regex(Regex.escape(c)).findAll(lower).count() }
        val density = hits * 1000.0 / words
        val cl = (density / 8.0).coerceIn(0.0, 1.0)
        s += cl * 30
        if (hits >= 2) reasons += "Ada $hits frasa yang sering dipakai AI"

        // 3. Awal kalimat berulang.
        val starts = sentences.map { it.split(Regex("\\s+")).take(2).joinToString(" ").lowercase() }
        val rep = 1.0 - starts.toSet().size.toDouble() / starts.size
        s += (rep / 0.4).coerceIn(0.0, 1.0) * 15
        if (rep > 0.25) reasons += "Banyak kalimat diawali kata yang sama"

        // 4. Variasi kosakata rendah.
        val toks = lower.split(Regex("[^\\p{L}]+")).filter { it.length > 3 }
        val ttr = if (toks.isEmpty()) 1.0 else toks.toSet().size.toDouble() / toks.size
        val win = ((0.55 - ttr) / 0.2).coerceIn(0.0, 1.0)
        s += win * 10
        if (win > 0.5) reasons += "Kosakata kurang bervariasi"

        // 5. Kalimat rata-rata panjang & rapi tanpa contoh konkret (angka/nama).
        val concrete = Regex("\\d").containsMatchIn(text)
        if (!concrete && sentences.size > 6) { s += 10; reasons += "Kurang contoh/angka konkret" }

        val p = s.coerceIn(0.0, 100.0).toInt()
        val label = when { p < 30 -> "Rendah"; p < 60 -> "Sedang"; else -> "Tinggi" }
        if (reasons.isEmpty()) reasons += "Gaya tulisan cukup bervariasi"
        return Score(p, label, reasons)
    }
}
