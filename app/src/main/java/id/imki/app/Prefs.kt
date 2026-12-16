package id.imki.app

import android.content.Context

/** Semua pengaturan IMKI, disimpan lokal di HP. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("imki", Context.MODE_PRIVATE)

    private fun str(k: String, def: String) = sp.getString(k, def)?.ifBlank { def } ?: def
    private fun put(k: String, v: String) = sp.edit().putString(k, v.trim()).apply()
    private fun bool(k: String, def: Boolean) = sp.getBoolean(k, def)
    private fun put(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    var geminiKey: String
        get() = sp.getString("gemini_key", "") ?: ""
        set(v) = put("gemini_key", v)
    var geminiModel: String
        get() = str("gemini_model", DEFAULT_GEMINI_MODEL)
        set(v) = put("gemini_model", v)
    var groqKey: String
        get() = sp.getString("groq_key", "") ?: ""
        set(v) = put("groq_key", v)
    var groqModel: String
        get() = str("groq_model", DEFAULT_GROQ_MODEL)
        set(v) = put("groq_model", v)

    // Rewind AI (opsional, key punya pengguna sendiri, gak pernah ikut di APK)
    var rewindKey: String
        get() = sp.getString("rewind_key", "") ?: ""
        set(v) = put("rewind_key", v)
    var rewindModel: String
        get() = str("rewind_model", DEFAULT_REWIND_MODEL)
        set(v) = put("rewind_model", v)
    var rewindImageModel: String
        get() = str("rewind_image_model", "black-forest-labs/flux.2-klein-4b")
        set(v) = put("rewind_image_model", v)
    /** Pakai Rewind duluan buat ngobrol (sebelum Gemini/Groq). */
    var rewindChatFirst: Boolean
        get() = bool("rewind_chat_first", false)
        set(v) = put("rewind_chat_first", v)
    var rewindImages: Boolean
        get() = bool("rewind_images", true)
        set(v) = put("rewind_images", v)
    var rewindVideo: Boolean
        get() = bool("rewind_video", false)
        set(v) = put("rewind_video", v)
    var rewindStudent: Boolean
        get() = bool("rewind_student", true)
        set(v) = put("rewind_student", v)
    /** Saklar utama: semua fitur (chat, Mahasiswa, gambar, video) pakai Rewind duluan. */
    var rewindAll: Boolean
        get() = bool("rewind_all", true)
        set(v) = put("rewind_all", v)
    /** Model khusus Mahasiswa (kosong = sama kayak model chat). */
    var rewindStudentModel: String
        get() = sp.getString("rewind_student_model", "") ?: ""
        set(v) = put("rewind_student_model", v)

    /** Fitur ini pakai Rewind duluan? [feature]: chat, student, image, video. */
    fun rewindFor(feature: String): Boolean = rewindKey.isNotBlank() && (rewindAll || when (feature) {
        FEATURE_CHAT -> rewindChatFirst
        FEATURE_STUDENT -> rewindStudent
        FEATURE_IMAGE -> rewindImages
        FEATURE_VIDEO -> rewindVideo
        else -> false
    })

    fun rewindModelFor(feature: String): String =
        if (feature == FEATURE_STUDENT) rewindStudentModel.ifBlank { rewindModel } else rewindModel

    /** Cara IMKI manggil pengguna. */
    var userCall: String
        get() = str("user_call", "Kak")
        set(v) = put("user_call", v)

    /** Kode bahasa BCP-47, misal "id-ID", "en-US". */
    var language: String
        get() = str("language", "id-ID")
        set(v) = put("language", v)

    /** Nama voice TTS yang dipilih (kosong = otomatis pilih suara cewek terbaik). */
    var voiceName: String
        get() = sp.getString("voice_name", "") ?: ""
        set(v) = put("voice_name", v)
    /** Gaya suara: "imut", "lembut", "normal". */
    var voiceStyle: String
        get() = str("voice_style", "imut")
        set(v) = put("voice_style", v)

    fun applyVoiceStyle(style: String) {
        voiceStyle = style
        val (rate, pitch) = VOICE_STYLES[style] ?: VOICE_STYLES.getValue("imut")
        speechRate = rate
        speechPitch = pitch
    }

    var speechRate: Float
        get() = sp.getFloat("speech_rate", 1.05f)
        set(v) = sp.edit().putFloat("speech_rate", v).apply()
    var speechPitch: Float
        get() = sp.getFloat("speech_pitch", 1.32f)
        set(v) = sp.edit().putFloat("speech_pitch", v).apply()

    /** Jawaban dibacakan pakai suara. */
    var voiceReply: Boolean
        get() = bool("voice_reply", true)
        set(v) = put("voice_reply", v)
    /** Abis IMKI ngomong, otomatis dengerin lagi. */
    var conversationMode: Boolean
        get() = bool("conv_mode", false)
        set(v) = put("conv_mode", v)
    var preferOfflineStt: Boolean
        get() = bool("prefer_offline_stt", false)
        set(v) = put("prefer_offline_stt", v)

    /** Bola IMKI melayang di layar. */
    var bubbleEnabled: Boolean
        get() = bool("bubble", true)
        set(v) = put("bubble", v)
    /** Dengerin "IMKI please ON/OFF". */
    var wakeEnabled: Boolean
        get() = bool("wake", false)
        set(v) = put("wake", v)
    /** Pakai AI offline kalau internet mati. */
    var offlineAiEnabled: Boolean
        get() = bool("offline_ai", true)
        set(v) = put("offline_ai", v)

    var bubbleX: Int
        get() = sp.getInt("bx", -1)
        set(v) = sp.edit().putInt("bx", v).apply()
    var bubbleY: Int
        get() = sp.getInt("by", 300)
        set(v) = sp.edit().putInt("by", v).apply()

    var notes: List<String>
        get() = (sp.getString("notes", "") ?: "").split("\u0001").filter { it.isNotBlank() }
        set(v) = sp.edit().putString("notes", v.joinToString("\u0001")).apply()

    var currentChatId: String
        get() = sp.getString("current_chat", "") ?: ""
        set(v) = sp.edit().putString("current_chat", v).apply()

    /** Key yang dipakai: punya pengguna sendiri, kalau kosong pakai key bawaan aplikasi. */
    val effectiveGeminiKey: String get() = geminiKey.ifBlank { BuiltinKeys.gemini }
    val effectiveGroqKey: String get() = groqKey.ifBlank { BuiltinKeys.groq }
    val usingBuiltinKey: Boolean get() = geminiKey.isBlank() && groqKey.isBlank() && hasCloudKey

    val hasCloudKey: Boolean get() = effectiveGeminiKey.isNotBlank() || effectiveGroqKey.isNotBlank() || rewindKey.isNotBlank()

    companion object {
        /** gaya -> (kecepatan, nada). Nada tinggi + sedikit cepat = kesan imut & ceria. */
        val VOICE_STYLES = linkedMapOf(
            "imut" to (1.06f to 1.32f),
            "lembut" to (0.96f to 1.14f),
            "normal" to (1.0f to 1.0f),
        )

        const val DEFAULT_GEMINI_MODEL = "gemini-flash-latest"
        const val FALLBACK_GEMINI_MODEL = "gemini-flash-lite-latest"
        const val DEFAULT_GROQ_MODEL = "openai/gpt-oss-120b"
        const val FALLBACK_GROQ_MODEL = "llama-3.3-70b-versatile"
        const val DEFAULT_REWIND_MODEL = "qwen/qwen3.5-9b"

        const val FEATURE_CHAT = "chat"
        const val FEATURE_STUDENT = "student"
        const val FEATURE_IMAGE = "image"
        const val FEATURE_VIDEO = "video"
    }
}

/** Key bawaan, ditanam waktu build dari GitHub Secret (gak ada di kode). */
object BuiltinKeys {
    private fun decode(s: String): String = if (s.isEmpty()) "" else
        String(s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()).reversed()

    val gemini: String by lazy { decode(BuildConfig.BUILTIN_GEMINI) }
    val groq: String by lazy { decode(BuildConfig.BUILTIN_GROQ) }
}
