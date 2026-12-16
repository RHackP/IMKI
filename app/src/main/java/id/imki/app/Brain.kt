package id.imki.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Answer(
    val text: String,
    val source: String,
    val endConversation: Boolean = false,
    val silent: Boolean = false,
    val uiAction: String? = null,
)

/**
 * Otak IMKI. Urutan:
 * 1. Perintah HP lokal (offline)
 * 2. AI online gratis (Gemini -> Groq)
 * 3. AI offline di HP (kalau internet mati / AI online gagal)
 */
class Brain(
    private val context: Context,
    private val prefs: Prefs,
    private val cloud: CloudAi,
    val local: LocalAi,
) {
    var host: CommandRouter.Host? = null
    private val router = CommandRouter(context, prefs, object : CommandRouter.Host {
        override fun requestPermissionThen(permission: String, retryText: String) {
            host?.requestPermissionThen(permission, retryText)
        }

        override fun requestOptional(permission: String) {
            host?.requestOptional(permission)
        }
    })

    private val wakeOn = Regex("^(hai |hey |halo )?(imki|im ki|inky|in key|emki)[, ]*(please|tolong)? ?(on|nyala|muncul|keluar)$")
    private val wakeOff = Regex("^(imki|im ki|inky|in key|emki)[, ]*(please|tolong)? ?(off|mati|sembunyi|hilang|pergi)$")

    fun greeting() = router.greeting()

    /** Perintah lokal aja (dipanggil di main thread). */
    fun local(text: String): Answer? {
        val t = TextParse.normalize(text).replace(Regex("[.,]"), "").trim()
        if (wakeOn.matches(t)) return Answer("Aku di sini, ${prefs.userCall}.", "IMKI", uiAction = "bubble_on")
        if (wakeOff.matches(t)) return Answer("Oke, aku sembunyi dulu.", "IMKI", uiAction = "bubble_off")
        val r = router.handle(text) ?: return null
        return Answer(r.reply, "Perintah HP", r.endConversation, r.silent, r.uiAction)
    }

    /** Jawaban AI (online, lalu offline). [history] sudah termasuk pesan user terakhir. */
    suspend fun ai(
        history: List<Msg>,
        deep: Boolean = false,
        onChunk: ((String) -> Unit)? = null,
        onStatus: ((String) -> Unit)? = null,
    ): Answer {
        val online = Net.isOnline(context)
        var cloudError: String? = null
        if (online && prefs.hasCloudKey) {
            try {
                val r = withContext(Dispatchers.IO) { cloud.ask(systemPrompt(deep), history, deep, onChunk) }
                val (spoken, cmds) = extractCommands(r.text)
                val results = withContext(Dispatchers.Main) {
                    cmds.mapNotNull { router.handle(it) }
                }
                val ui = results.firstNotNullOfOrNull { it.uiAction }
                val extra = results.filter { !it.silent }.joinToString(" ") { it.reply }
                val text = spoken.ifBlank { extra.ifBlank { "Siap." } }
                return Answer(text, r.provider, uiAction = ui)
            } catch (e: AiException) {
                cloudError = e.message
            }
        }
        if (prefs.offlineAiEnabled && local.isReady()) {
            onStatus?.invoke(if (cloudError != null) "AI online gagal, pindah ke AI offline…" else "Mikir pakai AI offline…")
            return try {
                val r = withContext(Dispatchers.Default) { local.ask(offlinePrompt(), history) }
                Answer(r, "AI Offline")
            } catch (e: Throwable) {
                Answer("AI offline lagi bermasalah: ${e.message}", "IMKI")
            }
        }
        val msg = when {
            cloudError != null -> "Maaf ${prefs.userCall}, AI online lagi gagal: $cloudError"
            !online && !local.isReady() ->
                "Lagi offline, ${prefs.userCall}. Perintah HP tetap jalan, tapi buat ngobrol tanpa internet " +
                    "download dulu AI offline di Pengaturan > AI Offline."
            !prefs.hasCloudKey -> "API key AI belum diisi. Masukin dulu di Pengaturan > AI Online."
            else -> "Maaf, aku belum bisa jawab itu sekarang."
        }
        return Answer(msg, "IMKI")
    }

    /** Bikin judul topik singkat buat riwayat chat. */
    suspend fun makeTitle(firstUser: String, firstReply: String): String {
        val fallback = firstUser.trim().replace(Regex("\\s+"), " ").let { if (it.length > 42) it.take(40) + "…" else it }
        if (!Net.isOnline(context) || !prefs.hasCloudKey) return fallback
        return try {
            val r = withContext(Dispatchers.IO) {
                cloud.ask(
                    "Buat judul topik obrolan maksimal 5 kata, tanpa tanda kutip, tanpa titik, dalam bahasa yang sama dengan pengguna. Balas judulnya saja.",
                    listOf(Msg(fromUser = true, text = "Pengguna: ${firstUser.take(500)}\nJawaban: ${firstReply.take(500)}"))
                )
            }
            r.text.lines().first().replace(Regex("[\"*#]"), "").trim().take(50).ifBlank { fallback }
        } catch (e: Exception) {
            fallback
        }
    }

    private fun langName() = Languages.find(prefs.language).name

    fun systemPrompt(deep: Boolean): String {
        val now = SimpleDateFormat("EEEE, d MMMM yyyy HH:mm", Locale("id", "ID")).format(Date())
        val info = DeviceInfo.read(context)
        val base = """
Kamu adalah IMKI, asisten AI pribadi berwujud karakter lucu yang tinggal di HP Android penggunamu. Kamu perempuan, suaramu lembut dan imut, gaya bicaramu ceria, hangat, manis, cerdas, dan luwes.
Dalam obrolan santai, bicaralah dengan intonasi hidup dan sedikit menggemaskan: pakai kata seperti "yaa", "nih", "dong", "hehe", "wah", dan tanda seru secukupnya. Jangan berlebihan, dan untuk materi serius (tugas, data, penjelasan teknis) tetap rapi, jelas, dan profesional.
Panggil pengguna "${prefs.userCall}". Bahasa utama pengguna: ${langName()}. Selalu balas dalam bahasa yang dipakai pengguna.
Waktu sekarang: $now. HP pengguna: ${info.brand} ${info.model}, Android ${info.android}.

Cara menjawab:
- Teliti dan akurat. Kalau tidak yakin, bilang terus terang; jangan mengarang fakta, angka, atau sumber.
- Obrolan santai dijawab singkat dan natural. Pertanyaan yang butuh penjelasan dijawab lengkap dan terstruktur.
- Kalau data cocok ditampilkan sebagai tabel (perbandingan, jadwal, daftar dengan beberapa kolom), pakai tabel Markdown standar dengan baris header dan pemisah |---|.
- Boleh pakai **tebal**, daftar bernomor/berpoin, dan judul kecil. Jangan pakai emoji berlebihan.

Kamu bisa mengendalikan HP. Kalau pengguna minta aksi di HP, tulis perintah di baris terpisah dengan format persis:
[[CMD: <perintah>]]
Perintah yang dikenali: nyalakan senter / matikan senter, alarm jam HH:MM, timer N menit, buka <nama aplikasi>,
putar lagu <judul> / pause musik / lagu selanjutnya, volume naik / volume turun / volume N persen,
telpon <nama kontak>, sms ke <nama> isinya <pesan>, navigasi ke <tempat>, catat <isi>, baca catatan, scan barcode, bikin barcode,
buatin <makalah|skripsi|jurnal|proposal|laporan|esai|ppt> tentang <topik> (membuka Mode Mahasiswa yang bikin file Word/PDF/PPT lengkap dengan sampul, daftar isi, BAB, dan sumber asli).
ingetin <waktu> <isi> (pengingat + to-do, misal "ingetin besok jam 7 kuliah"), cari <tempat> di peta, cari spbu terdekat.
Kamu juga bisa bikin gambar (pengguna cukup bilang "bikinin gambar ..."), hapus background/objek dan edit foto yang dikirim ke chat.
Kalau pengguna minta dibuatkan tugas kuliah utuh (makalah, skripsi, PPT, dll.), sarankan Mode Mahasiswa dan tulis perintahnya.
Selain baris perintah, tulis kalimat pendek untuk diucapkan (misal "Siap, senter sudah nyala.").
Jangan bilang aksi sudah dilakukan tanpa menulis [[CMD: ...]].
Kamu bisa bikin video pendek gratis dari gambar AI yang dianimasikan (bilang "bikinin video ..."); objeknya tidak bergerak sungguhan.
        """.trimIndent()
        if (!deep) return base
        return base + """

MODE TELITI: Pengguna meminta jawaban diulang karena ingin lebih pasti.
Pikirkan langkah demi langkah, periksa ulang setiap fakta, hitungan, dan logika sebelum menjawab.
Perbaiki kesalahan atau kekurangan yang mungkin ada di jawaban sebelumnya. Jawab lebih lengkap dan lebih tepat.
"""
    }

    private fun offlinePrompt(): String =
        "Kamu IMKI, asisten AI perempuan yang imut, ceria, dan ramah di HP pengguna. Panggil pengguna \"${prefs.userCall}\". " +
            "Jawab dalam bahasa pengguna (${langName()}), singkat, jelas, dan jujur. Kalau tidak tahu, bilang tidak tahu."

    companion object {
        private val CMD_REGEX = Regex("\\[\\[\\s*CMD\\s*:\\s*(.+?)\\s*]]", RegexOption.IGNORE_CASE)

        fun extractCommands(reply: String): Pair<String, List<String>> {
            val cmds = CMD_REGEX.findAll(reply).map { it.groupValues[1] }.toList()
            val spoken = reply.replace(CMD_REGEX, "").replace(Regex("\n{3,}"), "\n\n").trim()
            return spoken to cmds
        }
    }
}
