package id.imki.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/** Semua setelan edit foto. Crop dalam pecahan 0..1 dari gambar SETELAH diputar. */
data class PhotoEdit(
    val rotation: Int = 0, // 0, 90, 180, 270
    val flipH: Boolean = false,
    val crop: RectF = RectF(0f, 0f, 1f, 1f),
    val brightness: Float = 0f, // -1..1
    val contrast: Float = 0f, // -1..1
    val saturation: Float = 0f, // -1..1
    val warmth: Float = 0f, // -1..1
    val filter: String = "Asli",
    val text: String = "",
    val textX: Float = 0.5f, val textY: Float = 0.85f, // pecahan
    val textSize: Float = 0.07f, // relatif lebar
    val textColor: Int = 0xFFFFFFFF.toInt(),
    /** Minta dipotong kotak di tengah (dari perintah chat). */
    val squareCrop: Boolean = false,
)

object PhotoOps {

    val FILTERS = listOf("Asli", "Cerah", "Hangat", "Dingin", "Vintage", "Sepia", "Hitam Putih", "Drama", "Pudar")

    private fun filterMatrix(name: String): ColorMatrix = ColorMatrix().apply {
        when (name) {
            "Cerah" -> { set(scaleOffset(1.08f, 18f)); postConcat(sat(1.15f)) }
            "Hangat" -> set(floatArrayOf(1.08f, 0f, 0f, 0f, 12f, 0f, 1.02f, 0f, 0f, 4f, 0f, 0f, 0.9f, 0f, -8f, 0f, 0f, 0f, 1f, 0f))
            "Dingin" -> set(floatArrayOf(0.92f, 0f, 0f, 0f, -6f, 0f, 1.0f, 0f, 0f, 2f, 0f, 0f, 1.1f, 0f, 14f, 0f, 0f, 0f, 1f, 0f))
            "Vintage" -> { set(sat(0.7f)); postConcat(ColorMatrix(floatArrayOf(0.95f, 0.05f, 0f, 0f, 22f, 0.03f, 0.9f, 0.02f, 0f, 14f, 0f, 0.05f, 0.75f, 0f, 10f, 0f, 0f, 0f, 1f, 0f))) }
            "Sepia" -> set(floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            "Hitam Putih" -> { set(sat(0f)); postConcat(contrastM(1.12f)) }
            "Drama" -> { set(contrastM(1.35f)); postConcat(sat(0.85f)) }
            "Pudar" -> { set(contrastM(0.82f)); postConcat(scaleOffset(1f, 18f)); postConcat(sat(0.85f)) }
            else -> reset()
        }
    }

    private fun sat(s: Float) = ColorMatrix().apply { setSaturation(s) }
    private fun scaleOffset(s: Float, o: Float) = ColorMatrix(floatArrayOf(s, 0f, 0f, 0f, o, 0f, s, 0f, 0f, o, 0f, 0f, s, 0f, o, 0f, 0f, 0f, 1f, 0f))
    private fun contrastM(c: Float): ColorMatrix { val t = (1f - c) * 128f; return scaleOffset(c, t) }

    fun colorMatrix(e: PhotoEdit): ColorMatrix {
        val m = filterMatrix(e.filter)
        if (e.saturation != 0f) m.postConcat(sat(1f + e.saturation))
        if (e.contrast != 0f) m.postConcat(contrastM(1f + e.contrast * 0.8f))
        if (e.brightness != 0f) m.postConcat(scaleOffset(1f, e.brightness * 90f))
        if (e.warmth != 0f) {
            val w = e.warmth * 22f
            m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, w, 0f, 1f, 0f, 0f, w * 0.3f, 0f, 0f, 1f, 0f, -w, 0f, 0f, 0f, 1f, 0f)))
        }
        return m
    }

    /** Putar + balik gambar. */
    fun oriented(src: Bitmap, e: PhotoEdit): Bitmap {
        if (e.rotation % 360 == 0 && !e.flipH) return src
        val m = Matrix()
        if (e.flipH) m.postScale(-1f, 1f)
        m.postRotate(e.rotation.toFloat())
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    /** Hasil akhir (dipakai buat pratinjau kecil maupun simpan resolusi penuh). */
    fun render(src: Bitmap, e: PhotoEdit, withCrop: Boolean = true): Bitmap {
        val o = oriented(src, e)
        val c = if (withCrop) e.crop else RectF(0f, 0f, 1f, 1f)
        val x = (c.left * o.width).toInt().coerceIn(0, o.width - 1)
        val y = (c.top * o.height).toInt().coerceIn(0, o.height - 1)
        val w = (c.width() * o.width).toInt().coerceIn(1, o.width - x)
        val h = (c.height() * o.height).toInt().coerceIn(1, o.height - y)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(colorMatrix(e)) }
        cv.drawBitmap(o, -x.toFloat(), -y.toFloat(), p)
        if (e.text.isNotBlank()) drawText(cv, w, h, e)
        return out
    }

    private fun drawText(cv: Canvas, w: Int, h: Int, e: PhotoEdit) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = e.textColor; textSize = w * e.textSize; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            setShadowLayer(textSize * 0.12f, 0f, textSize * 0.05f, 0xAA000000.toInt())
        }
        val lines = e.text.split("\n")
        val lh = tp.textSize * 1.15f
        var y = e.textY * h - (lines.size - 1) * lh / 2
        for (l in lines) { cv.drawText(l, e.textX * w, y, tp); y += lh }
    }

    /** Ubah perintah chat ("jadiin hitam putih", "cerahin") jadi setelan. null = gak dikenal. */
    fun fromText(t: String): PhotoEdit? {
        val s = t.lowercase()
        var e = PhotoEdit(); var any = false
        fun f(name: String) { e = e.copy(filter = name); any = true }
        when {
            Regex("hitam ?putih|grayscale|b ?& ?w|monokrom|black ?and ?white").containsMatchIn(s) -> f("Hitam Putih")
            "sepia" in s -> f("Sepia")
            "vintage" in s || "jadul" in s || "retro" in s -> f("Vintage")
            "drama" in s -> f("Drama")
            "pudar" in s || "faded" in s -> f("Pudar")
        }
        if (Regex("cerah|terang").containsMatchIn(s)) { e = e.copy(brightness = 0.25f); any = true }
        if (Regex("gelap(in|kan)|lebih gelap").containsMatchIn(s)) { e = e.copy(brightness = -0.25f); any = true }
        if ("kontras" in s) { e = e.copy(contrast = 0.3f); any = true }
        if (Regex("warna (lebih )?(hidup|cerah|tajam)|saturasi|vivid").containsMatchIn(s)) { e = e.copy(saturation = 0.35f); any = true }
        if ("hangat" in s || "warm" in s) { e = e.copy(warmth = 0.5f); any = true }
        if ("dingin" in s || "cool" in s) { e = e.copy(warmth = -0.5f); any = true }
        if (Regex("putar|rotate|puter").containsMatchIn(s)) { e = e.copy(rotation = if ("kiri" in s) 270 else 90); any = true }
        if (Regex("flip|mirror|cermin|balik").containsMatchIn(s)) { e = e.copy(flipH = true); any = true }
        if (Regex("kotak|1:1|persegi|square").containsMatchIn(s)) { e = e.copy(squareCrop = true); any = true }
        return if (any) e else null
    }

    fun centerSquare(w: Int, h: Int): RectF =
        if (w >= h) { val f = h.toFloat() / w; RectF((1 - f) / 2, 0f, (1 + f) / 2, 1f) }
        else { val f = w.toFloat() / h; RectF(0f, (1 - f) / 2, 1f, (1 + f) / 2) }
}
