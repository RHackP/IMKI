package id.imki.app

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Rewind AI (api.rewind.ai) — satu key buat chat, gambar, dan video. Bayar pakai token akun pengguna.
 * Bentuk balasan gambar/video gak didokumentasikan lengkap, jadi dibaca longgar (url / b64_json / dll.).
 */
object Rewind {
    const val BASE = "https://api.rewind.ai/v1"

    private fun req(method: String, path: String, key: String, body: JSONObject? = null, timeout: Int = 60_000): String {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20_000; c.readTimeout = timeout
        c.setRequestProperty("Authorization", "Bearer $key")
        c.setRequestProperty("Accept", "application/json")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        try {
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).let { it.optJSONObject("error")?.optString("message") ?: it.optString("message").ifBlank { it.optString("error") } } }.getOrNull()
                throw IOException(when (code) {
                    401, 403 -> "Key Rewind salah / belum aktif"
                    402 -> "Token Rewind habis"
                    429 -> "Rewind lagi sibuk, coba lagi sebentar"
                    else -> "Rewind error $code ${msg.orEmpty().take(140)}".trim()
                })
            }
            return text
        } finally { c.disconnect() }
    }

    /** Daftar model chat (id). */
    fun models(key: String): List<String> {
        val j = JSONObject(req("GET", "/models", key))
        val a = j.optJSONArray("data") ?: j.optJSONArray("models") ?: JSONArray()
        return (0 until a.length()).mapNotNull { i ->
            when (val o = a.get(i)) { is JSONObject -> o.optString("id").ifBlank { o.optString("name") }; is String -> o; else -> null }
        }.filter { it.isNotBlank() }.distinct()
    }

    /** Cari URL / base64 media di JSON apa pun bentuknya. */
    fun findMedia(any: Any?, exts: List<String>): String? {
        when (any) {
            is JSONObject -> {
                for (k in listOf("b64_json", "base64", "image_base64")) any.optString(k).takeIf { it.length > 200 }?.let { return "b64:$it" }
                for (k in listOf("url", "video_url", "videoUrl", "image_url", "imageUrl", "output_url", "download_url", "result_url", "file_url")) {
                    any.optString(k).takeIf { it.startsWith("http") }?.let { return it }
                }
                for (k in any.keys()) findMedia(any.opt(k), exts)?.let { return it }
            }
            is JSONArray -> for (i in 0 until any.length()) findMedia(any.opt(i), exts)?.let { return it }
            is String -> if (any.startsWith("http") && exts.any { any.substringBefore('?').lowercase().endsWith(it) }) return any
        }
        return null
    }

    private fun save(ref: String, out: File): File {
        out.parentFile?.mkdirs()
        if (ref.startsWith("b64:")) out.writeBytes(Base64.decode(ref.removePrefix("b64:"), Base64.DEFAULT))
        else {
            val c = URL(ref).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 180_000
            try {
                if (c.responseCode !in 200..299) throw IOException("Gagal download hasil (HTTP ${c.responseCode})")
                c.inputStream.use { i -> out.outputStream().use { i.copyTo(it) } }
            } finally { c.disconnect() }
        }
        if (out.length() < 1000) throw IOException("Hasil dari Rewind kosong")
        return out
    }

    fun image(key: String, model: String, prompt: String, w: Int, h: Int, out: File): File {
        val size = "${w}x$h"
        val text = req("POST", "/images/generations", key, JSONObject().put("prompt", prompt).put("model", model).put("size", size), 180_000)
        val ref = findMedia(JSONObject(text), listOf(".png", ".jpg", ".jpeg", ".webp")) ?: throw IOException("Rewind gak ngirim gambar")
        return save(ref, out)
    }

    /** Video AI beneran (gerak). Async: kirim, lalu cek status berkala. */
    fun video(key: String, prompt: String, seconds: Int, aspect: String, out: File, onStatus: (String) -> Unit): File {
        val dur = if (seconds <= 5) "5s" else "10s"
        val start = JSONObject(req("POST", "/videos/generate-async", key,
            JSONObject().put("prompt", prompt).put("duration", dur).put("aspectRatio", aspect)))
        findMedia(start, listOf(".mp4", ".mov", ".webm"))?.let { return save(it, out) }
        val id = listOf("id", "job_id", "jobId").firstNotNullOfOrNull { start.optString(it).takeIf { s -> s.isNotBlank() } }
            ?: start.optJSONObject("job")?.optString("id") ?: throw IOException("Rewind gak ngasih id pekerjaan")
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 15 * 60_000L) {
            Thread.sleep(5000)
            val j = JSONObject(req("GET", "/jobs/$id", key))
            val st = (j.optString("status").ifBlank { j.optJSONObject("job")?.optString("status").orEmpty() }).lowercase()
            if (st in setOf("failed", "error", "cancelled", "canceled")) {
                throw IOException("Rewind gagal bikin video: " + (j.optString("error").ifBlank { j.optString("message") }).take(140))
            }
            val ref = findMedia(j, listOf(".mp4", ".mov", ".webm"))
            if (ref != null && st !in setOf("queued", "pending", "processing", "running", "in_progress")) return save(ref, out)
            val sec = (System.currentTimeMillis() - t0) / 1000
            onStatus("Rewind lagi bikin video… ${sec}s" + if (st.isNotBlank()) " ($st)" else "")
        }
        throw IOException("Video dari Rewind kelamaan, coba lagi nanti")
    }
}
