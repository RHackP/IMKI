package id.imki.app

import id.imki.app.maps.Geo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {
    @Test fun photon() {
        val j = """{"features":[{"geometry":{"coordinates":[106.8272,-6.1754]},"properties":{"name":"Monumen Nasional","city":"Jakarta Pusat","country":"Indonesia","osm_value":"monument"}}]}"""
        val p = Geo.parsePhoton(j).single()
        assertEquals("Monumen Nasional", p.name); assertEquals(-6.1754, p.lat, 1e-6); assertEquals("Jakarta Pusat, Indonesia", p.detail)
    }

    @Test fun overpass() {
        val j = """{"elements":[{"type":"node","lat":-6.2,"lon":106.8,"tags":{"name":"SPBU 31.123"}},{"type":"way","center":{"lat":-6.21,"lon":106.81},"tags":{}}]}"""
        val l = Geo.parseOverpass(j, "SPBU")
        assertEquals(2, l.size); assertEquals("SPBU", l[1].name)
    }

    @Test fun osrm() {
        val j = """{"code":"Ok","routes":[{"distance":2500.5,"duration":420,"geometry":{"coordinates":[[106.82,-6.17],[106.80,-6.20]]},
          "legs":[{"steps":[{"distance":100,"name":"Jalan Medan Merdeka","maneuver":{"type":"depart","modifier":"","location":[106.82,-6.17]}},
          {"distance":2400,"name":"Jalan Thamrin","maneuver":{"type":"turn","modifier":"left","location":[106.821,-6.171]}},
          {"distance":0,"name":"","maneuver":{"type":"arrive","location":[106.80,-6.20]}}]}]}]}"""
        val r = Geo.parseOsrm(j)
        assertEquals(2, r.points.size); assertEquals(3, r.steps.size)
        assertEquals("Belok kiri ke Jalan Thamrin", r.steps[1].text)
        assertEquals("2.5 km", Geo.fmtDistance(r.distance)); assertEquals("7 menit", Geo.fmtDuration(r.duration))
    }

    @Test fun distance() { assertTrue(Geo.distance(-6.1754, 106.8272, -6.2, 106.8) in 3500.0..4500.0) }
}
