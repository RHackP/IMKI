package id.imki.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Telinga IMKI: SpeechRecognizer bawaan Android.
 * - Online: pakai pengenalan suara Google biasa.
 * - Offline: pakai recognizer on-device (Android 12+) atau minta mode offline,
 *   asal paket bahasa Indonesia offline sudah didownload.
 */
class Listener(private val context: Context, private val cb: Callback) {

    interface Callback {
        fun onListening()
        fun onLevel(level: Float)
        fun onPartial(text: String)
        fun onResult(text: String)
        fun onListenError(message: String, silent: Boolean)
    }

    private var recognizer: SpeechRecognizer? = null
    private var usingOnDevice = false
    private var onDeviceBroken = false
    private var lastOffline = false
    private var lang = LANG
    var active = false
        private set

    fun start(offline: Boolean, preferOffline: Boolean, lang: String = LANG) {
        this.lang = lang
        stop()
        lastOffline = offline
        val wantOnDevice = offline && !onDeviceBroken &&
            Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

        if (!wantOnDevice && !SpeechRecognizer.isRecognitionAvailable(context)) {
            cb.onListenError(
                "Pengenalan suara gak tersedia di HP ini. Install/aktifin aplikasi Google dulu ya.",
                false
            )
            return
        }

        usingOnDevice = wantOnDevice
        recognizer = if (wantOnDevice && Build.VERSION.SDK_INT >= 31) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer?.setRecognitionListener(listener)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            if (offline || preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        active = true
        try {
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            active = false
            cb.onListenError("Mic gagal dibuka: ${e.message}", false)
        }
    }

    fun stop() {
        active = false
        recognizer?.let {
            try { it.cancel() } catch (_: Exception) {}
            try { it.destroy() } catch (_: Exception) {}
        }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = cb.onListening()
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) = cb.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!t.isNullOrBlank()) cb.onPartial(t)
        }

        override fun onResults(results: Bundle?) {
            active = false
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (t.isNullOrBlank()) cb.onListenError("Gak kedengeran, coba lagi.", true)
            else cb.onResult(t)
        }

        override fun onError(error: Int) {
            active = false
            // Recognizer on-device gak dukung bahasa ini -> balik ke recognizer biasa (mode offline)
            if (usingOnDevice && (error == 12 || error == 13 || error == SpeechRecognizer.ERROR_CLIENT ||
                    error == SpeechRecognizer.ERROR_SERVER)
            ) {
                onDeviceBroken = true
                start(lastOffline, true, lang)
                return
            }
            val (msg, silent) = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    "Gak kedengeran apa-apa." to true
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                    (if (lastOffline) "Lagi offline dan paket pengenalan suara offline buat bahasa ini belum ada. " +
                        "Download dulu di Pengaturan > Suara."
                    else "Koneksi buat pengenalan suara bermasalah, coba lagi.") to false
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    "Izin mikrofon belum dikasih." to false
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    "Mic lagi dipakai aplikasi lain." to false
                12, 13 -> "Bahasa ini belum tersedia buat pengenalan suara offline. Download paketnya dulu di Pengaturan > Suara." to false
                else -> "Pengenalan suara error (kode $error)." to false
            }
            cb.onListenError(msg, silent)
        }
    }

    companion object {
        const val LANG = "id-ID"
        private var downloader: SpeechRecognizer? = null

        /** Android 13+: minta HP download model suara offline Bahasa Indonesia. */
        fun triggerOfflineDownload(context: Context, lang: String = LANG): Boolean {
            if (Build.VERSION.SDK_INT < 33) return false
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return false
            return try {
                downloader?.destroy()
                val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context.applicationContext)
                downloader = r
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                r.triggerModelDownload(i)
                true
            } catch (e: Exception) {
                false
            }
        }
    }
}
