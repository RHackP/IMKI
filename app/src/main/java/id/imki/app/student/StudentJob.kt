package id.imki.app.student

import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import id.imki.app.Imki
import id.imki.app.ImkiService
import id.imki.app.MainActivity
import id.imki.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.coroutineContext

/** Satu-satunya pekerjaan Mode Mahasiswa yang lagi jalan (tetap jalan walau layar ditutup). */
object StudentJob {
    val running = MutableStateFlow(false)
    val status = MutableStateFlow("")
    val progress = MutableStateFlow(0f)
    val steps = MutableStateFlow<List<String>>(emptyList())
    val result = MutableStateFlow<StudentResult?>(null)
    val error = MutableStateFlow<String?>(null)
    /** Isi awal dari chat ("buatin makalah tentang …"). */
    val prefill = MutableStateFlow<Pair<DocType, String>?>(null)

    private var job: Job? = null

    fun start(req: StudentRequest) {
        if (running.value) return
        running.value = true; error.value = null; result.value = null
        progress.value = 0f; steps.value = emptyList(); status.value = "Mulai…"
        job = Imki.scope.launch(Dispatchers.IO) {
            val ctx = coroutineContext
            try {
                val r = StudentWriter(Imki.app, Imki.prefs).run(
                    req,
                    onStatus = { s ->
                        if (!ctx.isActive) throw CancellationException()
                        status.value = s
                        if (steps.value.lastOrNull() != s && !s.contains("kata)") && !s.contains("antre")) steps.value = (steps.value + s).takeLast(12)
                    },
                    onProgress = { progress.value = it },
                )
                result.value = r
                notifyDone("${r.type.label} selesai", r.title)
            } catch (e: CancellationException) {
                status.value = "Dibatalkan"
            } catch (e: Throwable) {
                error.value = e.message ?: "Ada yang gagal, coba lagi."
                notifyDone("Mode Mahasiswa gagal", error.value!!)
            } finally {
                running.value = false
            }
        }
    }

    fun cancel() { job?.cancel(); running.value = false; status.value = "Dibatalkan" }

    private fun notifyDone(title: String, text: String) {
        if (MainActivity.visible) return
        val ctx = Imki.app
        val pi = PendingIntent.getActivity(
            ctx, 41, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_ACTION, "student")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, ImkiService.CHANNEL)
            .setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(text)
            .setContentIntent(pi).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(4102, n) }
    }
}
