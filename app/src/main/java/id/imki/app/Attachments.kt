package id.imki.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

/** Ngubah file/foto yang dipilih pengguna jadi lampiran chat yang bisa dibaca AI. */
object Attachments {

    private fun dir(context: Context) = File(context.filesDir, "attachments").apply { mkdirs() }

    fun displayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { return it }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    /** Return null kalau jenis file gak didukung. Jalankan di background thread. */
    fun import(context: Context, uri: Uri): Attachment? {
        val name = displayName(context, uri)
        val mime = context.contentResolver.getType(uri) ?: ""
        val ext = name.substringAfterLast('.', "").lowercase()
        val id = UUID.randomUUID().toString()
        return when {
            mime.startsWith("image/") || ext in listOf("jpg", "jpeg", "png", "webp", "heic") -> {
                val out = File(dir(context), "$id.jpg")
                if (!saveImage(context, uri, out)) return null
                Attachment("image", out.absolutePath, name, "image/jpeg")
            }
            mime == "application/pdf" || ext == "pdf" -> {
                val out = File(dir(context), "$id.pdf")
                copy(context, uri, out)
                Attachment("pdf", out.absolutePath, name, "application/pdf")
            }
            ext == "docx" || mime.contains("wordprocessingml") -> textFromZip(context, uri, name, id, Regex("^word/document\\.xml$"))
            ext == "pptx" || mime.contains("presentationml") -> textFromZip(context, uri, name, id, Regex("^ppt/slides/slide\\d+\\.xml$"))
            ext == "xlsx" || mime.contains("spreadsheetml") -> textFromZip(context, uri, name, id, Regex("^xl/sharedStrings\\.xml$"))
            mime.startsWith("text/") || ext in listOf("txt", "md", "csv", "json", "xml", "html", "kt", "java", "py", "js") -> {
                val out = File(dir(context), "$id.txt")
                copy(context, uri, out)
                Attachment("text", out.absolutePath, name, "text/plain")
            }
            else -> null
        }
    }

    private fun copy(context: Context, uri: Uri, out: File) {
        context.contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
    }

    /** Foto dikecilin (maks 1600 px) biar cepat dikirim & hemat kuota. */
    private fun saveImage(context: Context, uri: Uri, out: File): Boolean = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 3200 || bounds.outHeight / sample > 3200) sample *= 2
        var bmp = context.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IllegalStateException()
        val rot = runCatching {
            context.contentResolver.openInputStream(uri)!!.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
        }.getOrDefault(0f)
        val scale = minOf(1f, 1600f / maxOf(bmp.width, bmp.height))
        if (scale < 1f || rot != 0f) {
            val m = Matrix().apply { postScale(scale, scale); postRotate(rot) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        true
    } catch (e: Exception) {
        false
    }

    /** Word/PowerPoint/Excel itu sebenarnya zip berisi XML; ambil teksnya. */
    private fun textFromZip(context: Context, uri: Uri, name: String, id: String, entry: Regex): Attachment? {
        val parts = sortedMapOf<String, String>(compareBy({ it.length }, { it }))
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    if (entry.matches(e.name)) parts[e.name] = zip.readBytes().toString(Charsets.UTF_8)
                    e = zip.nextEntry
                }
            }
        } ?: return null
        if (parts.isEmpty()) return null
        val sb = StringBuilder()
        parts.entries.forEachIndexed { i, (k, xml) ->
            if (k.contains("slide")) sb.append("\n--- Slide ${i + 1} ---\n")
            sb.append(
                xml.replace(Regex("</w:p>|</a:p>|</si>"), "\n")
                    .replace(Regex("<w:tab/>"), "\t")
                    .replace(Regex("<[^>]+>"), "")
                    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&quot;", "\"").replace("&apos;", "'")
            )
        }
        val out = File(dir(context), "$id.txt")
        out.writeText(sb.toString().replace(Regex("\n{3,}"), "\n\n").trim())
        return Attachment("text", out.absolutePath, name, "text/plain")
    }

    /** Thumbnail kecil buat ditampilkan di chat. */
    fun thumbnail(path: String, maxPx: Int = 480): Bitmap? = runCatching {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, b)
        var s = 1
        while (b.outWidth / s > maxPx * 2) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()
}
