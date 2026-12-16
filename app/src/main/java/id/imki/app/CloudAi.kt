package id.imki.app

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class AiException(message: String) : Exception(message)

data class AiReply(val text: String, val provider: String)

/**
 * AI online pakai API gratisan:
 *  1. Google Gemini (free tier) -> utama (bisa lihat foto & baca PDF)
 *  2. Groq (free tier)          -> cadangan
 * Jawaban di-stream: [onChunk] dipanggil tiap ada potongan teks baru (dari background thread).
 */
class CloudAi(private val prefs: Prefs) {

    /** Setelan "mikir" yang diterima tiap model (biar gak nyoba-nyoba terus). */
    private val thinkingOk = mutableMapOf<String, Int>()

    fun ask(
        system: String,
        history: List<Msg>,
        deep: Boolean = false,
        onChunk: ((String) -> Unit)? = null,
        feature: String = Prefs.FEATURE_CHAT,
    ): AiReply {
        val errors = mutableListOf<String>()
        val rKey = prefs.rewindKey
        fun tryRewind(model: String): AiReply? {
            if (rKey.isBlank()) return null
            return try {
                AiReply(openAiChat(Rewind.BASE + "/chat/completions", rKey, model, system, history, deep, onChunk, "Rewind"), "Rewind")
            } catch (e: AiException) { errors += "Rewind: ${e.message}"; null }
        }
        val gKey = prefs.effectiveGeminiKey
        // foto/PDF cuma kebaca sama Gemini, jadi kalau ada lampiran begitu, Gemini duluan
        val needsVision = history.lastOrNull { it.fromUser }?.attachments?.any { it.kind != "text" } == true && gKey.isNotBlank()
        val rewindFirst = prefs.rewindFor(feature) && !needsVision
        if (rewindFirst) tryRewind(prefs.rewindModelFor(feature))?.let { return it }
        if (gKey.isNotBlank()) {
            for (model in listOf(prefs.geminiModel, Prefs.FALLBACK_GEMINI_MODEL).distinct()) {
                try {
                    return AiReply(gemini(gKey, model, system, history, deep, onChunk), "Gemini")
                } catch (e: AiException) {
                    errors += "Gemini: ${e.message}"
                    if (e.message?.contains("API key") == true) break
                }
            }
        }
        val qKey = prefs.effectiveGroqKey
        if (qKey.isNotBlank()) {
            for (model in listOf(prefs.groqModel, Prefs.FALLBACK_GROQ_MODEL).distinct()) {
                try {
                    return AiReply(openAiChat("https://api.groq.com/openai/v1/chat/completions", qKey, model, system, history, deep, onChunk, "Groq"), "Groq")
                } catch (e: AiException) {
                    errors += "Groq: ${e.message}"
                    if (e.message?.contains("API key") == true) break
                }
            }
        }
        if (!rewindFirst) tryRewind(prefs.rewindModelFor(feature))?.let { return it }
        if (errors.isEmpty()) throw AiException("Belum ada API key. Isi dulu di Pengaturan.")
        throw AiException(errors.distinct().joinToString("\n"))
    }

    // ------------------------------------------------------------------ Gemini

    private fun geminiParts(m: Msg, withData: Boolean): JSONArray {
        val parts = JSONArray()
        for (a in m.attachments) {
            val f = File(a.path)
            when {
                withData && f.exists() && (a.kind == "image" || a.kind == "pdf") && f.length() < 18_000_000 -> {
                    val b64 = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                    parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", a.mime).put("data", b64)))
                }
                withData && f.exists() && a.kind == "text" ->
                    parts.put(JSONObject().put("text", "Isi file \"${a.name}\":\n" + f.readText().take(120_000)))
                else -> parts.put(JSONObject().put("text", "[lampiran sebelumnya: ${a.name}]"))
            }
        }
        if (m.text.isNotBlank() || parts.length() == 0) parts.put(JSONObject().put("text", m.text.ifBlank { "(lampiran)" }))
        return parts
    }

    private fun gemini(
        key: String, model: String, system: String, history: List<Msg>, deep: Boolean, onChunk: ((String) -> Unit)?,
    ): String {
        val contents = JSONArray()
        // Data lampiran cuma dikirim buat 2 pesan terakhir yang ada lampirannya (hemat kuota)
        val withDataIds = history.filter { it.attachments.isNotEmpty() }.takeLast(2).map { it.id }.toSet()
        var lastRole = ""
        for (m in history) {
            val role = if (m.fromUser) "user" else "model"
            if (contents.length() == 0 && role != "user") continue
            val parts = if (m.fromUser) geminiParts(m, m.id in withDataIds)
            else JSONArray().put(JSONObject().put("text", m.text.ifBlank { "…" }))
            if (role == lastRole) {
                val prev = contents.getJSONObject(contents.length() - 1).getJSONArray("parts")
                for (i in 0 until parts.length()) prev.put(parts.get(i))
            } else {
                contents.put(JSONObject().put("role", role).put("parts", parts))
            }
            lastRole = role
        }

        // Mode cepat: kecilin "mikir" buat obrolan biasa. Tiap generasi model beda format, jadi dicoba berurutan.
        val thinkingOptions: List<JSONObject?> = if (deep) listOf(null) else listOf(
            JSONObject().put("thinkingLevel", "minimal"),
            JSONObject().put("thinkingLevel", "low"),
            JSONObject().put("thinkingBudget", 0),
            null,
        )
        val start = if (deep) 0 else (thinkingOk[model] ?: 0)
        var lastErr: AiException? = null
        for (i in start until thinkingOptions.size) {
            val gen = JSONObject().put("temperature", if (deep) 0.3 else 0.7)
            thinkingOptions[i]?.let { gen.put("thinkingConfig", it) }
            val body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .put("generationConfig", gen)
            try {
                val out = StringBuilder()
                stream(
                    "https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse",
                    body.toString(), mapOf("x-goog-api-key" to key)
                ) { json ->
                    val parts = json.optJSONArray("candidates")?.optJSONObject(0)
                        ?.optJSONObject("content")?.optJSONArray("parts") ?: return@stream
                    for (p in 0 until parts.length()) {
                        val part = parts.getJSONObject(p)
                        if (part.optBoolean("thought", false)) continue
                        val t = part.optString("text", "")
                        if (t.isNotEmpty()) {
                            out.append(t); onChunk?.invoke(t)
                        }
                    }
                }
                if (!deep) thinkingOk[model] = i
                return out.toString().trim().ifBlank { throw AiException("jawaban kosong") }
            } catch (e: BadRequest) {
                lastErr = AiException("permintaan ditolak (${e.message})")
                if (thinkingOptions[i] == null) throw lastErr
            }
        }
        throw lastErr ?: AiException("gagal")
    }

    // ------------------------------------------------------------------ Groq

    /** Chat gaya OpenAI (Groq, Rewind, dll.). */
    private fun openAiChat(
        url: String, key: String, model: String, system: String, history: List<Msg>, deep: Boolean, onChunk: ((String) -> Unit)?, who: String,
    ): String {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.forEach { m ->
            var content = m.text
            m.attachments.forEach { a ->
                val f = File(a.path)
                content += if (a.kind == "text" && f.exists()) "\n\nIsi file \"${a.name}\":\n" + f.readText().take(60_000)
                else "\n[lampiran ${a.name} gak bisa dibaca AI cadangan]"
            }
            messages.put(JSONObject().put("role", if (m.fromUser) "user" else "assistant").put("content", content))
        }
        val full = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", if (deep) 0.3 else 0.7)
            .put(if (who == "Groq") "max_completion_tokens" else "max_tokens", if (deep) 12000 else 8192)
            .put("stream", true)
        if (who == "Groq" && model.startsWith("openai/gpt-oss")) full.put("reasoning_effort", if (deep) "high" else "low")
        // sebagian model nolak temperature/max_tokens -> coba lagi versi polos
        val plain = JSONObject().put("model", model).put("messages", messages).put("stream", true)
        val out = StringBuilder()
        var lastError: String? = null
        for (body in if (who == "Groq") listOf(full) else listOf(full, plain)) {
            try {
                stream(url, body.toString(), mapOf("Authorization" to "Bearer $key")) { json ->
                    val t = json.optJSONArray("choices")?.optJSONObject(0)?.let { c ->
                        c.optJSONObject("delta")?.optString("content", "")?.takeIf { it.isNotEmpty() && it != "null" }
                            ?: c.optJSONObject("message")?.optString("content", "")?.takeIf { it != "null" }
                    } ?: ""
                    if (t.isNotEmpty()) {
                        out.append(t); onChunk?.invoke(t)
                    }
                }
                lastError = null
                break
            } catch (e: BadRequest) {
                lastError = e.message
                if (out.isNotEmpty()) break
            }
        }
        if (lastError != null && out.isEmpty()) throw AiException("permintaan ditolak ($lastError)")
        return out.toString().replace(Regex("<think>[\\s\\S]*?</think>"), "").trim()
            .ifBlank { throw AiException("jawaban kosong") }
    }

    // ------------------------------------------------------------------ HTTP + SSE

    private class BadRequest(msg: String) : Exception(msg)

    private fun stream(url: String, body: String, headers: Map<String, String>, onEvent: (JSONObject) -> Unit) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = 120000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "text/event-stream")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val text = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                val msg = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }.getOrNull()
                if (code == 400) throw BadRequest(msg?.take(160) ?: "400")
                throw AiException(
                    when (code) {
                        401, 403 -> "API key salah / belum aktif"
                        402 -> "token/saldo habis"
                        404 -> "model gak ketemu"
                        429 -> "kuota gratis lagi habis, tunggu sebentar"
                        else -> "HTTP $code ${msg?.take(160) ?: ""}".trim()
                    }
                )
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                var sawData = false
                val raw = StringBuilder()
                while (true) {
                    val line = r.readLine() ?: break
                    if (!sawData && raw.length < 2_000_000) raw.append(line).append('\n')
                    if (!line.startsWith("data:")) continue
                    sawData = true
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val json = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    json.optJSONObject("error")?.let { throw AiException(it.optString("message").take(160)) }
                    onEvent(json)
                }
                // server yang gak dukung streaming: balasan JSON biasa
                if (!sawData && raw.isNotBlank()) {
                    val j = runCatching { JSONObject(raw.toString()) }.getOrNull() ?: throw AiException("balasan server gak dikenal")
                    j.optJSONObject("error")?.let { throw AiException(it.optString("message").take(160)) }
                    val msg = j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                    if (msg != null) {
                        onEvent(JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject().put("content", msg.optString("content"))))))
                    } else onEvent(j)
                }
            }
        } catch (e: IOException) {
            throw AiException("koneksi gagal")
        } finally {
            conn.disconnect()
        }
    }
}
