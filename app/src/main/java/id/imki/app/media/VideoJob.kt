package id.imki.app.media

import androidx.media3.common.util.UnstableApi
import id.imki.app.Imki
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Pembuatan video yang lagi jalan (tetap jalan walau layar ditutup). */
@UnstableApi
object VideoJob {
    val running = MutableStateFlow(false)
    val status = MutableStateFlow("")
    val progress = MutableStateFlow(0f)
    val result = MutableStateFlow<File?>(null)
    val error = MutableStateFlow<String?>(null)
    val prefill = MutableStateFlow<String?>(null)
    private var job: Job? = null

    fun start(idea: String, style: String, ratio: String, seconds: Int, captions: Boolean) {
        if (running.value) return
        running.value = true; error.value = null; result.value = null; progress.value = 0f
        job = Imki.scope.launch {
            try {
                result.value = VideoGen.make(Imki.app, idea, style, ratio, seconds, captions, { status.value = it }, { progress.value = it })
            } catch (e: CancellationException) {
                status.value = "Dibatalkan"
            } catch (e: Throwable) {
                error.value = e.message ?: "Gagal bikin video"
            } finally { running.value = false }
        }
    }

    fun cancel() { job?.cancel(); running.value = false }
}
