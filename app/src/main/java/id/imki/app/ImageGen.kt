package id.imki.app

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Bikin gambar gratis tanpa key lewat Pollinations (image.pollinations.ai).
 * Batas gratisan: 1 gambar sekaligus per jaringan, jeda ±45 detik. Kalau kena batas, kita tunggu lalu coba lagi.
 */
object ImageGen {

    private var lastCall = 0L
    private const val GAP_MS = 46_000L

    /** Sisa detik sebelum boleh bikin gambar lagi. */
    fun waitSeconds(): Int = ((lastCall + GAP_MS - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)

    @Synchronized
    fun generate(
        prompt: String,
        out: File,
        width: Int = 768,
        height: Int = 768,
        seed: Int = (1..999_999).random(),
        onWait: (Int) -> Unit = {},
    ): File {
        var attempt = 0
        while (true) {
            val wait = waitSeconds()
            if (wait > 0) { onWait(wait); Thread.sleep(wait * 1000L) }
            lastCall = System.currentTimeMillis()
            val url = "https://image.pollinations.ai/prompt/" + URLEncoder.encode(prompt.take(900), "UTF-8").replace("+", "%20") +
                "?width=$width&height=$height&seed=$seed&nologo=true"
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 120_000
            c.setRequestProperty("User-Agent", "IMKI-Android/1.0")
            try {
                val code = c.responseCode
                if (code == 402 || code == 429) {
                    val retry = c.getHeaderField("Retry-After")?.toIntOrNull() ?: 45
                    if (++attempt > 2) throw IOException("Layanan gambar gratis lagi penuh, coba lagi sebentar lagi.")
                    onWait(retry); Thread.sleep(retry.coerceIn(5, 90) * 1000L)
                    lastCall = 0
                    continue
                }
                if (code !in 200..299) throw IOException("Gagal bikin gambar (HTTP $code).")
                if (c.contentType?.startsWith("image/") != true) throw IOException("Layanan gambar ngirim balasan aneh, coba lagi.")
                out.parentFile?.mkdirs()
                c.inputStream.use { inp -> out.outputStream().use { inp.copyTo(it) } }
                if (out.length() < 2000) throw IOException("Gambar gagal dibuat, coba lagi.")
                return out
            } finally { c.disconnect() }
        }
    }
}
