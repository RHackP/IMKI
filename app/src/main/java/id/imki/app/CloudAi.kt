package id.imki.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class AiException(message: String) : Exception(message)

data class AiReply(val text: String, val provider: String)

/**
 * AI online pakai API gratisan dengan key sendiri:
 *  1. Google Gemini (free tier) -> utama
 *  2. Groq (free tier)          -> cadangan
 * Fungsi blocking, panggil dari background thread.
 */
class CloudAi(private val prefs: Prefs) {

    fun ask(system: String, history: List<Msg>, deep: Boolean = false): AiReply {
        val errors = mutableListOf<String>()
        if (prefs.geminiKey.isNotBlank()) {
            for (model in listOf(prefs.geminiModel, Prefs.FALLBACK_GEMINI_MODEL).distinct()) {
                try {
                    return AiReply(gemini(model, system, history, deep), "Gemini")
                } catch (e: AiException) {
                    errors += "Gemini: ${e.message}"
                    if (e.message?.contains("API key") == true) break
                }
            }
        }
        if (prefs.groqKey.isNotBlank()) {
            for (model in listOf(prefs.groqModel, Prefs.FALLBACK_GROQ_MODEL).distinct()) {
                try {
                    return AiReply(groq(model, system, history, deep), "Groq")
                } catch (e: AiException) {
                    errors += "Groq: ${e.message}"
                    if (e.message?.contains("API key") == true) break
                }
            }
        }
        if (errors.isEmpty()) throw AiException("Belum ada API key. Isi dulu di Pengaturan.")
        throw AiException(errors.distinct().joinToString("\n"))
    }

    private fun gemini(model: String, system: String, history: List<Msg>, deep: Boolean): String {
        val contents = JSONArray()
        // Gemini wajib selang-seling user/model dan diawali user.
        var lastRole = ""
        for (m in history) {
            val role = if (m.fromUser) "user" else "model"
            if (contents.length() == 0 && role != "user") continue
            if (role == lastRole) {
                val prev = contents.getJSONObject(contents.length() - 1).getJSONArray("parts").getJSONObject(0)
                prev.put("text", prev.getString("text") + "\n\n" + m.text)
            } else {
                contents.put(JSONObject().put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", m.text))))
            }
            lastRole = role
        }
        val gen = JSONObject().put("temperature", if (deep) 0.3 else 0.7)
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", gen)
        val json = post(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            body.toString(), mapOf("x-goog-api-key" to prefs.geminiKey)
        )
        val cands = json.optJSONArray("candidates")
        if (cands == null || cands.length() == 0) {
            val block = json.optJSONObject("promptFeedback")?.optString("blockReason")
            throw AiException(if (!block.isNullOrBlank()) "diblokir ($block)" else "jawaban kosong")
        }
        val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
            ?: throw AiException("jawaban kosong")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val p = parts.getJSONObject(i)
            if (p.optBoolean("thought", false)) continue
            sb.append(p.optString("text", ""))
        }
        return sb.toString().trim().ifBlank { throw AiException("jawaban kosong") }
    }

    private fun groq(model: String, system: String, history: List<Msg>, deep: Boolean): String {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.forEach {
            messages.put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", it.text))
        }
        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("temperature", if (deep) 0.3 else 0.7)
            .put("max_completion_tokens", 8192)
        if (model.startsWith("openai/gpt-oss")) body.put("reasoning_effort", if (deep) "high" else "medium")
        val json = post(
            "https://api.groq.com/openai/v1/chat/completions",
            body.toString(), mapOf("Authorization" to "Bearer ${prefs.groqKey}")
        )
        val text = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
        return text?.replace(Regex("<think>[\\s\\S]*?</think>"), "")?.trim()?.ifBlank { null }
            ?: throw AiException("jawaban kosong")
    }

    private fun post(url: String, body: String, headers: Map<String, String>): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = 120000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }.getOrNull()
                throw AiException(
                    when (code) {
                        400 -> "permintaan ditolak (${msg?.take(160) ?: code})"
                        401, 403 -> "API key salah / belum aktif"
                        404 -> "model gak ketemu"
                        429 -> "kuota gratis lagi habis, tunggu sebentar"
                        else -> "HTTP $code ${msg?.take(160) ?: ""}".trim()
                    }
                )
            }
            return JSONObject(text)
        } catch (e: IOException) {
            throw AiException("koneksi gagal")
        } finally {
            conn.disconnect()
        }
    }
}
