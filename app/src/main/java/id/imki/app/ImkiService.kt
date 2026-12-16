package id.imki.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Service IMKI: bola melayang di atas semua aplikasi + pendengar "IMKI please ON/OFF".
 */
class ImkiService : Service() {

    private lateinit var wm: WindowManager
    private var root: FrameLayout? = null
    private var face: FaceView? = null
    private var captionView: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var menuOpen = false
    private val menuViews = mutableListOf<View>()
    private var wake: WakeWord? = null
    private val jobs = mutableListOf<Job>()
    private val dp get() = resources.displayMetrics.density

    private val faceSizePx get() = (68 * dp).toInt()
    private val menuSizePx get() = (300 * dp).toInt()

    private val idleFade = Runnable {
        if (!menuOpen) root?.animate()?.alpha(IDLE_ALPHA)?.setDuration(600)?.start()
        face?.animateGlow(0f, 600)
    }
    private val hideCaption = Runnable { captionView?.visibility = View.GONE }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        when (intent?.action) {
            ACTION_SHOW -> { Imki.prefs.bubbleEnabled = true; showOverlay() }
            ACTION_HIDE -> { Imki.prefs.bubbleEnabled = false; removeOverlay() }
            ACTION_STOP -> { stopEverything(); return START_NOT_STICKY }
            else -> if (Imki.prefs.bubbleEnabled) showOverlay() else removeOverlay()
        }
        updateWake()
        updateNotification()
        if (!Imki.prefs.bubbleEnabled && !Imki.prefs.wakeEnabled) {
            stopEverything(); return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun startAsForeground() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            var type = 0
            if (Build.VERSION.SDK_INT >= 34) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (Imki.prefs.wakeEnabled && hasMic()) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            try {
                if (type == 0) startForeground(NOTIF_ID, n) else startForeground(NOTIF_ID, n, type)
            } catch (e: Exception) {
                // Android nolak tipe mic kalau dimulai dari belakang layar -> jalan tanpa mic dulu
                try {
                    if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                    else startForeground(NOTIF_ID, n)
                } catch (_: Exception) {}
            }
        } else startForeground(NOTIF_ID, n)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val toggle = PendingIntent.getService(
            this, 1,
            Intent(this, ImkiService::class.java).setAction(if (overlayShown) ACTION_HIDE else ACTION_SHOW),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, ImkiService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val text = buildString {
            append(if (overlayShown) "IMKI ada di layar" else "IMKI lagi sembunyi")
            if (Imki.prefs.wakeEnabled) append(" • dengerin \"IMKI please ON/OFF\"")
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("IMKI")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, if (overlayShown) "Sembunyikan" else "Tampilkan", toggle)
            .addAction(0, "Matikan", stop)
            .build()
    }

    private fun updateNotification() {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, buildNotification())
    }

    // ------------------------------------------------------------------ "IMKI please ON/OFF"

    private fun updateWake() {
        if (Imki.prefs.wakeEnabled && hasMic()) {
            if (wake == null) {
                wake = WakeWord(this) { on ->
                    if (on) {
                        Imki.prefs.bubbleEnabled = true
                        showOverlay()
                        face?.mood = Mood.HAPPY
                        say("Aku di sini, ${Imki.prefs.userCall}.")
                    } else {
                        Imki.prefs.bubbleEnabled = false
                        face?.mood = Mood.SLEEPY
                        root?.postDelayed({ removeOverlay(); updateNotification() }, 500)
                    }
                    updateNotification()
                }.also { it.start() }
                jobs += Imki.scope.launch {
                    Imki.micBusy.collectLatest { busy -> wake?.setPaused(busy) }
                }
            }
        } else {
            wake?.stop()
            wake = null
        }
    }

    private fun say(text: String) {
        if (Imki.prefs.voiceReply) Imki.speaker.speak(text)
    }

    // ------------------------------------------------------------------ bola melayang

    @SuppressLint("ClickableViewAccessibility")
    private fun showOverlay() {
        if (root != null) return
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izinkan IMKI tampil di atas aplikasi lain dulu ya", Toast.LENGTH_LONG).show()
            return
        }
        val container = FrameLayout(this)
        val f = FaceView(this)
        container.addView(f, FrameLayout.LayoutParams(faceSizePx, faceSizePx, Gravity.CENTER))

        val cap = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 14 * dp
                setColor(Color.argb(215, 25, 18, 50))
            }
            visibility = View.GONE
        }
        captionView = cap

        val lp = WindowManager.LayoutParams(
            faceSizePx, faceSizePx,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val sw = resources.displayMetrics.widthPixels
            x = Imki.prefs.bubbleX.takeIf { it >= 0 } ?: (sw - faceSizePx - (12 * dp).toInt())
            y = Imki.prefs.bubbleY
        }
        container.alpha = IDLE_ALPHA
        setupTouch(container, f, lp)
        wm.addView(container, lp)
        root = container
        face = f
        params = lp
        overlayShown = true

        jobs += Imki.scope.launch { Imki.mood.collectLatest { f.mood = it; if (it != Mood.IDLE) wakeUp() } }
        // sembunyi sementara kalau aplikasi IMKI lagi dibuka
        jobs += Imki.scope.launch {
            Imki.appOpen.collectLatest { open ->
                if (open && menuOpen) closeMenu()
                container.visibility = if (open) View.GONE else View.VISIBLE
                if (open) captionView?.visibility = View.GONE
            }
        }
        jobs += Imki.scope.launch {
            Imki.caption.collectLatest { c ->
                if (c.isNotBlank() && !menuOpen && root != null && !Imki.appOpen.value && (Imki.listening.value || Imki.busy.value || Imki.speaker.speaking || Imki.mood.value == Mood.CONFUSED)) {
                    showCaption(c)
                }
            }
        }
    }

    private fun showCaption(text: String) {
        val cap = captionView ?: return
        val r = root ?: return
        val lp = params ?: return
        if (cap.parent == null) {
            // caption pakai window sendiri biar gak ganggu ukuran bola
            val clp = WindowManager.LayoutParams(
                (220 * dp).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
                lp.type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            try { wm.addView(cap, clp) } catch (_: Exception) { return }
        }
        cap.text = text
        cap.visibility = View.VISIBLE
        val clp = cap.layoutParams as WindowManager.LayoutParams
        val sw = resources.displayMetrics.widthPixels
        val onRight = lp.x + r.width / 2 > sw / 2
        clp.x = if (onRight) (lp.x - 226 * dp).toInt().coerceAtLeast(4) else lp.x + r.width + (6 * dp).toInt()
        clp.y = lp.y + (8 * dp).toInt()
        try { wm.updateViewLayout(cap, clp) } catch (_: Exception) {}
        cap.removeCallbacks(hideCaption)
        cap.postDelayed(hideCaption, if (Imki.listening.value || Imki.busy.value) 8000 else 5000)
    }

    private fun wakeUp() {
        val r = root ?: return
        r.removeCallbacks(idleFade)
        r.animate().alpha(1f).setDuration(200).start()
        r.postDelayed(idleFade, 3500)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouch(container: FrameLayout, f: FaceView, lp: WindowManager.LayoutParams) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        var longPressed = false
        val longPress = Runnable {
            longPressed = true
            container.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            if (menuOpen) closeMenu()
            Imki.toggleListening()
        }
        f.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    dragging = false; longPressed = false
                    container.removeCallbacks(idleFade)
                    container.animate().alpha(1f).setDuration(120).start()
                    f.animateGlow(0.55f, 150)
                    container.postDelayed(longPress, 550)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && hypot(dx, dy) > slop) {
                        dragging = true
                        container.removeCallbacks(longPress)
                        if (menuOpen) closeMenu()
                        f.animateGlow(1f, 150)
                    }
                    if (dragging) {
                        val sw = resources.displayMetrics.widthPixels
                        val sh = resources.displayMetrics.heightPixels
                        lp.x = (startX + dx).toInt().coerceIn(-faceSizePx / 3, sw - faceSizePx * 2 / 3)
                        lp.y = (startY + dy).toInt().coerceIn(0, sh - faceSizePx)
                        f.lookX = (dx / 200f).coerceIn(-1f, 1f)
                        f.lookY = (dy / 200f).coerceIn(-1f, 1f)
                        try { wm.updateViewLayout(container, lp) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    container.removeCallbacks(longPress)
                    f.lookX = 0f; f.lookY = 0f
                    if (dragging) {
                        Imki.prefs.bubbleX = lp.x
                        Imki.prefs.bubbleY = lp.y
                    } else if (!longPressed && e.actionMasked == MotionEvent.ACTION_UP) {
                        if (menuOpen) closeMenu() else openMenu()
                    }
                    f.animateGlow(if (menuOpen) 0.6f else 0.2f, 300)
                    container.postDelayed(idleFade, 3500)
                }
            }
            true
        }
        container.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE && menuOpen) closeMenu()
            false
        }
    }

    // ------------------------------------------------------------------ menu tools melingkar

    private data class Tool(val icon: Int, val label: String, val action: () -> Unit)

    private fun tools(): List<Tool> = listOf(
        Tool(R.drawable.ln_chat, "Chat") { openApp(null) },
        Tool(R.drawable.ln_mic, "Suara") { Imki.toggleListening() },
        Tool(R.drawable.ln_scan, "Scan") { openApp("scan") },
        Tool(R.drawable.ln_qr, "Barcode") { openApp("barcode_make") },
        Tool(R.drawable.ln_study, "Mahasiswa") { openApp("student") },
        Tool(R.drawable.ln_image, "Gambar") { openApp("image") },
        Tool(R.drawable.ln_video, "Video") { Toast.makeText(this, "Video: Coming Soon", Toast.LENGTH_SHORT).show() },
        Tool(R.drawable.ln_map, "Maps") { openApp("maps") },
        Tool(R.drawable.ln_edit, "Edit") { openApp("edit") },
        Tool(R.drawable.ln_settings, "Setelan") { openApp("settings") },
    )

    private fun soon(name: String) {
        Toast.makeText(this, "$name lagi dibangun, segera hadir", Toast.LENGTH_SHORT).show()
    }

    private fun openApp(action: String?) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .apply { if (action != null) putExtra(MainActivity.EXTRA_ACTION, action) }
        )
    }

    private fun openMenu() {
        val r = root ?: return
        val lp = params ?: return
        val f = face ?: return
        menuOpen = true
        captionView?.visibility = View.GONE
        val sw = resources.displayMetrics.widthPixels
        val sh = resources.displayMetrics.heightPixels
        val cx = lp.x + faceSizePx / 2
        val cy = lp.y + faceSizePx / 2
        lp.width = menuSizePx
        lp.height = menuSizePx
        lp.x = (cx - menuSizePx / 2).coerceIn(0, (sw - menuSizePx).coerceAtLeast(0))
        lp.y = (cy - menuSizePx / 2).coerceIn(0, (sh - menuSizePx).coerceAtLeast(0))
        // posisi wajah di dalam menu (biar gak loncat)
        val fx = cx - lp.x - faceSizePx / 2
        val fy = cy - lp.y - faceSizePx / 2
        f.layoutParams = FrameLayout.LayoutParams(faceSizePx, faceSizePx).apply {
            gravity = Gravity.TOP or Gravity.START; leftMargin = fx; topMargin = fy
        }
        val list = tools()
        val radius = 108 * dp
        val btn = (50 * dp).toInt()
        list.forEachIndexed { i, tool ->
            val angle = -Math.PI / 2 + 2 * Math.PI * i / list.size
            val bx = fx + faceSizePx / 2 + (radius * cos(angle)).toInt() - btn / 2
            val by = fy + faceSizePx / 2 + (radius * sin(angle)).toInt() - btn / 2
            val v = toolButton(tool, btn)
            val p = FrameLayout.LayoutParams(btn, btn + (14 * dp).toInt()).apply {
                gravity = Gravity.TOP or Gravity.START; leftMargin = bx; topMargin = by
            }
            r.addView(v, p)
            menuViews += v
            v.scaleX = 0.2f; v.scaleY = 0.2f; v.alpha = 0f
            v.translationX = (fx + faceSizePx / 2 - bx - btn / 2).toFloat()
            v.translationY = (fy + faceSizePx / 2 - by - btn / 2).toFloat()
            v.animate().scaleX(1f).scaleY(1f).alpha(1f).translationX(0f).translationY(0f)
                .setStartDelay(i * 18L).setDuration(220).start()
        }
        r.alpha = 1f
        r.removeCallbacks(idleFade)
        try { wm.updateViewLayout(r, lp) } catch (_: Exception) {}
    }

    private fun toolButton(tool: Tool, size: Int): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val icon = android.widget.ImageView(this).apply {
            setImageResource(tool.icon)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            val pad = (size * 0.2f).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.argb(225, 30, 26, 60), Color.argb(225, 16, 22, 40))
            ).apply { cornerRadius = size * 0.3f; setStroke((1 * dp).toInt(), Color.argb(110, 169, 150, 255)) }
            elevation = 4 * dp
        }
        col.addView(icon, LinearLayout.LayoutParams((size * 0.78f).toInt(), (size * 0.78f).toInt()))
        val label = TextView(this).apply {
            text = tool.label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        col.addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        col.setOnClickListener {
            closeMenu()
            tool.action()
        }
        return col
    }

    private fun closeMenu() {
        val r = root ?: return
        val lp = params ?: return
        val f = face ?: return
        if (!menuOpen) return
        menuOpen = false
        menuViews.forEach { r.removeView(it) }
        menuViews.clear()
        val fl = f.layoutParams as FrameLayout.LayoutParams
        lp.x += fl.leftMargin
        lp.y += fl.topMargin
        lp.width = faceSizePx
        lp.height = faceSizePx
        f.layoutParams = FrameLayout.LayoutParams(faceSizePx, faceSizePx, Gravity.CENTER)
        try { wm.updateViewLayout(r, lp) } catch (_: Exception) {}
        r.postDelayed(idleFade, 3000)
    }

    private fun removeOverlay() {
        jobs.toList().forEach { it.cancel() }
        jobs.clear()
        captionView?.let { c -> if (c.parent != null) try { wm.removeView(c) } catch (_: Exception) {} }
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        root = null
        face = null
        captionView = null
        menuOpen = false
        menuViews.clear()
        overlayShown = false
        // pendengar wake word tetap jalan walau bola sembunyi
        if (wake != null) {
            jobs += Imki.scope.launch { Imki.micBusy.collectLatest { busy -> wake?.setPaused(busy) } }
        }
    }

    private fun stopEverything() {
        removeOverlay()
        wake?.stop()
        wake = null
        jobs.forEach { it.cancel() }
        jobs.clear()
        Imki.prefs.bubbleEnabled = false
        Imki.prefs.wakeEnabled = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        removeOverlay()
        wake?.stop()
        running = false
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "imki"
        const val NOTIF_ID = 7
        const val ACTION_SHOW = "id.imki.SHOW"
        const val ACTION_HIDE = "id.imki.HIDE"
        const val ACTION_STOP = "id.imki.STOP"
        const val ACTION_REFRESH = "id.imki.REFRESH"
        private const val IDLE_ALPHA = 0.45f

        @Volatile var running = false
            private set
        @Volatile var overlayShown = false
            private set

        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "IMKI aktif", NotificationManager.IMPORTANCE_LOW).apply {
                        setShowBadge(false)
                    }
                )
            }
        }

        private fun send(context: Context, action: String) {
            val i = Intent(context, ImkiService::class.java).setAction(action)
            try {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
            } catch (e: Exception) {
                // Android bisa nolak start dari belakang layar
            }
        }

        fun showBubble(context: Context) = send(context, ACTION_SHOW)
        fun hideBubble(context: Context) = send(context, ACTION_HIDE)
        fun refresh(context: Context) = send(context, ACTION_REFRESH)
        fun stop(context: Context) = send(context, ACTION_STOP)
    }
}
