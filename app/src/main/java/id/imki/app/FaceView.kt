package id.imki.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Wajah IMKI: kotak sudut melengkung, warna gradasi, 2 mata yang kedip,
 * ekspresi sesuai suasana, dan tulisan "IMKI" kecil.
 */
class FaceView(context: Context) : View(context) {

    var mood: Mood = Mood.IDLE
        set(v) {
            if (field != v) {
                field = v; moodStart = now(); invalidate()
            }
        }

    /** 0 = santai (transparan), 1 = lagi disentuh/digeser (tebal & terang). */
    var glow = 0f
        set(v) {
            field = v.coerceIn(0f, 1f); invalidate()
        }

    /** Arah lirikan mata (-1..1), dipakai saat digeser. */
    var lookX = 0f
    var lookY = 0f

    private val dp = resources.displayMetrics.density
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val pupilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B1340") }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.18f
    }
    private val cheekPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#66FF7AB6") }
    private val rect = RectF()
    private val path = Path()

    private var moodStart = now()
    private var nextBlink = now() + 1500
    private var blinkStart = 0L
    private var hueShift = 0f

    private val ticker = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = null
        addUpdateListener { tick() }
    }

    private fun now() = System.currentTimeMillis()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ticker.start()
    }

    override fun onDetachedFromWindow() {
        ticker.cancel()
        super.onDetachedFromWindow()
    }

    private fun tick() {
        val t = now()
        if (t >= nextBlink && blinkStart == 0L) blinkStart = t
        if (blinkStart != 0L && t - blinkStart > 180) {
            blinkStart = 0L
            // kadang kedip dua kali kayak manusia
            nextBlink = t + if (Random.nextFloat() < 0.2f) 220 else Random.nextLong(2200, 5200)
        }
        hueShift = (hueShift + 0.004f) % 1f
        invalidate()
    }

    /** 0 = mata terbuka, 1 = tertutup. */
    private fun blinkAmount(): Float {
        if (blinkStart == 0L) return 0f
        val p = (now() - blinkStart) / 180f
        return (1f - abs(p * 2f - 1f)).coerceIn(0f, 1f)
    }

    private fun gradientColors(): IntArray {
        // gradasi ungu -> pink -> biru muda yang pelan-pelan bergeser
        val base = floatArrayOf(258f, 290f, 192f)
        val sat = 0.62f + 0.3f * glow
        val v = 0.82f + 0.18f * glow
        return IntArray(3) { i ->
            val h = (base[i] + 25f * sin(2 * PI * (hueShift + i / 3f)).toFloat() + 360f) % 360f
            Color.HSVToColor(floatArrayOf(h, sat, v))
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w, h) * 0.86f
        val cx = w / 2f
        val cy = h / 2f
        val left = cx - s / 2
        val top = cy - s / 2
        val t = (now() - moodStart) / 1000f

        // cincin saat dengerin
        if (mood == Mood.LISTENING) {
            val p = (t % 1.2f) / 1.2f
            ringPaint.strokeWidth = 3 * dp
            ringPaint.color = Color.argb(((1 - p) * 200).toInt(), 120, 220, 255)
            val g = s * 0.06f * p * 1.6f
            rect.set(left - g, top - g, left + s + g, top + s + g)
            canvas.drawRoundRect(rect, s * 0.3f + g, s * 0.3f + g, ringPaint)
        }

        // badan kotak melengkung
        val cols = gradientColors()
        bodyPaint.shader = LinearGradient(left, top, left + s, top + s, cols, null, Shader.TileMode.CLAMP)
        bodyPaint.setShadowLayer(6 * dp * (0.4f + glow), 0f, 2 * dp, Color.argb(90, 40, 0, 80))
        rect.set(left, top, left + s, top + s)
        canvas.drawRoundRect(rect, s * 0.28f, s * 0.28f, bodyPaint)

        // kilau kaca
        shinePaint.alpha = (40 + 40 * glow).toInt()
        rect.set(left + s * 0.1f, top + s * 0.06f, left + s * 0.62f, top + s * 0.24f)
        canvas.drawRoundRect(rect, s * 0.1f, s * 0.1f, shinePaint)

        val eyeY = top + s * 0.44f
        val eyeDX = s * 0.19f
        val eyeW = s * 0.15f
        var eyeH = s * 0.2f
        val blink = blinkAmount()
        var lookDx = lookX * s * 0.03f
        var lookDy = lookY * s * 0.03f

        when (mood) {
            Mood.THINKING -> { lookDx = s * 0.035f; lookDy = -s * 0.04f }
            Mood.LISTENING -> eyeH *= 1.12f
            else -> {}
        }

        strokePaint.strokeWidth = s * 0.045f
        for (side in listOf(-1, 1)) {
            val ex = cx + side * eyeDX + lookDx
            val ey = eyeY + lookDy
            when {
                mood == Mood.HAPPY && t < 3.5f -> {
                    // mata senyum ^ ^
                    path.reset()
                    path.moveTo(ex - eyeW * 0.55f, ey + eyeH * 0.12f)
                    path.quadTo(ex, ey - eyeH * 0.55f, ex + eyeW * 0.55f, ey + eyeH * 0.12f)
                    canvas.drawPath(path, strokePaint)
                }
                mood == Mood.SLEEPY -> {
                    canvas.drawLine(ex - eyeW * 0.5f, ey + eyeH * 0.1f, ex + eyeW * 0.5f, ey + eyeH * 0.1f, strokePaint)
                }
                else -> {
                    var hh = eyeH * (1f - blink * 0.92f)
                    if (mood == Mood.CONFUSED && side == 1) hh *= 0.65f
                    rect.set(ex - eyeW / 2, ey - hh / 2, ex + eyeW / 2, ey + hh / 2)
                    canvas.drawRoundRect(rect, eyeW / 2, min(eyeW, hh) / 2, eyePaint)
                    if (hh > eyeH * 0.35f) {
                        val pr = eyeW * 0.26f
                        canvas.drawCircle(ex + lookDx * 0.6f, ey + lookDy * 0.6f + hh * 0.08f, pr, pupilPaint)
                        canvas.drawCircle(ex + lookDx * 0.6f + pr * 0.4f, ey + lookDy * 0.6f - pr * 0.2f, pr * 0.35f, eyePaint)
                    }
                }
            }
        }

        // pipi merona kalau senang
        if (mood == Mood.HAPPY || glow > 0.6f) {
            canvas.drawCircle(cx - eyeDX * 1.55f, eyeY + s * 0.15f, s * 0.05f, cheekPaint)
            canvas.drawCircle(cx + eyeDX * 1.55f, eyeY + s * 0.15f, s * 0.05f, cheekPaint)
        }

        // mulut
        val my = top + s * 0.66f
        val mw = s * 0.16f
        strokePaint.strokeWidth = s * 0.035f
        path.reset()
        when (mood) {
            Mood.SPEAKING -> {
                val open = (0.25f + 0.75f * abs(sin(t * 11f)) * (0.6f + 0.4f * abs(sin(t * 3.3f)))) * s * 0.09f
                rect.set(cx - mw * 0.55f, my - open / 2, cx + mw * 0.55f, my + open / 2)
                eyePaint.alpha = 235
                canvas.drawOval(rect, eyePaint)
                eyePaint.alpha = 255
            }
            Mood.HAPPY -> {
                path.moveTo(cx - mw, my - s * 0.02f)
                path.quadTo(cx, my + s * 0.1f, cx + mw, my - s * 0.02f)
                canvas.drawPath(path, strokePaint)
            }
            Mood.CONFUSED -> {
                path.moveTo(cx - mw, my)
                path.cubicTo(cx - mw / 3, my - s * 0.04f, cx + mw / 3, my + s * 0.04f, cx + mw, my)
                canvas.drawPath(path, strokePaint)
            }
            Mood.THINKING -> {
                for (i in 0..2) {
                    val a = ((t * 2.5f - i * 0.3f) % 1f).let { if (it < 0) 0f else it }
                    eyePaint.alpha = (90 + 165 * abs(sin(PI * a)).toFloat()).toInt()
                    canvas.drawCircle(cx + (i - 1) * s * 0.08f, my, s * 0.022f, eyePaint)
                }
                eyePaint.alpha = 255
            }
            Mood.SLEEPY -> {
                canvas.drawCircle(cx, my, s * 0.025f, eyePaint)
                textPaint.textSize = s * 0.14f
                textPaint.alpha = (150 + 100 * sin(t * 2f)).toInt().coerceIn(0, 255)
                canvas.drawText("z", left + s * 0.86f, top + s * 0.22f - (t * 6 % 10), textPaint)
                textPaint.alpha = 255
            }
            Mood.LISTENING -> {
                rect.set(cx - mw * 0.35f, my - s * 0.03f, cx + mw * 0.35f, my + s * 0.03f)
                canvas.drawOval(rect, eyePaint)
            }
            Mood.IDLE -> {
                path.moveTo(cx - mw * 0.7f, my - s * 0.01f)
                path.quadTo(cx, my + s * 0.06f, cx + mw * 0.7f, my - s * 0.01f)
                canvas.drawPath(path, strokePaint)
            }
        }

        // tulisan IMKI kecil
        textPaint.textSize = max(7 * dp, s * 0.105f)
        textPaint.alpha = 220
        canvas.drawText("IMKI", cx, top + s * 0.9f, textPaint)
        textPaint.alpha = 255
    }

    /** Animasi halus buat glow. */
    fun animateGlow(to: Float, ms: Long = 250) {
        ValueAnimator.ofFloat(glow, to).apply {
            duration = ms
            interpolator = DecelerateInterpolator()
            addUpdateListener { glow = it.animatedValue as Float }
            start()
        }
    }
}
