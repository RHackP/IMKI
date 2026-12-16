package id.imki.app

import android.content.Context
import android.net.Uri
import id.imki.app.tasks.TaskStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Cadangan riwayat chat (plus lampiran), catatan, dan to-do ke satu file .zip.
 * API key SENGAJA tidak ikut, biar aman kalau file cadangannya kesebar.
 */
object Backup {

    data class Stats(val chats: Int, val files: Int, val tasks: Int, val notes: Int)

    fun export(context: Context, out: Uri): Stats {
        val chats = File(context.filesDir, "chats").listFiles().orEmpty().filter { it.extension == "json" }
        val att = File(context.filesDir, "attachments").listFiles().orEmpty()
        val imgs = File(context.filesDir, "images").listFiles().orEmpty()
        TaskStore.init(context)
        val notes = Imki.prefs.notes
        context.contentResolver.openOutputStream(out)?.use { os ->
            ZipOutputStream(os.buffered()).use { z ->
                fun put(name: String, f: File) { z.putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
                chats.forEach { put("chats/${it.name}", it) }
                att.forEach { put("attachments/${it.name}", it) }
                imgs.forEach { put("images/${it.name}", it) }
                z.putNextEntry(ZipEntry("tasks.json")); z.write(TaskStore.toJson().toString().toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("notes.json")); z.write(JSONArray(notes).toString().toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("imki-backup.json"))
                z.write(JSONObject().put("v", 1).put("time", System.currentTimeMillis()).toString().toByteArray()); z.closeEntry()
            }
        } ?: throw IllegalStateException("Gak bisa nulis file cadangan")
        return Stats(chats.size, att.size + imgs.size, TaskStore.items.value.size, notes.size)
    }

    /** Pulihkan: gabung, gak menimpa yang sudah ada. */
    fun restore(context: Context, src: Uri): Stats {
        var chats = 0; var files = 0; var tasks = 0; var notes = 0; var valid = false
        context.contentResolver.openInputStream(src)?.use { ins ->
            ZipInputStream(ins.buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val name = e.name
                    if (e.isDirectory || name.contains("..")) continue
                    val folder = name.substringBefore('/', ""); val file = name.substringAfter('/')
                    when {
                        name == "imki-backup.json" -> valid = true
                        name == "tasks.json" -> {
                            val a = JSONArray(z.readBytes().decodeToString())
                            tasks = a.length(); TaskStore.merge(context, a)
                        }
                        name == "notes.json" -> {
                            val a = JSONArray(z.readBytes().decodeToString())
                            val add = (0 until a.length()).map { a.getString(it) }
                            val cur = Imki.prefs.notes
                            val merged = cur + add.filter { it !in cur }
                            notes = merged.size - cur.size; Imki.prefs.notes = merged
                        }
                        folder in setOf("chats", "attachments", "images") && file.isNotBlank() && !file.contains('/') -> {
                            val target = File(File(context.filesDir, folder).apply { mkdirs() }, file)
                            if (!target.exists()) {
                                target.outputStream().use { z.copyTo(it) }
                                if (folder == "chats") chats++ else files++
                            }
                        }
                    }
                }
            }
        } ?: throw IllegalStateException("File cadangan gak kebaca")
        if (!valid) throw IllegalStateException("Ini bukan file cadangan IMKI")
        Imki.reloadChats()
        return Stats(chats, files, tasks, notes)
    }
}
