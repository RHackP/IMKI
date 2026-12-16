package id.imki.app.maps

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class Place(val name: String, val detail: String, val lat: Double, val lon: Double, val kind: String = "")

data class Step(val text: String, val distance: Double, val lat: Double, val lon: Double)

data class Route(val distance: Double, val duration: Double, val points: List<Pair<Double, Double>>, val steps: List<Step>)

/** Cari tempat, tempat terdekat, dan rute — semua data OpenStreetMap, gratis tanpa key. */
object Geo {

    private const val UA = "IMKI-Android/1.0 (OSM maps feature)"

    val NEARBY = linkedMapOf(
        "SPBU" to "amenity=fuel", "ATM" to "amenity=atm", "Masjid" to "amenity=place_of_worship][religion=muslim",
        "Gereja" to "amenity=place_of_worship][religion=christian", "Rumah sakit" to "amenity=hospital",
        "Klinik" to "amenity=clinic", "Apotek" to "amenity=pharmacy", "Minimarket" to "shop=convenience",
        "Makan" to "amenity=restaurant", "Kafe" to "amenity=cafe", "Bengkel" to "shop=motorcycle_repair",
        "Polisi" to "amenity=police", "Parkir" to "amenity=parking", "Toilet" to "amenity=toilets",
    )

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun http(url: String, post: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000; c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", UA)
        if (post != null) {
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(post.toByteArray()) }
        }
        try {
            if (c.responseCode !in 200..299) throw IOException("Server peta sibuk (HTTP ${c.responseCode})")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    fun distance(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(bLat - aLat); val dLon = Math.toRadians(bLon - aLon)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(h), sqrt(1 - h))
    }

    fun fmtDistance(m: Double) = if (m < 1000) "${m.toInt()} m" else String.format(java.util.Locale.US, "%.1f km", m / 1000)

    fun fmtDuration(s: Double): String {
        val min = (s / 60).toInt()
        return if (min < 60) "$min menit" else "${min / 60} jam ${min % 60} menit"
    }

    // ------------------------------------------------------------ cari tempat

    fun search(q: String, nearLat: Double?, nearLon: Double?): List<Place> {
        val bias = if (nearLat != null && nearLon != null) "&lat=$nearLat&lon=$nearLon" else ""
        return runCatching { parsePhoton(http("https://photon.komoot.io/api/?q=${enc(q)}&limit=12$bias")) }
            .getOrNull()?.takeIf { it.isNotEmpty() }
            ?: parseNominatim(http("https://nominatim.openstreetmap.org/search?q=${enc(q)}&format=jsonv2&limit=12&accept-language=id"))
    }

    fun reverse(lat: Double, lon: Double): Place? = runCatching {
        parsePhoton(http("https://photon.komoot.io/reverse?lat=$lat&lon=$lon")).firstOrNull()
    }.getOrNull()

    fun parsePhoton(json: String): List<Place> {
        val f = JSONObject(json).optJSONArray("features") ?: return emptyList()
        return (0 until f.length()).mapNotNull { i ->
            val o = f.getJSONObject(i)
            val c = o.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val p = o.optJSONObject("properties") ?: JSONObject()
            val street = listOf(p.optString("street"), p.optString("housenumber")).filter { it.isNotBlank() }.joinToString(" ")
            val parts = listOf(street, p.optString("district"), p.optString("city"), p.optString("state"), p.optString("country"))
                .filter { it.isNotBlank() }.distinct()
            val name = p.optString("name").ifBlank { street.ifBlank { parts.firstOrNull() ?: "Titik di peta" } }
            Place(name, parts.filter { it != name }.joinToString(", "), c.getDouble(1), c.getDouble(0), p.optString("osm_value"))
        }
    }

    fun parseNominatim(json: String): List<Place> {
        val a = JSONArray(json)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val dn = o.optString("display_name")
            val name = o.optString("name").ifBlank { dn.substringBefore(",") }
            Place(name, dn.removePrefix(name).trimStart(',', ' '), o.getString("lat").toDouble(), o.getString("lon").toDouble(), o.optString("type"))
        }
    }

    // ------------------------------------------------------------ sekitar

    fun nearby(label: String, lat: Double, lon: Double, radius: Int = 2500): List<Place> {
        val tag = NEARBY[label] ?: return emptyList()
        val q = "[out:json][timeout:25];(node[$tag](around:$radius,$lat,$lon);way[$tag](around:$radius,$lat,$lon););out center 60;"
        val res = parseOverpass(http("https://overpass-api.de/api/interpreter", "data=" + enc(q)), label)
        return res.sortedBy { distance(lat, lon, it.lat, it.lon) }
    }

    fun parseOverpass(json: String, label: String): List<Place> {
        val e = JSONObject(json).optJSONArray("elements") ?: return emptyList()
        return (0 until e.length()).mapNotNull { i ->
            val o = e.getJSONObject(i)
            val lat = if (o.has("lat")) o.getDouble("lat") else o.optJSONObject("center")?.getDouble("lat") ?: return@mapNotNull null
            val lon = if (o.has("lon")) o.getDouble("lon") else o.optJSONObject("center")?.getDouble("lon") ?: return@mapNotNull null
            val t = o.optJSONObject("tags") ?: JSONObject()
            val name = t.optString("name").ifBlank { t.optString("brand").ifBlank { label } }
            val addr = listOf(t.optString("addr:street"), t.optString("addr:housenumber"), t.optString("opening_hours").let { if (it.isBlank()) "" else "Buka: $it" })
                .filter { it.isNotBlank() }.joinToString(" • ")
            Place(name, addr, lat, lon, label)
        }
    }

    // ------------------------------------------------------------ rute

    /** profile: car | bike | foot */
    fun route(profile: String, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Route {
        val coords = "$fromLon,$fromLat;$toLon,$toLat"
        val opts = "?overview=full&geometries=geojson&steps=true"
        val primary = "https://routing.openstreetmap.de/routed-$profile/route/v1/driving/$coords$opts"
        val json = runCatching { http(primary) }.getOrElse {
            if (profile == "car") http("https://router.project-osrm.org/route/v1/driving/$coords$opts") else throw it
        }
        return parseOsrm(json)
    }

    fun parseOsrm(json: String): Route {
        val o = JSONObject(json)
        if (o.optString("code") != "Ok") throw IOException("Rute gak ketemu")
        val r = o.getJSONArray("routes").getJSONObject(0)
        val g = r.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = (0 until g.length()).map { g.getJSONArray(it).let { c -> c.getDouble(1) to c.getDouble(0) } }
        val steps = mutableListOf<Step>()
        val legs = r.optJSONArray("legs") ?: JSONArray()
        for (l in 0 until legs.length()) {
            val st = legs.getJSONObject(l).optJSONArray("steps") ?: continue
            for (i in 0 until st.length()) {
                val s = st.getJSONObject(i)
                val m = s.getJSONObject("maneuver")
                val loc = m.getJSONArray("location")
                steps += Step(
                    instruction(m.optString("type"), m.optString("modifier"), s.optString("name"), m.optInt("exit", 0)),
                    s.optDouble("distance", 0.0), loc.getDouble(1), loc.getDouble(0),
                )
            }
        }
        return Route(r.getDouble("distance"), r.getDouble("duration"), pts, steps)
    }

    fun instruction(type: String, modifier: String, name: String, exit: Int): String {
        val dir = when (modifier) {
            "uturn" -> "putar balik"
            "sharp right" -> "belok tajam ke kanan"
            "right" -> "belok kanan"
            "slight right" -> "agak ke kanan"
            "straight" -> "lurus"
            "slight left" -> "agak ke kiri"
            "left" -> "belok kiri"
            "sharp left" -> "belok tajam ke kiri"
            else -> "lanjut"
        }
        val road = if (name.isNotBlank()) " ke $name" else ""
        val on = if (name.isNotBlank()) " di $name" else ""
        return when (type) {
            "depart" -> "Mulai jalan$on"
            "arrive" -> "Sampai di tujuan"
            "roundabout", "rotary" -> if (exit > 0) "Masuk bundaran, ambil keluar ke-$exit$road" else "Masuk bundaran$road"
            "exit roundabout", "exit rotary" -> "Keluar bundaran$road"
            "merge" -> "Gabung$road"
            "on ramp" -> "Masuk jalur$road"
            "off ramp" -> "Keluar jalur$road"
            "fork" -> "Di percabangan, ambil ${if (modifier.contains("left")) "kiri" else if (modifier.contains("right")) "kanan" else "tengah"}$road"
            "end of road" -> "Di ujung jalan, ${dir}$road"
            "continue", "new name" -> if (modifier == "straight" || modifier.isBlank()) "Terus lurus$road" else "${dir.replaceFirstChar { it.uppercase() }}$road"
            else -> "${dir.replaceFirstChar { it.uppercase() }}$road"
        }
    }
}
