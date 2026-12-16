package id.imki.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

/** Buka / bagikan / simpan file hasil IMKI. */
object FileActions {

    fun mime(f: File): String = when (f.extension.lowercase()) {
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "mp4" -> "video/mp4"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
    }

    fun uri(context: Context, f: File): Uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)

    /** true kalau ada aplikasi yang bisa buka. */
    fun open(context: Context, f: File): Boolean = runCatching {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(context, f), mime(f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(Intent.createChooser(i, "Buka pakai").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun share(context: Context, f: File) {
        val i = Intent(Intent.ACTION_SEND).setType(mime(f)).putExtra(Intent.EXTRA_STREAM, uri(context, f))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(i, "Bagikan").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Simpan ke folder Download/IMKI (atau Pictures/IMKI buat gambar). Balikin lokasi, atau null kalau gagal. */
    fun saveToDevice(context: Context, f: File): String? {
        if (Build.VERSION.SDK_INT < 29) return null
        val image = mime(f).startsWith("image/")
        val video = mime(f).startsWith("video/")
        val folder = when { image -> "Pictures/IMKI"; video -> "Movies/IMKI"; else -> "Download/IMKI" }
        val collection = when {
            image -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
        }
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime(f))
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
        }
        return runCatching {
            val u = context.contentResolver.insert(collection, cv) ?: return null
            context.contentResolver.openOutputStream(u)?.use { out -> f.inputStream().use { it.copyTo(out) } }
            "$folder/${f.name}"
        }.getOrNull()
    }
}
