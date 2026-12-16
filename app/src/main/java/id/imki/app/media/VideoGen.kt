package id.imki.app.media

import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import id.imki.app.CloudAi
import id.imki.app.ImageGen
import id.imki.app.Imki
import id.imki.app.Msg
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Scene(val prompt: String, val caption: String)

/**
 * "Video" gratis: beberapa gambar AI dianimasikan (zoom/geser pelan + transisi gelap) jadi MP4.
 * Objek di gambar gak bergerak beneran — itu butuh layanan AI video berbayar.
 */
@UnstableApi
object VideoGen {

    val RATIOS = linkedMapOf("9:16" to (720 to 1280), "16:9" to (1280 to 720), "1:1" to (720 to 720))
    /** durasi detik -> jumlah adegan */
    val DURATIONS = linkedMapOf(6 to 2, 10 to 3, 15 to 4)

    /** Pecah ide jadi adegan. Dengan AI: adegan yang nyambung jadi cerita. Tanpa key: variasi sudut kamera. */
    fun plan(idea: String, scenes: Int, style: String, captions: Boolean): List<Scene> {
        val suffix = ImageTools.STYLES[style].orEmpty()
        if (Imki.prefs.hasCloudKey) runCatching {
            val r = CloudAi(Imki.prefs).ask(
                "You plan short videos made of still AI images. Reply ONLY JSON: {\"scenes\":[{\"prompt\":\"...\",\"caption\":\"...\"}]}. " +
                    "Each prompt: English, max 45 words, same main subject/character and consistent look across scenes, describe shot type, setting, lighting. No text in image. " +
                    "Caption: very short (max 7 words) in the user's language, or empty.",
                listOf(Msg(fromUser = true, text = "Idea: $idea\nScenes: $scenes\nStyle: ${suffix.ifBlank { "any" }}\nCaptions: ${if (captions) "yes" else "no"}")),
            )
            val t = r.text.replace(Regex("```(json)?"), "")
            val o = JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1))
            val a = o.getJSONArray("scenes")
            val list = (0 until a.length()).map { a.getJSONObject(it) }.map {
                Scene(listOf(it.getString("prompt"), suffix).filter { s -> s.isNotBlank() }.joinToString(", "), if (captions) it.optString("caption") else "")
            }.take(scenes)
            if (list.size == scenes) return list
        }
        val shots = listOf("wide establishing shot", "medium shot", "close-up detail shot", "dramatic angle, golden hour")
        return (0 until scenes).map { i -> Scene(listOf(idea, shots[i % shots.size], suffix).filter { it.isNotBlank() }.joinToString(", "), "") }
    }

    /** Zoom/geser pelan (efek Ken Burns). */
    private class KenBurns(private val durUs: Long, private val index: Int) : MatrixTransformation {
        private var first = -1L
        override fun getMatrix(presentationTimeUs: Long): Matrix {
            if (first < 0 || presentationTimeUs < first) first = presentationTimeUs
            val p = ((presentationTimeUs - first).toFloat() / durUs).coerceIn(0f, 1f)
            val e = p * p * (3 - 2 * p) // halus
            val zoomIn = index % 2 == 0
            val s = if (zoomIn) 1.0f + 0.14f * e else 1.14f - 0.14f * e
            val dir = if (index % 4 < 2) 1f else -1f
            val tx = dir * 0.05f * (e - 0.5f)
            return Matrix().apply { postScale(s, s); postTranslate(tx, 0f) }
        }
    }

    /** Muncul dari gelap & hilang ke gelap di tiap adegan biar transisinya halus. */
    private class Fade(private val durUs: Long, private val fadeUs: Long, private val fadeIn: Boolean, private val fadeOut: Boolean) : RgbMatrix {
        private var first = -1L
        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
            if (first < 0 || presentationTimeUs < first) first = presentationTimeUs
            val t = presentationTimeUs - first
            var k = 1f
            if (fadeIn && t < fadeUs) k = t.toFloat() / fadeUs
            if (fadeOut && t > durUs - fadeUs) k = minOf(k, (durUs - t).toFloat() / fadeUs)
            k = k.coerceIn(0f, 1f)
            // matriks 4x4 kolom-mayor
            return floatArrayOf(k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, 1f)
        }
    }

    private fun caption(text: String, w: Int): OverlayEffect {
        val s = SpannableString(" $text ")
        s.setSpan(ForegroundColorSpan(Color.WHITE), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(BackgroundColorSpan(0x99000000.toInt()), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(AbsoluteSizeSpan((w * 0.055f).toInt()), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(StyleSpan(Typeface.BOLD), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val settings = StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.78f).build()
        return OverlayEffect(ImmutableList.of<androidx.media3.effect.TextureOverlay>(TextOverlay.createStaticTextOverlay(s, settings)))
    }

    /** Gabung gambar jadi MP4 (H.264, 30 fps). Jalan di main thread Media3, ditunggu pakai coroutine. */
    suspend fun render(
        context: Context, images: List<File>, scenes: List<Scene>, w: Int, h: Int, totalSec: Int, out: File,
        onProgress: (Int) -> Unit,
    ): File = suspendCancellableCoroutine { cont ->
        val main = Handler(Looper.getMainLooper())
        main.post {
            val perMs = totalSec * 1000L / images.size
            val durUs = perMs * 1000
            val items = images.mapIndexed { i, f ->
                val fx = mutableListOf<Effect>(
                    Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                    KenBurns(durUs, i),
                    Fade(durUs, 350_000L, fadeIn = true, fadeOut = true),
                )
                scenes.getOrNull(i)?.caption?.takeIf { it.isNotBlank() }?.let { fx += caption(it, w) }
                EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(f)).setImageDurationMs(perMs).build())
                    .setFrameRate(30).setEffects(Effects(listOf(), fx)).build()
            }
            val composition = Composition.Builder(EditedMediaItemSequence.withVideoFrom(items)).build()
            out.parentFile?.mkdirs(); out.delete()
            lateinit var t: Transformer
            var done = false
            t = Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        done = true; if (cont.isActive) cont.resume(out)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        done = true; if (cont.isActive) cont.resumeWithException(IllegalStateException("Gagal nyusun video: ${exportException.message}"))
                    }
                }).build()
            t.start(composition, out.absolutePath)
            val holder = ProgressHolder()
            main.post(object : Runnable {
                override fun run() {
                    if (done) return
                    if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                    main.postDelayed(this, 300)
                }
            })
            cont.invokeOnCancellation { main.post { runCatching { t.cancel() } } }
        }
    }

    /** Semua langkah: rencana -> gambar -> video. */
    suspend fun make(
        context: Context, idea: String, style: String, ratio: String, seconds: Int, captions: Boolean,
        onStatus: (String) -> Unit, onProgress: (Float) -> Unit,
    ): File {
        val prefs = Imki.prefs
        if (prefs.rewindKey.isNotBlank() && prefs.rewindVideo) {
            onStatus("Minta Rewind bikin video AI…"); onProgress(0.05f)
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val prompt = ImageTools.enhance(idea, style)
                    id.imki.app.Rewind.video(prefs.rewindKey, prompt, seconds, ratio, ImageTools.newFile(context, "mp4")) { st -> onStatus(st) }
                }
            }
            r.onSuccess { onProgress(1f); onStatus("Selesai!"); return it }
            onStatus("Rewind gagal (${r.exceptionOrNull()?.message}), pakai cara gratis…")
            kotlinx.coroutines.delay(1500)
        }
        val n = DURATIONS[seconds] ?: 3
        val (w, h) = RATIOS[ratio] ?: (720 to 1280)
        onStatus("Nyusun adegan…"); onProgress(0.03f)
        val scenes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { plan(idea, n, style, captions) }
        // gambar gratisan maks ±768 sisi panjang
        val gw = if (w >= h) 1024 else (1024 * w / h); val gh = if (h >= w) 1024 else (1024 * h / w)
        val imgs = mutableListOf<File>()
        scenes.forEachIndexed { i, s ->
            onStatus("Ngegambar adegan ${i + 1} dari $n…")
            val f = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ImageGen.generate(s.prompt, ImageTools.newFile(context, "jpg"), gw, gh, seed = 1000 + i * 7919) { wait ->
                    onStatus("Adegan ${i + 1} dari $n: antre layanan gambar gratis $wait dtk…")
                }
            }
            imgs += f
            onProgress(0.05f + 0.75f * (i + 1) / n)
        }
        onStatus("Nyusun video…")
        val out = render(context, imgs, scenes, w, h, seconds, ImageTools.newFile(context, "mp4")) { p ->
            onProgress(0.8f + 0.2f * p / 100f)
        }
        imgs.forEach { it.delete() }
        onProgress(1f); onStatus("Selesai!")
        return out
    }
}
