package id.imki.app.media

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File

data class VideoEdit(
    val startMs: Long = 0,
    val endMs: Long = Long.MIN_VALUE, // MIN = sampai akhir
    val mute: Boolean = false,
    val rotation: Int = 0,
    val height: Int = 0, // 0 = asli, 720, 480
    val brightness: Float = 0f, // -1..1
    val contrast: Float = 0f, // -1..1
    val saturation: Float = 0f, // -1..1
    val grayscale: Boolean = false,
)

/** Edit video di HP pakai Media3 Transformer (potong, bisukan, putar, kecilkan, warna). */
@UnstableApi
object VideoOps {

    private var current: Transformer? = null

    fun export(
        context: Context, uri: Uri, e: VideoEdit, out: File,
        onProgress: (Int) -> Unit, onDone: (File) -> Unit, onError: (String) -> Unit,
    ) {
        val main = Handler(Looper.getMainLooper())
        main.post {
            val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(e.startMs)
                .apply { if (e.endMs != Long.MIN_VALUE) setEndPositionMs(e.endMs) }.build()
            val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()
            val fx = mutableListOf<Effect>()
            if (e.rotation != 0) fx += ScaleAndRotateTransformation.Builder().setRotationDegrees(-e.rotation.toFloat()).build()
            if (e.height > 0) fx += Presentation.createForHeight(e.height)
            if (e.brightness != 0f) fx += Brightness(e.brightness * 0.5f)
            if (e.contrast != 0f) fx += Contrast(e.contrast * 0.6f)
            if (e.saturation != 0f) fx += HslAdjustment.Builder().adjustSaturation(e.saturation * 60f).build()
            if (e.grayscale) fx += RgbFilter.createGrayscaleFilter()
            val edited = EditedMediaItem.Builder(item).setRemoveAudio(e.mute).setEffects(Effects(listOf(), fx)).build()
            val t = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        current = null; onDone(out)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        current = null; onError(exportException.message ?: "Gagal ngedit video")
                    }
                }).build()
            current = t
            out.parentFile?.mkdirs(); out.delete()
            t.start(edited, out.absolutePath)
            val holder = ProgressHolder()
            main.post(object : Runnable {
                override fun run() {
                    val tr = current ?: return
                    if (tr.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                    main.postDelayed(this, 400)
                }
            })
        }
    }

    fun cancel() { Handler(Looper.getMainLooper()).post { current?.cancel(); current = null } }
}
