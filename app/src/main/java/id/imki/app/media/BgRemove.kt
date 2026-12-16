package id.imki.app.media

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Hapus background di HP (ML Kit Subject Segmentation, jalan offline setelah modelnya terunduh sekali).
 * Hasilnya masker 0..1 per piksel (halus di tepi rambut dll.), bisa dirapikan manual pakai kuas.
 */
object BgRemove {

    private val client by lazy {
        SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build())
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(it) }
    }

    /** Pastikan model sudah ada (download lewat Google Play services kalau belum). */
    suspend fun ensureModel(context: Context, onStatus: (String) -> Unit) {
        val mi = ModuleInstall.getClient(context)
        val ok = runCatching { mi.areModulesAvailable(client).await().areModulesAvailable() }.getOrDefault(false)
        if (ok) return
        onStatus("Download model hapus background (sekali aja)…")
        withTimeout(180_000) { mi.installModules(ModuleInstallRequest.newBuilder().addApi(client).build()).await() }
    }

    /** Masker kepercayaan subjek (0..1), ukurannya sama dengan [bmp]. */
    suspend fun mask(context: Context, bmp: Bitmap, onStatus: (String) -> Unit = {}): FloatArray {
        ensureModel(context, onStatus)
        onStatus("Misahin objek dari background…")
        var last: Exception? = null
        repeat(4) { attempt ->
            try {
                val r = client.process(InputImage.fromBitmap(bmp, 0)).await()
                val buf = r.foregroundConfidenceMask ?: throw IllegalStateException("Objek utama gak ketemu di foto ini")
                buf.rewind()
                val out = FloatArray(bmp.width * bmp.height)
                buf.get(out, 0, minOf(out.size, buf.remaining()))
                return out
            } catch (e: Exception) {
                last = e
                // model kadang masih disiapkan
                if (e.message?.contains("download", true) == true || e.message?.contains("waiting", true) == true) {
                    onStatus("Nunggu model siap…"); kotlinx.coroutines.delay(3000L * (attempt + 1))
                } else throw e
            }
        }
        throw last ?: IllegalStateException("Gagal hapus background")
    }

    /** Rapikan tepi: buang noise kecil & haluskan transisi. */
    fun refine(mask: FloatArray, w: Int, h: Int, feather: Int = 1): FloatArray {
        val m = FloatArray(mask.size) { i ->
            val v = mask[i]
            // kontras di tengah biar tepi tegas tapi rambut tetap halus
            ((v - 0.15f) / 0.7f).coerceIn(0f, 1f)
        }
        if (feather <= 0) return m
        val out = FloatArray(m.size)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f; var n = 0
            for (dy in -feather..feather) for (dx in -feather..feather) {
                val xx = x + dx; val yy = y + dy
                if (xx in 0 until w && yy in 0 until h) { s += m[yy * w + xx]; n++ }
            }
            out[y * w + x] = s / n
        }
        return out
    }

    /**
     * Gabung foto + masker jadi hasil. [bg]: null = transparan, atau warna ARGB, atau [blurred] (foto blur).
     */
    fun compose(src: Bitmap, mask: FloatArray, bg: Int?, blurred: Bitmap? = null): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        val bgPx = blurred?.let { b -> IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) } }
        for (i in px.indices) {
            val a = mask[i].coerceIn(0f, 1f)
            val c = px[i]
            px[i] = when {
                bgPx != null -> blend(c, bgPx[i], a)
                bg != null -> blend(c, bg, a)
                else -> (((a * 255).toInt()) shl 24) or (c and 0xFFFFFF)
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun blend(fg: Int, bg: Int, a: Float): Int {
        fun ch(s: Int) = (((fg shr s) and 255) * a + ((bg shr s) and 255) * (1 - a)).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Blur cepat (perkecil lalu perbesar). */
    fun blur(src: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(src, maxOf(1, src.width / 24), maxOf(1, src.height / 24), true)
        return Bitmap.createScaledBitmap(small, src.width, src.height, true)
    }
}
