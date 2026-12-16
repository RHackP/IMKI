package id.imki.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RewindTest {
    @Test fun findsMedia() {
        val img = JSONObject("""{"created":1,"data":[{"url":"https://cdn.x/a.png"}]}""")
        assertEquals("https://cdn.x/a.png", Rewind.findMedia(img, listOf(".png")))
        val job = JSONObject("""{"status":"completed","result":{"output":["https://cdn.x/v.mp4?sig=1"]}}""")
        assertEquals("https://cdn.x/v.mp4?sig=1", Rewind.findMedia(job, listOf(".mp4")))
        val b64 = JSONObject().put("data", org.json.JSONArray().put(JSONObject().put("b64_json", "A".repeat(300))))
        assertEquals("b64:" + "A".repeat(300), Rewind.findMedia(b64, listOf(".png")))
    }
}
