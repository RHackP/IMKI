package id.imki.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import id.imki.app.ui.BarcodeScreen
import id.imki.app.ui.ChatScreen
import id.imki.app.ui.ImkiTheme
import id.imki.app.ui.SettingsScreen
import id.imki.app.ui.StudentScreen
import id.imki.app.ui.ImageScreen
import id.imki.app.ui.MapsScreen
import id.imki.app.ui.EditScreen
import id.imki.app.ui.TasksScreen
import id.imki.app.student.DocType
import id.imki.app.student.StudentJob

class MainActivity : ComponentActivity(), CommandRouter.Host {

    private enum class Screen { CHAT, SETTINGS, BARCODE, STUDENT, IMAGE, MAPS, EDIT, TASKS }

    private var screen by mutableStateOf(Screen.CHAT)
    private var barcodeTab by mutableIntStateOf(0)
    private var imageTab by mutableIntStateOf(0)
    private var imagePath by mutableStateOf<String?>(null)
    private var imageKey by mutableIntStateOf(0)
    private var mapQuery by mutableStateOf<String?>(null)
    private var mapKey by mutableIntStateOf(0)
    private var editPath by mutableStateOf<String?>(null)
    private var editKey by mutableIntStateOf(0)

    private var pendingGranted: (() -> Unit)? = null
    private var pendingRetryText: String? = null
    private var pendingAfterOverlay: (() -> Unit)? = null

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val ok = res.values.all { it }
        val cb = pendingGranted
        pendingGranted = null
        if (ok) cb?.invoke()
        pendingRetryText?.let { t ->
            pendingRetryText = null
            if (ok) Imki.send(t)
        }
        if (!ok && cb != null) toast("Izin ditolak")
    }

    private val overlayLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(this)) pendingAfterOverlay?.invoke()
        else toast("Tanpa izin ini IMKI gak bisa melayang di layar")
        pendingAfterOverlay = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Imki.brain.host = this
        handleIntent(intent)

        setContent {
            ImkiTheme {
                LaunchedEffect(Unit) { Imki.toast.collect { toast(it) } }
                LaunchedEffect(Unit) { Imki.uiActions.collect { doAction(it) } }
                BackHandler(enabled = screen != Screen.CHAT) { screen = Screen.CHAT }
                when (screen) {
                    Screen.CHAT -> ChatScreen(
                        onCopy = ::copy,
                        onOpenSettings = { screen = Screen.SETTINGS },
                        onOpenBarcode = { barcodeTab = 0; screen = Screen.BARCODE },
                        onMicPermission = { then -> withPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), then) },
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        onBack = { screen = Screen.CHAT },
                        onBubbleToggle = ::setBubble,
                        onWakeToggle = ::setWake,
                        toast = ::toast,
                    )
                    Screen.STUDENT -> StudentScreen(onBack = { screen = Screen.CHAT }, toast = ::toast)
                    Screen.TASKS -> TasksScreen(onBack = { screen = Screen.CHAT }, toast = ::toast)
                    Screen.EDIT -> androidx.compose.runtime.key(editKey) {
                        EditScreen(0, editPath, onBack = { screen = Screen.CHAT }, onSendTo = { p, t -> openImage(t, p) }, toast = ::toast)
                    }
                    Screen.MAPS -> androidx.compose.runtime.key(mapKey) {
                        MapsScreen(mapQuery, onBack = { screen = Screen.CHAT },
                            onLocationPermission = { then ->
                                withPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), then)
                            }, toast = ::toast)
                    }
                    Screen.IMAGE -> androidx.compose.runtime.key(imageKey) {
                        ImageScreen(imageTab, imagePath, onBack = { screen = Screen.CHAT }, toast = ::toast)
                    }
                    Screen.BARCODE -> BarcodeScreen(
                        startTab = barcodeTab,
                        onBack = { screen = Screen.CHAT },
                        onCopy = ::copy,
                        onCameraPermission = { then -> withPermissions(arrayOf(Manifest.permission.CAMERA), then) },
                    )
                }
            }
        }

        firstRun()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        visible = true
        Imki.appOpen.value = true
        Imki.brain.host = this
    }

    override fun onPause() {
        visible = false
        Imki.appOpen.value = false
        super.onPause()
    }

    private fun handleIntent(i: Intent?) {
        i?.getStringExtra(EXTRA_ACTION)?.let { doAction(it) }
        if (i?.action == Intent.ACTION_ASSIST) {
            withPermissions(arrayOf(Manifest.permission.RECORD_AUDIO)) { Imki.startListening() }
        }
        i?.removeExtra(EXTRA_ACTION)
    }

    private fun openImage(tab: Int, path: String?) {
        imageTab = tab; imagePath = path; imageKey++; screen = Screen.IMAGE
    }

    private fun doAction(a: String) {
        when (a) {
            "scan" -> { barcodeTab = 0; screen = Screen.BARCODE }
            "barcode_make" -> { barcodeTab = 1; screen = Screen.BARCODE }
            "settings" -> screen = Screen.SETTINGS
            "chat" -> screen = Screen.CHAT
            "student" -> screen = Screen.STUDENT
            "image" -> openImage(0, null)
            "video" -> openImage(3, null)
            "maps" -> { mapQuery = null; mapKey++; screen = Screen.MAPS }
            "edit" -> { editPath = null; editKey++; screen = Screen.EDIT }
            "tasks" -> screen = Screen.TASKS
            "listen" -> { screen = Screen.CHAT; withPermissions(arrayOf(Manifest.permission.RECORD_AUDIO)) { Imki.startListening() } }
            else -> if (a.startsWith("video:")) {
                id.imki.app.media.VideoJob.prefill.value = a.removePrefix("video:"); openImage(3, null)
            } else if (a.startsWith("edit:photo:")) {
                editPath = a.removePrefix("edit:photo:"); editKey++; screen = Screen.EDIT
            } else if (a.startsWith("maps:")) {
                mapQuery = a.removePrefix("maps:"); mapKey++; screen = Screen.MAPS
            } else if (a.startsWith("image:")) {
                val parts = a.split(":", limit = 3)
                openImage(if (parts[1] == "object") 2 else if (parts[1] == "bg") 1 else 0, parts.getOrNull(2))
            } else if (a.startsWith("student:")) {
                val parts = a.split(":", limit = 3)
                val type = runCatching { DocType.valueOf(parts[1]) }.getOrDefault(DocType.MAKALAH)
                StudentJob.prefill.value = type to parts.getOrElse(2) { "" }
                screen = Screen.STUDENT
            }
        }
    }

    /** Pertama kali dibuka: minta izin dasar, nyalain bola kalau diizinkan. */
    private fun firstRun() {
        val sp = getSharedPreferences("imki_first", MODE_PRIVATE)
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        if (!sp.getBoolean("asked", false)) {
            sp.edit().putBoolean("asked", true).apply()
            withPermissions(perms.toTypedArray()) {
                if (Imki.prefs.bubbleEnabled) setBubble(true)
            }
        } else if (Imki.prefs.bubbleEnabled || Imki.prefs.wakeEnabled) {
            if (Settings.canDrawOverlays(this) || !Imki.prefs.bubbleEnabled) {
                ImkiService.refresh(this)
            }
        }
    }

    private fun setBubble(on: Boolean) {
        if (!on) {
            Imki.prefs.bubbleEnabled = false
            ImkiService.hideBubble(this)
            return
        }
        val go = {
            Imki.prefs.bubbleEnabled = true
            ImkiService.showBubble(this)
        }
        if (Settings.canDrawOverlays(this)) go()
        else {
            toast("Izinkan \"Tampil di atas aplikasi lain\" buat IMKI")
            pendingAfterOverlay = go
            overlayLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    private fun setWake(on: Boolean) {
        if (!on) {
            Imki.prefs.wakeEnabled = false
            ImkiService.refresh(this)
            return
        }
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        withPermissions(perms.toTypedArray()) {
            Imki.prefs.wakeEnabled = true
            ImkiService.refresh(this)
            toast("Siap. Bilang \"IMKI please ON\" atau \"IMKI please OFF\". Download model suara ±40 MB sekali.")
        }
    }

    private fun withPermissions(perms: Array<String>, then: () -> Unit) {
        val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) then()
        else {
            pendingGranted = then
            permLauncher.launch(missing.toTypedArray())
        }
    }

    // CommandRouter.Host
    override fun requestPermissionThen(permission: String, retryText: String) {
        runOnUiThread {
            pendingRetryText = retryText
            pendingGranted = {}
            permLauncher.launch(arrayOf(permission))
        }
    }

    override fun requestOptional(permission: String) {
        runOnUiThread {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                pendingGranted = {}
                permLauncher.launch(arrayOf(permission))
            }
        }
    }

    private fun copy(text: String, msg: String) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("IMKI", text))
        if (Build.VERSION.SDK_INT < 33) toast(msg)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        const val EXTRA_ACTION = "imki_action"
        @Volatile var visible = false
    }
}
