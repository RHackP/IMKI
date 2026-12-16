package id.imki.app

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Suara IMKI pakai mesin TTS di HP (Google Speech Services paling natural).
 * IMKI otomatis milih suara cewek terbaik buat bahasa yang dipilih:
 * - online: suara "network" (lebih natural)
 * - offline: suara lokal di HP
 */
class Speaker(context: Context, private val prefs: Prefs) : TextToSpeech.OnInitListener {

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val tts: TextToSpeech = run {
        val google = "com.google.android.tts"
        val hasGoogle = try {
            app.packageManager.getPackageInfo(google, 0); true
        } catch (e: Exception) {
            false
        }
        if (hasGoogle) TextToSpeech(app, this, google) else TextToSpeech(app, this)
    }
    private var pending: Pair<String, (() -> Unit)?>? = null
    private var lastId = ""
    private var onDone: (() -> Unit)? = null

    var ready = false
        private set
    var speaking = false
        private set
    var onSpeakingChanged: ((Boolean) -> Unit)? = null

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                main.post { speaking = true; onSpeakingChanged?.invoke(true) }
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId?.startsWith("s") == true) main.post { streamDone() }
                else if (utteranceId == lastId) main.post { finish() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == lastId) main.post { finish() }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId?.startsWith("s") == true) main.post { streamDone() }
                else if (utteranceId == lastId) main.post { finish() }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                main.post { finish() }
            }
        })
        ready = true
        pending?.let { pending = null; speak(it.first, it.second) }
    }

    private fun finish() {
        if (!speaking && onDone == null) return
        speaking = false
        onSpeakingChanged?.invoke(false)
        val cb = onDone
        onDone = null
        cb?.invoke()
    }

    /** Semua suara buat bahasa tertentu (buat dipilih di pengaturan). */
    fun voicesFor(langCode: String): List<Voice> {
        if (!ready) return emptyList()
        val loc = Locale.forLanguageTag(langCode)
        return try {
            tts.voices.orEmpty()
                .filter { it.locale.language == loc.language && (loc.country.isEmpty() || it.locale.country == loc.country) }
                .filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                .sortedWith(compareByDescending<Voice> { femaleScore(it) }.thenByDescending { it.quality })
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun femaleScore(v: Voice): Int {
        val n = v.name.lowercase()
        return when {
            "female" in n -> 10
            FEMALE_HINTS.any { n.contains(it) } -> 8
            "male" in n -> -5
            else -> 0
        }
    }

    private fun pickVoice(): Voice? {
        val lang = prefs.language
        val all = voicesFor(lang)
        if (all.isEmpty()) return null
        val online = Net.isOnline(app)
        val usable = all.filter { online || !it.isNetworkConnectionRequired }
        prefs.voiceName.takeIf { it.isNotBlank() }?.let { name ->
            usable.firstOrNull { it.name == name }?.let { return it }
            // Suara pilihan butuh internet tapi lagi offline: cari versi lokal dengan "orang" yang sama.
            val base = name.substringBeforeLast('-')
            usable.firstOrNull { it.name.startsWith(base) }?.let { return it }
        }
        return usable.sortedWith(
            compareByDescending<Voice> { femaleScore(it) }
                .thenByDescending { if (online && it.isNetworkConnectionRequired) 1 else 0 }
                .thenByDescending { it.quality }
        ).firstOrNull()
    }

    fun speak(text: String, onFinished: (() -> Unit)? = null) {
        val clean = cleanForSpeech(text)
        if (clean.isBlank()) {
            onFinished?.invoke(); return
        }
        if (!ready) {
            pending = clean to onFinished; return
        }
        tts.stop()
        onDone = onFinished
        val voice = pickVoice()
        if (voice != null) tts.voice = voice else tts.language = Locale.forLanguageTag(prefs.language)
        tts.setSpeechRate(prefs.speechRate)
        tts.setPitch(prefs.speechPitch)
        val chunks = splitChunks(clean, 3000)
        val stamp = System.currentTimeMillis()
        chunks.forEachIndexed { i, chunk ->
            val id = "u$stamp-$i"
            if (i == chunks.lastIndex) lastId = id
            tts.speak(chunk, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, Bundle(), id)
        }
    }

    // ---------------- ngomong sambil jawaban masih ditulis (streaming)

    private var streamOpen = false
    private var outstanding = 0
    private var streamSeq = 0

    private fun streamDone() {
        if (outstanding > 0) outstanding--
        if (!streamOpen && outstanding == 0) finish()
    }

    fun streamStart(onFinished: (() -> Unit)? = null) {
        if (ready) tts.stop()
        onDone = onFinished
        streamOpen = true
        outstanding = 0
        if (!ready) return
        val voice = pickVoice()
        if (voice != null) tts.voice = voice else tts.language = Locale.forLanguageTag(prefs.language)
        tts.setSpeechRate(prefs.speechRate)
        tts.setPitch(prefs.speechPitch)
    }

    fun streamAdd(text: String) {
        if (!streamOpen || !ready) return
        val clean = cleanForSpeech(text)
        if (clean.isBlank()) return
        splitChunks(clean, 3000).forEach { chunk ->
            outstanding++
            tts.speak(chunk, TextToSpeech.QUEUE_ADD, Bundle(), "s${streamSeq++}")
        }
    }

    fun streamEnd() {
        if (!streamOpen) return
        streamOpen = false
        if (outstanding == 0) finish()
    }

    fun preview(voiceName: String, sample: String) {
        if (!ready) return
        tts.stop()
        tts.voices.orEmpty().firstOrNull { it.name == voiceName }?.let { tts.voice = it }
        tts.setSpeechRate(prefs.speechRate)
        tts.setPitch(prefs.speechPitch)
        lastId = "preview"
        tts.speak(cleanForSpeech(sample), TextToSpeech.QUEUE_FLUSH, Bundle(), "preview")
    }

    fun stop() {
        onDone = null
        streamOpen = false
        outstanding = 0
        if (ready) tts.stop()
        if (speaking) {
            speaking = false
            onSpeakingChanged?.invoke(false)
        }
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }

    companion object {
        // Kode suara cewek yang umum di Google TTS.
        private val FEMALE_HINTS = listOf(
            "-sfg", "-tpf", "-tpc", "-iol", "-idc", "-dfz", "-ide", "-cfn", "-cmn-", "-gba", "-fra", "-frb",
            "-iog", "-itb", "-jab", "-htm", "-ism", "-eea", "-eec", "-dea", "-deb", "-ita", "-sfb", "-bmg", "-msa",
        )

        fun cleanForSpeech(s: String): String = s
            .replace(Regex("\\bIMKI\\b"), "Imki") // dibaca "imki", bukan dieja
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .lines().filterNot { it.trim().startsWith("|") }.joinToString("\n") // tabel gak dibacain
            .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[*_#`>~|]"), "")
            .replace(Regex("[\\p{So}\\p{Cn}]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        private fun splitChunks(s: String, max: Int): List<String> {
            if (s.length <= max) return listOf(s)
            val out = mutableListOf<String>()
            var rest = s
            while (rest.length > max) {
                var cut = rest.lastIndexOf(". ", max)
                if (cut < max / 2) cut = rest.lastIndexOf(' ', max)
                if (cut <= 0) cut = max - 1
                out += rest.substring(0, cut + 1)
                rest = rest.substring(cut + 1)
            }
            if (rest.isNotBlank()) out += rest
            return out
        }
    }
}
