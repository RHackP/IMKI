package id.imki.app.student

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Satu sumber pustaka asli (dari OpenAlex / Crossref), bukan karangan AI. */
data class Ref(
    val authors: List<String>, // "Nama Depan Nama Belakang"
    val year: Int?,
    val title: String,
    val venue: String = "",
    val volume: String = "",
    val issue: String = "",
    val pages: String = "",
    val doi: String = "", // tanpa https://doi.org/
    val abstract: String = "",
    val publisher: String = "",
    val kind: String = "article", // article | book | chapter | other
) {
    val key get() = (doi.ifBlank { title }).lowercase().replace(Regex("[^a-z0-9]"), "")
}

/** Cari sumber asli lewat API gratis tanpa key. */
object RefSearch {

    private const val UA = "IMKI-Android/1.0 (student-writer)"

    fun search(queries: List<String>, perQuery: Int = 6, max: Int = 14, fromYear: Int = 2014): List<Ref> {
        val out = LinkedHashMap<String, Ref>()
        for (q in queries.map { it.trim() }.filter { it.isNotBlank() }.distinct()) {
            if (out.size >= max) break
            val found = runCatching { openAlex(q, perQuery, fromYear) }.getOrNull().orEmpty()
                .ifEmpty { runCatching { crossref(q, perQuery, fromYear) }.getOrNull().orEmpty() }
            for (r in found) {
                if (out.size >= max) break
                if (r.title.length < 8 || r.authors.isEmpty() || r.year == null) continue
                out.putIfAbsent(r.key, r)
            }
        }
        return out.values.toList()
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 20000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "application/json")
        try {
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun openAlex(q: String, n: Int, fromYear: Int): List<Ref> {
        val url = "https://api.openalex.org/works?search=${enc(q)}" +
            "&filter=from_publication_date:$fromYear-01-01,type:article|book|book-chapter|review" +
            "&per-page=$n&select=title,authorships,publication_year,primary_location,biblio,doi,abstract_inverted_index,type"
        return parseOpenAlex(get(url))
    }

    fun parseOpenAlex(json: String): List<Ref> {
        val res = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until res.length()).mapNotNull { i ->
            val w = res.getJSONObject(i)
            val title = w.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            val auths = w.optJSONArray("authorships")
            val authors = (0 until (auths?.length() ?: 0)).mapNotNull { j ->
                auths!!.getJSONObject(j).optJSONObject("author")?.optString("display_name")?.takeIf { it.isNotBlank() && it != "null" }
            }
            val src = w.optJSONObject("primary_location")?.optJSONObject("source")
            val b = w.optJSONObject("biblio")
            val fp = b?.optString("first_page").orEmpty().takeIf { it != "null" }.orEmpty()
            val lp = b?.optString("last_page").orEmpty().takeIf { it != "null" }.orEmpty()
            Ref(
                authors = authors,
                year = w.optInt("publication_year").takeIf { it > 0 },
                title = cleanTitle(title),
                venue = src?.optString("display_name").orEmpty().takeIf { it != "null" }.orEmpty(),
                volume = b?.optString("volume").orEmpty().takeIf { it != "null" }.orEmpty(),
                issue = b?.optString("issue").orEmpty().takeIf { it != "null" }.orEmpty(),
                pages = if (fp.isNotBlank() && lp.isNotBlank() && fp != lp) "$fp-$lp" else fp,
                doi = w.optString("doi").takeIf { it != "null" }.orEmpty().substringAfter("doi.org/"),
                abstract = abstractOf(w.optJSONObject("abstract_inverted_index")),
                kind = when (w.optString("type")) { "book" -> "book"; "book-chapter" -> "chapter"; else -> "article" },
            )
        }
    }

    private fun abstractOf(inv: JSONObject?): String {
        if (inv == null) return ""
        val words = sortedMapOf<Int, String>()
        for (k in inv.keys()) {
            val arr = inv.getJSONArray(k)
            for (i in 0 until arr.length()) words[arr.getInt(i)] = k
        }
        return words.values.joinToString(" ").take(900)
    }

    fun crossref(q: String, n: Int, fromYear: Int): List<Ref> {
        val url = "https://api.crossref.org/works?query.bibliographic=${enc(q)}&rows=$n" +
            "&filter=from-pub-date:$fromYear,type:journal-article" +
            "&select=title,author,issued,container-title,volume,issue,page,DOI,abstract,publisher,type"
        val items = JSONObject(get(url)).optJSONObject("message")?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val w = items.getJSONObject(i)
            val title = w.optJSONArray("title")?.optString(0).orEmpty().takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val au = w.optJSONArray("author")
            val authors = (0 until (au?.length() ?: 0)).mapNotNull { j ->
                val a = au!!.getJSONObject(j)
                listOf(a.optString("given"), a.optString("family")).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() }
            }
            val year = w.optJSONObject("issued")?.optJSONArray("date-parts")?.optJSONArray(0)?.optInt(0)?.takeIf { it > 0 }
            Ref(
                authors = authors, year = year, title = cleanTitle(title),
                venue = w.optJSONArray("container-title")?.optString(0).orEmpty(),
                volume = w.optString("volume"), issue = w.optString("issue"),
                pages = w.optString("page"), doi = w.optString("DOI"),
                abstract = w.optString("abstract").replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(900),
                publisher = w.optString("publisher"),
            )
        }
    }

    private fun cleanTitle(t: String) = t.replace(Regex("<[^>]+>"), "").replace(Regex("\\s+"), " ").trim()
}

/** Ubah penanda [R3] dari AI jadi sitasi gaya kampus + bikin daftar pustaka. */
object Citation {

    val STYLES = listOf("APA", "IEEE", "Harvard", "MLA")
    // [R1], [R1][R2], [R1, R2], [R1; R3]
    private val marker = Regex("\\[R\\d+(?:\\s*[,;]\\s*R?\\d+)*](?:\\s*\\[R\\d+(?:\\s*[,;]\\s*R?\\d+)*])*")
    private val single = Regex("(\\d+)")

    private fun surname(full: String): String {
        val p = full.trim().split(Regex("\\s+"))
        return p.last().trimEnd(',', '.')
    }

    private fun initials(full: String): String {
        val p = full.trim().split(Regex("\\s+")).dropLast(1)
        return p.joinToString(" ") { it.split('-').joinToString("-") { s -> s.take(1).uppercase() + "." } }
    }

    private fun inText(style: String, r: Ref): String {
        val y = r.year?.toString() ?: "t.t."
        val names = when {
            r.authors.size == 1 -> surname(r.authors[0])
            r.authors.size == 2 && style != "MLA" ->
                "${surname(r.authors[0])} ${if (style == "Harvard") "and" else "&"} ${surname(r.authors[1])}"
            r.authors.size == 2 -> "${surname(r.authors[0])} and ${surname(r.authors[1])}"
            else -> "${surname(r.authors[0])} et al."
        }
        return if (style == "MLA") names else "$names, $y"
    }

    /**
     * Ganti semua [R#] di [sections] jadi sitasi. Nomor di luar daftar dibuang (biar gak ada sumber palsu).
     * Hasil: teks baru + daftar sumber yang benar-benar dipakai (urutan sesuai gaya).
     */
    fun apply(style: String, sections: List<String>, refs: List<Ref>): Pair<List<String>, List<Ref>> {
        val order = mutableListOf<Int>() // indeks refs (0-based) sesuai urutan muncul
        val texts = sections.map { text ->
            marker.replace(text) { m ->
                val ids = single.findAll(m.value).map { it.groupValues[1].toInt() - 1 }
                    .filter { it in refs.indices }.distinct().toList()
                if (ids.isEmpty()) return@replace ""
                ids.forEach { if (it !in order) order += it }
                if (style == "IEEE") {
                    "[" + ids.joinToString(", ") { (order.indexOf(it) + 1).toString() } + "]"
                } else {
                    "(" + ids.joinToString("; ") { inText(style, refs[it]) } + ")"
                }
            }.replace(Regex(" +([.,;:])"), "$1").replace(Regex(" {2,}"), " ")
        }
        val used = order.map { refs[it] }
        val sorted = if (style == "IEEE") used else used.sortedBy { surname(it.authors.firstOrNull() ?: it.title).lowercase() }
        return texts to sorted
    }

    /** Satu entri daftar pustaka (markdown: *miring*). */
    fun format(style: String, r: Ref, n: Int = 0): String {
        val y = r.year?.toString() ?: "t.t."
        val doi = if (r.doi.isNotBlank()) "https://doi.org/${r.doi}" else ""
        val venue = r.venue.ifBlank { r.publisher }
        return when (style) {
            "IEEE" -> {
                val a = r.authors.take(6).map { "${initials(it)} ${surname(it)}".trim() }
                val names = when {
                    r.authors.size > 6 -> a.first() + " et al."
                    a.size <= 2 -> a.joinToString(" and ")
                    else -> a.dropLast(1).joinToString(", ") + ", and " + a.last()
                }
                buildString {
                    append("[$n] $names, \"${r.title},\" ")
                    if (venue.isNotBlank()) append("*$venue*, ")
                    if (r.volume.isNotBlank()) append("vol. ${r.volume}, ")
                    if (r.issue.isNotBlank()) append("no. ${r.issue}, ")
                    if (r.pages.isNotBlank()) append("pp. ${r.pages}, ")
                    append(y)
                    if (r.doi.isNotBlank()) append(", doi: ${r.doi}")
                    append(".")
                }
            }
            "MLA" -> {
                val f = r.authors.firstOrNull().orEmpty()
                val first = if (f.isBlank()) "" else "${surname(f)}, ${f.trim().split(Regex("\\s+")).dropLast(1).joinToString(" ")}".trimEnd(',', ' ')
                val names = when {
                    r.authors.size >= 3 -> "$first, et al"
                    r.authors.size == 2 -> "$first, and ${r.authors[1]}"
                    else -> first
                }
                buildString {
                    if (names.isNotBlank()) append("$names. ")
                    append("\"${r.title}.\" ")
                    if (venue.isNotBlank()) append("*$venue*, ")
                    if (r.volume.isNotBlank()) append("vol. ${r.volume}, ")
                    if (r.issue.isNotBlank()) append("no. ${r.issue}, ")
                    append(y)
                    if (r.pages.isNotBlank()) append(", pp. ${r.pages}")
                    if (doi.isNotBlank()) append(", $doi")
                    append(".")
                }
            }
            "Harvard" -> {
                val a = r.authors.take(3).map { "${surname(it)}, ${initials(it)}".trimEnd(',', ' ') }
                val names = when {
                    r.authors.size > 3 -> a.first() + " et al."
                    a.size <= 1 -> a.joinToString("")
                    else -> a.dropLast(1).joinToString(", ") + " and " + a.last()
                }
                buildString {
                    append("$names ($y) '${r.title}'")
                    if (venue.isNotBlank()) append(", *$venue*")
                    if (r.volume.isNotBlank()) append(", ${r.volume}${if (r.issue.isNotBlank()) "(${r.issue})" else ""}")
                    if (r.pages.isNotBlank()) append(", pp. ${r.pages}")
                    append(".")
                    if (doi.isNotBlank()) append(" doi: ${r.doi}.")
                }
            }
            else -> { // APA 7
                val a = r.authors.map { "${surname(it)}, ${initials(it)}".trimEnd(',', ' ') }
                val names = when {
                    a.size > 20 -> a.take(19).joinToString(", ") + ", ... " + a.last()
                    a.size == 1 -> a[0]
                    else -> a.dropLast(1).joinToString(", ") + ", & " + a.last()
                }
                buildString {
                    append("$names ($y). ${r.title.trimEnd('.')}. ")
                    if (venue.isNotBlank()) {
                        append("*$venue*")
                        if (r.volume.isNotBlank()) append(", *${r.volume}*")
                        if (r.issue.isNotBlank()) append("(${r.issue})")
                        if (r.pages.isNotBlank()) append(", ${r.pages}")
                        append(". ")
                    }
                    if (doi.isNotBlank()) append(doi)
                }.trim()
            }
        }
    }

    fun formatAll(style: String, refs: List<Ref>) = refs.mapIndexed { i, r -> format(style, r, i + 1) }
}
