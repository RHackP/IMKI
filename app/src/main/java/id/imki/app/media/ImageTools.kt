package id.imki.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import id.imki.app.CloudAi
import id.imki.app.ImageGen
import id.imki.app.Imki
import id.imki.app.Msg
import java.io.File
import java.util.UUID

object ImageTools {

    val STYLES = linkedMapOf(
        "Bebas" to "",
        "Realistis" to "photorealistic, natural lighting, highly detailed, 50mm photo",
        "Anime" to "anime style, clean line art, vibrant colors",
        "3D lucu" to "cute 3D render, soft lighting, pastel colors, pixar-like",
        "Ilustrasi" to "flat vector illustration, clean shapes, modern",
        "Minimalis" to "minimalist, simple composition, lots of negative space, soft palette",
        "Lukisan" to "oil painting, visible brush strokes, artistic",
        "Cyberpunk" to "cyberpunk, neon lights, futuristic city, cinematic",
    )

    /** label to (w, h) — gratisan maks ±768x768 piksel. */
    val RATIOS = linkedMapOf(
        "1:1" to (768 to 768), "3:4" to (624 to 832), "4:3" to (832 to 624), "9:16" to (576 to 1024), "16:9" to (1024 to 576),
    )

    fun dir(context: Context) = File(context.filesDir, "images").apply { mkdirs() }

    fun newFile(context: Context, ext: String) = File(dir(context), "imki_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}.$ext")

    fun save(context: Context, bmp: Bitmap, png: Boolean): File {
        val f = newFile(context, if (png) "png" else "jpg")
        f.outputStream().use { bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (png) 100 else 92, it) }
        return f
    }

    fun load(path: String, maxSide: Int = 2048): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > maxSide) s *= 2
        val b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s; inMutable = true }) ?: return null
        return b.copy(Bitmap.Config.ARGB_8888, true)
    }

    /** Ubah permintaan (bahasa apa aja) jadi prompt Inggris yang detail. Tanpa key: dipakai apa adanya. */
    fun enhance(prompt: String, style: String): String {
        val suffix = STYLES[style].orEmpty()
        if (!Imki.prefs.hasCloudKey) return listOf(prompt, suffix).filter { it.isNotBlank() }.joinToString(", ")
        return runCatching {
            val r = CloudAi(Imki.prefs).ask(feature = id.imki.app.Prefs.FEATURE_IMAGE, system =
                "You write prompts for an image generator. Reply with ONE English prompt only, max 60 words, no quotes, no explanation. " +
                    "Describe subject, setting, composition, lighting and style concretely. Never add text/letters unless asked.",
                history = listOf(Msg(fromUser = true, text = "Request: $prompt" + if (suffix.isNotBlank()) "\nStyle: $suffix" else "")),
            )
            r.text.trim().trim('"').lines().first { it.isNotBlank() }.take(700)
        }.getOrElse { listOf(prompt, suffix).filter { it.isNotBlank() }.joinToString(", ") }
    }

    fun generate(context: Context, prompt: String, style: String, ratio: String, onStatus: (String) -> Unit): File {
        onStatus("Nyusun ide gambarnya…")
        val p = enhance(prompt, style)
        val (w, h) = RATIOS[ratio] ?: (768 to 768)
        return draw(p, w, h, newFile(context, "jpg"), onStatus)
    }

    /**
     * Gambar dari prompt Inggris yang udah jadi. Rewind duluan kalau dinyalain buat gambar, kalau gagal
     * pindah ke layanan gratis. Hasil selalu PNG/JPEG (biar aman dipakai di PPT/video).
     */
    fun draw(prompt: String, w: Int, h: Int, out: File, onStatus: (String) -> Unit = {}, seed: Int = (1..999_999).random()): File {
        val prefs = Imki.prefs
        if (prefs.rewindFor(id.imki.app.Prefs.FEATURE_IMAGE)) {
            onStatus("Lagi ngegambar pakai Rewind…")
            val big = 1024f / maxOf(w, h)
            val rw = ((w * big).toInt() / 64) * 64; val rh = ((h * big).toInt() / 64) * 64
            val tmp = File(out.parentFile, out.nameWithoutExtension + ".rw")
            runCatching { return normalize(id.imki.app.Rewind.image(prefs.rewindKey, prefs.rewindImageModel, prompt, rw, rh, tmp), out) }
                .onFailure { tmp.delete(); onStatus("Rewind gagal (${it.message}), pindah ke layanan gratis…") }
        }
        onStatus("Lagi ngegambar…")
        val s = minOf(1f, 1024f / maxOf(w, h))
        val tmp = File(out.parentFile, out.nameWithoutExtension + ".dl")
        ImageGen.generate(prompt, tmp, (w * s).toInt(), (h * s).toInt(), seed) { sec -> onStatus("Antre layanan gambar gratis… $sec dtk") }
        return normalize(tmp, out)
    }

    /** Ubah WebP/format lain jadi JPEG (PNG/JPEG dibiarkan). */
    private fun normalize(src: File, out: File): File {
        val head = src.inputStream().use { i -> ByteArray(4).also { i.read(it) } }
        val png = head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte()
        val jpg = head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()
        val target = File(out.parentFile, out.nameWithoutExtension + if (png) ".png" else ".jpg")
        if (png || jpg) { src.copyTo(target, overwrite = true); src.delete(); return target }
        val bmp = BitmapFactory.decodeFile(src.path) ?: throw java.io.IOException("Format gambar dari Rewind gak kebaca")
        target.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle(); src.delete()
        return target
    }
}
