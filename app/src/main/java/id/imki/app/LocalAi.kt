package id.imki.app

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import java.io.File

/** Model AI offline yang bisa dipakai IMKI. */
data class OfflineModel(
    val id: String,
    val label: String,
    val sizeLabel: String,
    val url: String,
    val minRamGb: Double,
) {
    val fileName: String get() = url.substringAfterLast('/')
}

/**
 * AI offline di HP (tanpa internet), jalan pakai MediaPipe LLM Inference.
 * IMKI milih sendiri model yang cocok dari spesifikasi HP, lalu download sekali.
 */
class LocalAi(private val context: Context) {

    private var llm: LlmInference? = null
    private var loadedPath: String? = null

    val models = listOf(
        OfflineModel(
            "qwen1.5b", "IMKI Offline Pintar (Qwen2.5 1.5B)", "± 1,6 GB",
            "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            5.3
        ),
        OfflineModel(
            "qwen0.5b", "IMKI Offline Ringan (Qwen2.5 0.5B)", "± 550 MB",
            "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
            2.5
        ),
    )

    private val dir: File get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "models").apply { mkdirs() }
    private val dm get() = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val sp get() = context.getSharedPreferences("imki_models", Context.MODE_PRIVATE)

    fun fileFor(m: OfflineModel) = File(dir, m.fileName)

    /** Model yang IMKI rekomendasikan buat HP ini. */
    fun recommended(info: DeviceInfo): OfflineModel? {
        if (!info.abi.contains("arm64")) return null
        val needSpace = 2.2
        return when {
            info.ramGb >= models[0].minRamGb && info.freeStorageGb >= needSpace -> models[0]
            info.ramGb >= models[1].minRamGb && info.freeStorageGb >= 0.8 -> models[1]
            else -> null
        }
    }

    fun installed(): OfflineModel? = models.firstOrNull { isReady(it) }

    fun isReady(m: OfflineModel): Boolean {
        val f = fileFor(m)
        return f.exists() && f.length() > 50_000_000 && downloadId(m) == null
    }

    fun isReady(): Boolean = installed() != null

    private fun downloadId(m: OfflineModel): Long? {
        val id = sp.getLong("dl_${m.id}", -1)
        if (id < 0) return null
        val st = status(m)
        if (st == null || st.done || st.failed) {
            if (st?.failed == true) fileFor(m).delete()
            sp.edit().remove("dl_${m.id}").apply()
            return null
        }
        return id
    }

    fun startDownload(m: OfflineModel) {
        val f = fileFor(m)
        if (f.exists()) f.delete()
        val req = DownloadManager.Request(Uri.parse(m.url))
            .setTitle("IMKI: ${m.label}")
            .setDescription("Download AI offline (${m.sizeLabel})")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(f))
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        val id = dm.enqueue(req)
        sp.edit().putLong("dl_${m.id}", id).apply()
    }

    data class Status(val downloaded: Long, val total: Long, val done: Boolean, val failed: Boolean) {
        val percent: Int get() = if (total > 0) (downloaded * 100 / total).toInt() else 0
    }

    fun status(m: OfflineModel): Status? {
        val id = sp.getLong("dl_${m.id}", -1)
        if (id < 0) return null
        dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (!c.moveToFirst()) return null
            val st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return Status(done, total, st == DownloadManager.STATUS_SUCCESSFUL, st == DownloadManager.STATUS_FAILED)
        }
        return null
    }

    fun isDownloading(m: OfflineModel): Boolean {
        val s = status(m) ?: return false
        return !s.done && !s.failed
    }

    fun cancel(m: OfflineModel) {
        val id = sp.getLong("dl_${m.id}", -1)
        if (id >= 0) dm.remove(id)
        sp.edit().remove("dl_${m.id}").apply()
        fileFor(m).delete()
    }

    fun delete(m: OfflineModel) {
        close()
        cancel(m)
    }

    @Synchronized
    fun close() {
        try { llm?.close() } catch (_: Exception) {}
        llm = null
        loadedPath = null
    }

    /** Jawab pakai AI offline. Blocking; panggil dari background thread. */
    @Synchronized
    fun ask(system: String, history: List<Msg>): String {
        val m = installed() ?: throw AiException("AI offline belum didownload")
        val path = fileFor(m).absolutePath
        if (llm == null || loadedPath != path) {
            close()
            val opts = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(path)
                .setMaxTokens(1280)
                .setMaxTopK(40)
                .build()
            llm = LlmInference.createFromOptions(context, opts)
            loadedPath = path
        }
        // Konteks model offline terbatas, jadi cuma bawa beberapa pesan terakhir.
        val sb = StringBuilder()
        sb.append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
        var budget = 2400
        val recent = mutableListOf<Msg>()
        for (msg in history.asReversed()) {
            val t = msg.text.take(1200)
            if (budget - t.length < 0 && recent.isNotEmpty()) break
            budget -= t.length
            recent.add(0, msg.copy(text = t))
            if (recent.size >= 6) break
        }
        for (msg in recent) {
            sb.append("<|im_start|>").append(if (msg.fromUser) "user" else "assistant").append('\n')
                .append(msg.text).append("<|im_end|>\n")
        }
        sb.append("<|im_start|>assistant\n")
        val out = llm!!.generateResponse(sb.toString())
        return out.replace("<|im_end|>", "").replace("<|endoftext|>", "").trim()
            .ifBlank { throw AiException("AI offline gak ngasih jawaban") }
    }
}
