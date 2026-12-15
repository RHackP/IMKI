package id.imki.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/**
 * Pendengar "IMKI please ON / OFF".
 * Jalan 100% offline di HP pakai Vosk (model kecil ±40 MB, didownload otomatis sekali).
 * Cuma kalimat itu yang direspon; suara gak dikirim ke mana-mana.
 */
class WakeWord(private val context: Context, private val onCommand: (Boolean) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var service: SpeechService? = null
    private var paused = false
    var status: String = "mati"
        private set

    private val modelDir get() = File(context.filesDir, "vosk/$MODEL_NAME")

    fun isModelReady() = File(modelDir, "am/final.mdl").exists() || File(modelDir, "final.mdl").exists()

    fun start() {
        if (service != null) return
        if (!isModelReady()) {
            status = "download model suara…"
            thread(name = "vosk-dl") {
                val ok = downloadModel()
                main.post {
                    if (ok) start() else status = "gagal download model (butuh internet sekali)"
                }
            }
            return
        }
        thread(name = "vosk-load") {
            try {
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                val m = model ?: Model(modelDir.absolutePath).also { model = it }
                val rec = Recognizer(m, 16000f)
                main.post {
                    try {
                        val svc = SpeechService(rec, 16000f)
                        svc.startListening(listener)
                        service = svc
                        status = "aktif"
                        if (paused) svc.setPause(true)
                    } catch (e: Exception) {
                        status = "mic gagal: ${e.message}"
                    }
                }
            } catch (e: Throwable) {
                main.post { status = "error: ${e.message}" }
            }
        }
    }

    fun setPaused(p: Boolean) {
        paused = p
        service?.setPause(p)
    }

    fun stop() {
        service?.let {
            try { it.stop() } catch (_: Exception) {}
            try { it.shutdown() } catch (_: Exception) {}
        }
        service = null
        status = "mati"
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {}
        override fun onResult(hypothesis: String?) = check(hypothesis)
        override fun onFinalResult(hypothesis: String?) = check(hypothesis)
        override fun onError(exception: Exception?) {
            status = "error: ${exception?.message}"
        }

        override fun onTimeout() {}
    }

    private fun check(json: String?) {
        if (json.isNullOrBlank()) return
        val text = runCatching { JSONObject(json).optString("text") }.getOrNull() ?: return
        match(text)?.let { on -> onCommand(on) }
    }

    private fun downloadModel(): Boolean {
        return try {
            val base = File(context.filesDir, "vosk").apply { mkdirs() }
            val conn = URL(MODEL_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.inputStream.use { input ->
                ZipInputStream(input.buffered()).use { zip ->
                    var e = zip.nextEntry
                    while (e != null) {
                        val out = File(base, e.name)
                        if (!out.canonicalPath.startsWith(base.canonicalPath)) throw SecurityException("zip")
                        if (e.isDirectory) out.mkdirs() else {
                            out.parentFile?.mkdirs()
                            out.outputStream().use { zip.copyTo(it) }
                        }
                        e = zip.nextEntry
                    }
                }
            }
            isModelReady()
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        private const val MODEL_NAME = "vosk-model-small-en-us-0.15"
        private const val MODEL_URL = "https://alphacephei.com/vosk/models/$MODEL_NAME.zip"

        /**
         * Cocokkan "IMKI please on/off". Model bahasa Inggris dengar "IMKI" sebagai
         * "inky", "in key", "imke", dsb, jadi dicek kemiripannya.
         * Return true = ON, false = OFF, null = bukan perintah.
         */
        fun match(raw: String): Boolean? {
            val words = raw.lowercase().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val i = words.lastIndexOf("please")
            if (i < 1 || i + 1 >= words.size) return null
            val cmd = words[i + 1]
            val on = when (cmd) {
                "on", "own", "an" -> true
                "off", "of" -> false
                else -> return null
            }
            if (i + 2 < words.size) return null // harus diakhiri on/off
            val one = words[i - 1]
            val two = if (i >= 2) words[i - 2] + words[i - 1] else one
            val ok = listOf(one, two).any { cand ->
                listOf("imki", "inky", "inkey", "imke", "inke", "ingki", "emki", "imkey").any { lev(cand, it) <= 1 }
            }
            return if (ok) on else null
        }

        private fun lev(a: String, b: String): Int {
            val dp = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                var prev = dp[0]
                dp[0] = i
                for (j in 1..b.length) {
                    val tmp = dp[j]
                    dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                    prev = tmp
                }
            }
            return dp[b.length]
        }
    }
}
