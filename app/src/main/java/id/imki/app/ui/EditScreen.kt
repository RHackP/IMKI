package id.imki.app.ui

import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import id.imki.app.Attachments
import id.imki.app.FileActions
import id.imki.app.media.ImageTools
import id.imki.app.media.PhotoEdit
import id.imki.app.media.PhotoOps
import id.imki.app.media.VideoEdit
import id.imki.app.media.VideoOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** startTab 0 foto, 1 video. onSendTo(path, tab) buka alat Gambar (1 hapus BG, 2 hapus objek). */
@Composable
fun EditScreen(startTab: Int, startPath: String?, onBack: () -> Unit, onSendTo: (String, Int) -> Unit, toast: (String) -> Unit) {
    var tab by remember { mutableIntStateOf(startTab) }
    Column(Modifier.fillMaxSize().background(BgGradient).statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Kembali") }
            LiveFace(30.dp)
            Spacer(Modifier.width(8.dp))
            Text("Edit", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Foto") })
            Tab(tab == 1, { tab = 1 }, text = { Text("Video") })
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (tab == 0) PhotoTab(startPath, onSendTo, toast) else VideoTab(toast)
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(items: List<String>, sel: String?, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { FilterChip(it == sel, { onPick(it) }, label = { Text(it) }) }
    }
}

@Composable
private fun LabeledSlider(label: String, v: Float, range: ClosedFloatingPointRange<Float> = -1f..1f, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(84.dp), fontSize = 13.sp)
        Slider(v, onChange, Modifier.weight(1f), valueRange = range)
        Text(((v * 100).toInt()).toString(), Modifier.width(36.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ------------------------------------------------------------------ foto

private val ASPECTS = linkedMapOf("Bebas" to 0f, "1:1" to 1f, "4:5" to 0.8f, "3:4" to 0.75f, "16:9" to 16f / 9, "9:16" to 9f / 16)

@Composable
private fun PhotoTab(startPath: String?, onSendTo: (String, Int) -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember { mutableStateOf<Bitmap?>(null) } // resolusi penuh (maks 3000)
    var small by remember { mutableStateOf<Bitmap?>(null) } // buat pratinjau
    var e by remember { mutableStateOf(PhotoEdit()) }
    var tool by remember { mutableStateOf("Atur") }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<File?>(null) }
    var aspect by remember { mutableStateOf("Bebas") }

    fun load(path: String) {
        val b = ImageTools.load(path, 3000) ?: run { toast("Fotonya gak kebaca"); return }
        src = b
        val s = 1080f / max(b.width, b.height)
        small = if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true) else b
        e = PhotoEdit(); saved = null; aspect = "Bebas"
    }
    LaunchedEffect(startPath) { if (startPath != null) load(startPath) }
    LaunchedEffect(small, e, tool) {
        val sm = small ?: return@LaunchedEffect
        delay(30)
        preview = withContext(Dispatchers.Default) { PhotoOps.render(sm, e.copy(text = if (tool == "Teks") "" else e.text), withCrop = tool != "Potong") }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) Attachments.import(ctx, uri)?.let { load(it.path) }
    }

    OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
        Text(if (src == null) "Pilih foto" else "Ganti foto")
    }
    val p = preview ?: return
    val sm = small ?: return

    // pratinjau + interaksi (crop / geser teks)
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    val img = remember(p) { p.asImageBitmap() }
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(max(0.6f, p.width / p.height.toFloat())).clip(RoundedCornerShape(14.dp))
            .background(Color(0x22000000))
            .pointerInput(tool, p.width, p.height) {
                var handle = -1 // 0..3 sudut, 4 geser
                detectDragGestures(
                    onDragStart = { o ->
                        val s = min(size.width / p.width.toFloat(), size.height / p.height.toFloat())
                        val dx = (size.width - p.width * s) / 2; val dy = (size.height - p.height * s) / 2
                        if (tool == "Potong") {
                            val c = e.crop
                            val pts = listOf(c.left to c.top, c.right to c.top, c.left to c.bottom, c.right to c.bottom)
                                .map { Offset(dx + it.first * p.width * s, dy + it.second * p.height * s) }
                            handle = pts.indexOfFirst { (it - o).getDistance() < 70f }.let { if (it < 0) 4 else it }
                        }
                    },
                ) { ch, drag ->
                    val s = min(size.width / p.width.toFloat(), size.height / p.height.toFloat())
                    val fx = drag.x / (p.width * s); val fy = drag.y / (p.height * s)
                    if (tool == "Teks") {
                        e = e.copy(textX = (e.textX + fx).coerceIn(0f, 1f), textY = (e.textY + fy).coerceIn(0f, 1f))
                    } else if (tool == "Potong") {
                        val c = RectF(e.crop)
                        val minS = 0.08f
                        when (handle) {
                            4 -> {
                                val mx = fx.coerceIn(-c.left, 1f - c.right); val my = fy.coerceIn(-c.top, 1f - c.bottom)
                                c.offset(mx, my)
                            }
                            0 -> { c.left = (c.left + fx).coerceIn(0f, c.right - minS); c.top = (c.top + fy).coerceIn(0f, c.bottom - minS) }
                            1 -> { c.right = (c.right + fx).coerceIn(c.left + minS, 1f); c.top = (c.top + fy).coerceIn(0f, c.bottom - minS) }
                            2 -> { c.left = (c.left + fx).coerceIn(0f, c.right - minS); c.bottom = (c.bottom + fy).coerceIn(c.top + minS, 1f) }
                            3 -> { c.right = (c.right + fx).coerceIn(c.left + minS, 1f); c.bottom = (c.bottom + fy).coerceIn(c.top + minS, 1f) }
                        }
                        val a = ASPECTS[aspect] ?: 0f
                        if (a > 0f && handle in 0..3) {
                            // jaga rasio: tinggi ngikut lebar
                            val wPx = c.width() * p.width
                            val hFrac = (wPx / a) / p.height
                            if (handle >= 2) c.bottom = (c.top + hFrac).coerceAtMost(1f) else c.top = (c.bottom - hFrac).coerceAtLeast(0f)
                        }
                        e = e.copy(crop = c)
                    }
                    ch.consume()
                }
            }
    ) {
        size = IntSize(this.size.width.toInt(), this.size.height.toInt())
        val s = min(this.size.width / p.width, this.size.height / p.height)
        val dx = (this.size.width - p.width * s) / 2; val dy = (this.size.height - p.height * s) / 2
        drawImage(img, dstOffset = IntOffset(dx.toInt(), dy.toInt()), dstSize = IntSize((p.width * s).toInt(), (p.height * s).toInt()))
        if (tool == "Potong") {
            val c = e.crop
            val l = dx + c.left * p.width * s; val t = dy + c.top * p.height * s
            val r = dx + c.right * p.width * s; val b = dy + c.bottom * p.height * s
            val dim = Color(0x99000000)
            drawRect(dim, Offset(dx, dy), Size(p.width * s, t - dy))
            drawRect(dim, Offset(dx, b), Size(p.width * s, dy + p.height * s - b))
            drawRect(dim, Offset(dx, t), Size(l - dx, b - t))
            drawRect(dim, Offset(r, t), Size(dx + p.width * s - r, b - t))
            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(3f))
            for (i in 1..2) {
                drawLine(Color(0x88FFFFFF), Offset(l + (r - l) * i / 3, t), Offset(l + (r - l) * i / 3, b), 1.5f)
                drawLine(Color(0x88FFFFFF), Offset(l, t + (b - t) * i / 3), Offset(r, t + (b - t) * i / 3), 1.5f)
            }
            listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { drawCircle(Color.White, 12f, it) }
        }
        if (tool == "Teks" && e.text.isNotBlank()) {
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = e.textColor; textSize = p.width * s * e.textSize; textAlign = android.graphics.Paint.Align.CENTER
                typeface = android.graphics.Typeface.DEFAULT_BOLD; setShadowLayer(textSize * 0.12f, 0f, 2f, 0xAA000000.toInt())
            }
            val lines = e.text.split("\n"); val lh = paint.textSize * 1.15f
            var y = dy + e.textY * p.height * s - (lines.size - 1) * lh / 2
            lines.forEach { line -> drawContext.canvas.nativeCanvas.drawText(line, dx + e.textX * p.width * s, y, paint); y += lh }
        }
    }

    Chips(listOf("Atur", "Filter", "Potong", "Putar", "Teks"), tool) { tool = it }
    when (tool) {
        "Atur" -> Column {
            LabeledSlider("Kecerahan", e.brightness) { e = e.copy(brightness = it) }
            LabeledSlider("Kontras", e.contrast) { e = e.copy(contrast = it) }
            LabeledSlider("Saturasi", e.saturation) { e = e.copy(saturation = it) }
            LabeledSlider("Hangat", e.warmth) { e = e.copy(warmth = it) }
        }
        "Filter" -> Chips(PhotoOps.FILTERS, e.filter) { e = e.copy(filter = it) }
        "Potong" -> {
            Chips(ASPECTS.keys.toList(), aspect) { k ->
                aspect = k
                val a = ASPECTS[k] ?: 0f
                val o = PhotoOps.oriented(sm, e)
                e = e.copy(crop = if (a <= 0f) RectF(0f, 0f, 1f, 1f) else {
                    val imgA = o.width / o.height.toFloat()
                    if (a > imgA) { val h = imgA / a; RectF(0f, (1 - h) / 2, 1f, (1 + h) / 2) } else { val w = a / imgA; RectF((1 - w) / 2, 0f, (1 + w) / 2, 1f) }
                })
            }
            Text("Geser kotak buat mindahin, tarik sudutnya buat ubah ukuran.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        "Putar" -> Row {
            IconButton(onClick = { e = e.copy(rotation = (e.rotation + 270) % 360, crop = RectF(0f, 0f, 1f, 1f)) }) { Icon(Icons.AutoMirrored.Outlined.RotateLeft, "Putar kiri") }
            IconButton(onClick = { e = e.copy(rotation = (e.rotation + 90) % 360, crop = RectF(0f, 0f, 1f, 1f)) }) { Icon(Icons.AutoMirrored.Outlined.RotateRight, "Putar kanan") }
            IconButton(onClick = { e = e.copy(flipH = !e.flipH) }) { Icon(Icons.Outlined.Flip, "Balik") }
        }
        "Teks" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(e.text, { e = e.copy(text = it) }, Modifier.fillMaxWidth(), label = { Text("Tulisan") })
            LabeledSlider("Ukuran", e.textSize, 0.03f..0.2f) { e = e.copy(textSize = it) }
            Chips(listOf("Putih", "Hitam", "Kuning", "Ungu", "Merah"), null) { c ->
                e = e.copy(textColor = when (c) { "Hitam" -> 0xFF000000; "Kuning" -> 0xFFFFD43B; "Ungu" -> 0xFFA996FF; "Merah" -> 0xFFFF4D4D; else -> 0xFFFFFFFF }.toInt())
            }
            Text("Geser tulisan langsung di foto.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = !saving, onClick = {
            val s = src ?: return@Button
            saving = true
            scope.launch {
                saved = withContext(Dispatchers.Default) { ImageTools.save(ctx, PhotoOps.render(s, e), png = false) }
                saving = false; toast("Hasil siap")
            }
        }, colors = ButtonDefaults.buttonColors(containerColor = ImkiPurple, contentColor = Color.White)) { Text(if (saving) "Nyimpen…" else "Jadikan hasil") }
        TextButton(onClick = { e = PhotoEdit(); aspect = "Bebas" }) { Text("Reset") }
    }
    saved?.let { f ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { val w = FileActions.saveToDevice(ctx, f); toast(if (w != null) "Tersimpan di $w" else "Gagal nyimpen") }) { Text("Simpan") }
            OutlinedButton(onClick = { FileActions.share(ctx, f) }) { Text("Bagikan") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onSendTo(f.absolutePath, 1) }) { Text("Lanjut hapus BG") }
            TextButton(onClick = { onSendTo(f.absolutePath, 2) }) { Text("Lanjut hapus objek") }
        }
    }
}

// ------------------------------------------------------------------ video

@OptIn(UnstableApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun VideoTab(toast: (String) -> Unit) {
    val ctx = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var duration by remember { mutableFloatStateOf(0f) } // detik
    var range by remember { mutableStateOf(0f..0f) }
    var e by remember { mutableStateOf(VideoEdit()) }
    var progress by remember { mutableIntStateOf(-1) }
    var result by remember { mutableStateOf<File?>(null) }
    val player = remember { ExoPlayer.Builder(ctx).build() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(uri) {
        val u = uri ?: return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(u)); player.prepare()
        // tunggu durasi
        repeat(40) {
            if (player.duration > 0) { duration = player.duration / 1000f; range = 0f..duration; return@LaunchedEffect }
            delay(150)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) { uri = u; e = VideoEdit(); result = null }
    }
    OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }) {
        Text(if (uri == null) "Pilih video" else "Ganti video")
    }
    if (uri == null) {
        Text("Potong, bisukan, putar, kecilin ukuran, dan atur warna video. Semua diproses di HP.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    AndroidView({ PlayerView(it).apply { this.player = player; useController = true } },
        Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(14.dp)).background(Color.Black))
    if (duration > 0f) {
        Text("Potong: ${fmt(range.start)} – ${fmt(range.endInclusive)}  (${fmt(range.endInclusive - range.start)})", fontSize = 13.sp)
        RangeSlider(range, { r -> range = r; player.seekTo((r.start * 1000).toLong()) }, valueRange = 0f..duration)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Bisukan suara", Modifier.weight(1f)); Switch(e.mute, { e = e.copy(mute = it) })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Hitam putih", Modifier.weight(1f)); Switch(e.grayscale, { e = e.copy(grayscale = it) })
    }
    Text("Putar", fontSize = 13.sp)
    Chips(listOf("0°", "90°", "180°", "270°"), "${e.rotation}°") { e = e.copy(rotation = it.removeSuffix("°").toInt()) }
    Text("Ukuran", fontSize = 13.sp)
    Chips(listOf("Asli", "720p", "480p"), if (e.height == 0) "Asli" else "${e.height}p") { e = e.copy(height = if (it == "Asli") 0 else it.removeSuffix("p").toInt()) }
    LabeledSlider("Kecerahan", e.brightness) { e = e.copy(brightness = it) }
    LabeledSlider("Kontras", e.contrast) { e = e.copy(contrast = it) }
    LabeledSlider("Saturasi", e.saturation) { e = e.copy(saturation = it) }
    if (progress >= 0) {
        LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth(), color = ImkiPurpleLight)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lagi proses… $progress%", Modifier.weight(1f), fontSize = 13.sp)
            TextButton(onClick = { VideoOps.cancel(); progress = -1 }) { Text("Batal") }
        }
    } else Button(onClick = {
        val u = uri ?: return@Button
        player.pause()
        progress = 0; result = null
        val full = abs(range.endInclusive - duration) < 0.05f
        VideoOps.export(
            ctx, u,
            e.copy(startMs = (range.start * 1000).toLong(), endMs = if (full) Long.MIN_VALUE else (range.endInclusive * 1000).toLong()),
            ImageTools.newFile(ctx, "mp4"),
            onProgress = { progress = it },
            onDone = { f -> progress = -1; result = f; toast("Video selesai") },
            onError = { m -> progress = -1; toast(m) },
        )
    }, colors = ButtonDefaults.buttonColors(containerColor = ImkiPurple, contentColor = Color.White)) { Text("Proses video") }
    result?.let { f ->
        Text("${f.name} • ${f.length() / 1024 / 1024} MB", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { FileActions.open(ctx, f) }) { Text("Putar") }
            OutlinedButton(onClick = { val w = FileActions.saveToDevice(ctx, f); toast(if (w != null) "Tersimpan di $w" else "Gagal nyimpen") }) { Text("Simpan") }
            OutlinedButton(onClick = { FileActions.share(ctx, f) }) { Text("Bagikan") }
        }
    }
}

private fun fmt(s: Float): String { val t = s.toInt(); return "%d:%02d".format(t / 60, t % 60) }
