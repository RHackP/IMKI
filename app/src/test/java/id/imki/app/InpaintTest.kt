package id.imki.app

import id.imki.app.media.Inpaint
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class InpaintTest {
    @Test fun fillsStripes() {
        val w = 400; val h = 300
        val truth = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            val v = if ((y / 6) % 2 == 0) 200 else 40
            val g = 80 + (x * 100 / w)
            (0xFF shl 24) or (v shl 16) or (g shl 8) or 120
        }
        val img = truth.copyOf()
        val mask = BooleanArray(w * h)
        for (y in 120 until 190) for (x in 160 until 240) { mask[y * w + x] = true; img[y * w + x] = 0xFFFF00FF.toInt() }
        val t0 = System.currentTimeMillis()
        val out = Inpaint.run(img, w, h, mask)
        val ms = System.currentTimeMillis() - t0
        var err = 0L; var n = 0
        for (i in mask.indices) if (mask[i]) {
            err += abs(((out[i] shr 16) and 255) - ((truth[i] shr 16) and 255)) + abs(((out[i] shr 8) and 255) - ((truth[i] shr 8) and 255))
            n++
        }
        val mae = err.toDouble() / n / 2
        println("inpaint ${ms}ms mae=$mae")
        assertTrue("mae $mae", mae < 25) // isi rata-rata polos ~ 40+
        // piksel di luar lubang gak berubah (selain pelebaran 2px)
        assertTrue(out[5] == img[5])
    }
}
