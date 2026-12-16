package id.imki.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Lampiran chat: foto, PDF, atau dokumen teks (Word/TXT diubah jadi teks). */
data class Attachment(
    val kind: String, // image | pdf | text
    val path: String,
    val name: String,
    val mime: String,
)

data class Msg(
    val id: String = UUID.randomUUID().toString(),
    val fromUser: Boolean,
    val text: String,
    val time: Long = System.currentTimeMillis(),
    /** Dari mana jawabannya: "Gemini", "Groq", "Offline AI", "Perintah HP", dll. */
    val source: String = "",
    val attachments: List<Attachment> = emptyList(),
)

data class Conversation(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Obrolan baru",
    val created: Long = System.currentTimeMillis(),
    val updated: Long = System.currentTimeMillis(),
    val messages: List<Msg> = emptyList(),
    /** true kalau judul sudah dibuat dari isi obrolan. */
    val titled: Boolean = false,
)

/** Riwayat chat: satu file JSON per obrolan/topik di penyimpanan internal. */
class ChatStore(context: Context) {
    private val dir = File(context.filesDir, "chats").apply { mkdirs() }

    private fun file(id: String) = File(dir, "$id.json")

    fun list(): List<Conversation> = (dir.listFiles() ?: emptyArray())
        .filter { it.extension == "json" }
        .mapNotNull { runCatching { parse(JSONObject(it.readText())) }.getOrNull() }
        .sortedByDescending { it.updated }

    fun load(id: String): Conversation? =
        file(id).takeIf { it.exists() }?.let { runCatching { parse(JSONObject(it.readText())) }.getOrNull() }

    fun save(c: Conversation) {
        if (c.messages.isEmpty()) return
        val tmp = File(dir, "${c.id}.tmp")
        tmp.writeText(toJson(c).toString())
        tmp.renameTo(file(c.id))
    }

    fun delete(id: String) {
        load(id)?.messages?.forEach { m -> m.attachments.forEach { File(it.path).delete() } }
        file(id).delete()
    }

    fun search(q: String): List<Conversation> {
        val s = q.trim().lowercase()
        if (s.isEmpty()) return list()
        return list().filter { c ->
            c.title.lowercase().contains(s) || c.messages.any { it.text.lowercase().contains(s) }
        }
    }

    private fun toJson(c: Conversation): JSONObject {
        val arr = JSONArray()
        c.messages.forEach {
            val att = JSONArray()
            it.attachments.forEach { a ->
                att.put(JSONObject().put("k", a.kind).put("p", a.path).put("n", a.name).put("m", a.mime))
            }
            arr.put(JSONObject().put("id", it.id).put("u", it.fromUser).put("t", it.text)
                .put("time", it.time).put("src", it.source).put("att", att))
        }
        return JSONObject().put("id", c.id).put("title", c.title).put("created", c.created)
            .put("updated", c.updated).put("titled", c.titled).put("messages", arr)
    }

    private fun parse(o: JSONObject): Conversation {
        val arr = o.getJSONArray("messages")
        val msgs = (0 until arr.length()).map {
            val m = arr.getJSONObject(it)
            val att = m.optJSONArray("att")
            val list = if (att == null) emptyList() else (0 until att.length()).map { j ->
                val a = att.getJSONObject(j)
                Attachment(a.getString("k"), a.getString("p"), a.getString("n"), a.getString("m"))
            }
            Msg(m.getString("id"), m.getBoolean("u"), m.getString("t"), m.getLong("time"), m.optString("src"), list)
        }
        return Conversation(
            o.getString("id"), o.getString("title"), o.getLong("created"), o.getLong("updated"),
            msgs, o.optBoolean("titled", false)
        )
    }
}
