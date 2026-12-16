package id.imki.app.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.imki.app.Attachments
import id.imki.app.FileActions
import id.imki.app.media.BgRemove
import id.imki.app.media.ImageTools
import id.imki.app.media.Inpaint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** startTab: 0 bikin, 1 hapus background, 2 hapus objek. */
@Composable
fun ImageScreen(startTab: Int, startPath: String?, onBack: () -> Unit, toast: (String) -> Unit) {
    var tab by remember { mutableIntStateOf(startTab) }
    var handoff by remember { mutableStateOf(startPath) }
    Column(Modifier.fillMaxSize().background(BgGradient).statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Kembali") }
            LiveFace(30.dp)
            Spacer(Modifier.width(8.dp))
            Text("Gambar", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Bikin") })
            Tab(tab == 1, { tab = 1 }, text = { Text("Hapus BG") })
            Tab(tab == 2, { tab = 2 }, text = { Text("Hapus objek") })
            Tab(tab == 3, { tab = 3 }, text = { Text("Video") })
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = tab == 0 || tab == 3).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (tab) {
                0 -> GenTab(toast) { path, t -> handoff = path; tab = t }
                1 -> BgTab(handoff, toast)
                2 -> ObjectTab(handoff, toast)
                else -> VideoGenTab(toast)
            }
        }
    }
}

@Composable
private fun Box2(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color(0x1AFFFFFF), RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipRow(items: List<String>, sel: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { FilterChip(it == sel, { onPick(it) }, label = { Text(it) }) }
    }
}

@Composable
private fun SaveShareRow(file: File?, toast: (String) -> Unit, extra: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    if (file == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = {
            val w = FileActions.saveToDevice(ctx, file); toast(if (w != null) "Tersimpan di $w" else "Gagal nyimpen")
        }) { Text("Simpan") }
        OutlinedButton(onClick = { FileActions.share(ctx, file) }) { Text("Bagikan") }
        extra()
    }
}

// ------------------------------------------------------------------ bikin gambar

@Composable
private fun GenTab(toast: (String) -> Unit, sendTo: (String, Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf("") }
    var style by remember { mutableStateOf("Bebas") }
    var ratio by remember { mutableStateOf("1:1") }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val results = remember {
        mutableStateListOf<File>().apply {
            addAll(ImageTools.dir(ctx).listFiles().orEmpty().filter { it.extension == "jpg" || it.extension == "png" }
                .sortedByDescending { it.lastModified() }.take(12))
        }
    }
    Box2 {
        OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), label = { Text("Mau gambar apa?") },
            placeholder = { Text("mis. kucing oren pakai jas hujan di jalanan Jakarta waktu hujan") }, minLines = 2)
        Text("Gaya", color = ImkiCyan, fontWeight = FontWeight.Bold)
        ChipRow(ImageTools.STYLES.keys.toList(), style) { style = it }
        Text("Ukuran", color = ImkiCyan, fontWeight = FontWeight.Bold)
        ChipRow(ImageTools.RATIOS.keys.toList(), ratio) { ratio = it }
        Button(
            enabled = !working,
            onClick = {
                if (prompt.isBlank()) { toast("Tulis dulu mau gambar apa"); return@Button }
                working = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { ImageTools.generate(ctx, prompt.trim(), style, ratio) { s -> status = s } }
                    }
                    working = false; status = ""
                    r.onSuccess { results.add(0, it) }.onFailure { toast(it.message ?: "Gagal bikin gambar") }
                }
            },
            modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ImkiPurple, contentColor = Color.White),
        ) { Text(if (working) "Lagi ngegambar…" else "Bikin gambar", fontWeight = FontWeight.Bold) }
        if (working) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = ImkiPurpleLight)
            Text(status, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("Gratis tanpa key. Layanan gratisnya cuma bisa 1 gambar tiap ±45 detik, jadi kadang perlu antre sebentar.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    results.forEach { f ->
        val bmp = remember(f) { Attachments.thumbnail(f.absolutePath, 1000) }
        Box2 {
            if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { FileActions.open(ctx, f) },
                contentScale = ContentScale.FillWidth)
            SaveShareRow(f, toast) {
                TextButton(onClick = { sendTo(f.absolutePath, 1) }) { Text("Hapus BG") }
            }
            TextButton(onClick = { f.delete(); results.remove(f) }) { Text("Hapus gambar ini", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

// ------------------------------------------------------------------ kanvas dengan kuas

private class Fit(val scale: Float, val dx: Float, val dy: Float)

private fun fit(bw: Int, bh: Int, size: IntSize): Fit {
    val s = min(size.width / bw.toFloat(), size.height / bh.toFloat())
    return Fit(s, (size.width - bw * s) / 2, (size.height - bh * s) / 2)
}

private fun DrawScope.checker(f: Fit, bw: Int, bh: Int) {
    val cell = 16f
    val x0 = f.dx; val y0 = f.dy; val w = bw * f.scale; val h = bh * f.scale
    drawRect(Color(0xFFEDEDF3), Offset(x0, y0), Size(w, h))
    var y = 0f; var row = 0
    while (y < h) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < w) {
            drawRect(Color(0xFFCFCFDC), Offset(x0 + x, y0 + y), Size(min(cell, w - x), min(cell, h - y)))
            x += cell * 2
        }
        y += cell; row++
    }
}

/**
 * Tampilkan [base] (+ [overlay]) pas di kotak, dan teruskan coretan jari ke [onPaint] dalam koordinat piksel gambar.
 */
@Composable
private fun BrushCanvas(
    base: Bitmap, overlay: Bitmap?, version: Int, checker: Boolean,
    brushPx: Float, onPaint: (Float, Float, Float, Float) -> Unit, onEnd: () -> Unit,
) {
    var size by remember { mutableStateOf(IntSize(1, 1)) }
    var cursor by remember { mutableStateOf<Offset?>(null) }
    val baseImg = remember(base, version) { base.asImageBitmap() }
    val overImg = remember(overlay, version) { overlay?.asImageBitmap() }
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(max(0.6f, base.width / base.height.toFloat()))
            .clip(RoundedCornerShape(14.dp)).background(Color(0x22000000))
            .pointerInput(base) {
                detectTapGestures { p ->
                    val f = fit(base.width, base.height, size)
                    val x = (p.x - f.dx) / f.scale; val y = (p.y - f.dy) / f.scale
                    onPaint(x, y, x, y); onEnd()
                }
            }
            .pointerInput(base) {
                var last: Offset? = null
                detectDragGestures(
                    onDragStart = { p -> last = p; cursor = p },
                    onDragEnd = { last = null; cursor = null; onEnd() },
                    onDragCancel = { last = null; cursor = null; onEnd() },
                ) { change, _ ->
                    val f = fit(base.width, base.height, size)
                    val p = change.position; val l = last ?: p
                    onPaint((l.x - f.dx) / f.scale, (l.y - f.dy) / f.scale, (p.x - f.dx) / f.scale, (p.y - f.dy) / f.scale)
                    last = p; cursor = p
                }
            }
    ) {
        size = IntSize(this.size.width.toInt(), this.size.height.toInt())
        val f = fit(base.width, base.height, size)
        if (checker) checker(f, base.width, base.height)
        val dst = IntSize((base.width * f.scale).toInt().coerceAtLeast(1), (base.height * f.scale).toInt().coerceAtLeast(1))
        drawImage(baseImg, dstOffset = IntOffset(f.dx.toInt(), f.dy.toInt()), dstSize = dst)
        overImg?.let { drawImage(it, dstOffset = IntOffset(f.dx.toInt(), f.dy.toInt()), dstSize = dst) }
        cursor?.let { drawCircle(Color.White, brushPx * f.scale, it, style = Stroke(2f)) }
    }
}

@Composable
private fun PickButton(label: String, onPicked: (String) -> Unit) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) Attachments.import(ctx, uri)?.let { onPicked(it.path) }
    }
    OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(label) }
}

// ------------------------------------------------------------------ hapus background

@Composable
private fun BgTab(startPath: String?, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember { mutableStateOf<Bitmap?>(null) }
    var mask by remember { mutableStateOf<FloatArray?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var keep by remember { mutableStateOf(true) }
    var brush by remember { mutableFloatStateOf(28f) }
    var bg by remember { mutableStateOf("Transparan") }
    var saved by remember { mutableStateOf<File?>(null) }
    val bgs = linkedMapOf<String, Int?>("Transparan" to null, "Putih" to 0xFFFFFFFF.toInt(), "Hitam" to 0xFF000000.toInt(),
        "Ungu" to 0xFF7B5CFF.toInt(), "Biru" to 0xFF2E6BFF.toInt(), "Merah" to 0xFFD62828.toInt(), "Blur" to null)

    fun load(path: String) {
        val b = ImageTools.load(path, 1600) ?: run { toast("Fotonya gak kebaca"); return }
        src = b; mask = null; preview = null; saved = null; busy = true
        scope.launch {
            runCatching {
                val m = BgRemove.mask(ctx, b) { status = it }
                val r = withContext(Dispatchers.Default) { BgRemove.refine(m, b.width, b.height) }
                mask = r
                preview = withContext(Dispatchers.Default) { BgRemove.compose(b, r, null) }
                version++
            }.onFailure { toast(it.message ?: "Gagal hapus background") }
            busy = false; status = ""
        }
    }
    LaunchedEffect(startPath) { if (startPath != null) load(startPath) }

    Box2 {
        Text("Pilih foto, IMKI pisahin objek utamanya. Rapiin tepi pakai kuas: Kembalikan buat bagian yang ikut kehapus, Hapus buat sisa background.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PickButton(if (src == null) "Pilih foto" else "Ganti foto") { load(it) }
    }
    val s = src; val m = mask; val p = preview
    if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth(), color = ImkiPurpleLight); Text(status, fontSize = 13.sp) }
    if (s != null && m != null && p != null) {
        BrushCanvas(p, null, version, checker = true, brushPx = brush,
            onPaint = { x0, y0, x1, y1 ->
                paintMask(m, s.width, s.height, x0, y0, x1, y1, brush, if (keep) 1f else 0f)
                updatePreview(s, m, p, x0, y0, x1, y1, brush)
                version++
            },
            onEnd = { saved = null })
        ChipRow(listOf("Kembalikan", "Hapus"), if (keep) "Kembalikan" else "Hapus") { keep = it == "Kembalikan" }
        Text("Ukuran kuas", fontSize = 13.sp)
        Slider(brush, { brush = it }, valueRange = 6f..90f)
        Text("Latar hasil", color = ImkiCyan, fontWeight = FontWeight.Bold)
        ChipRow(bgs.keys.toList(), bg) { bg = it; saved = null }
        Button(onClick = {
            scope.launch {
                val out = withContext(Dispatchers.Default) {
                    if (bg == "Blur") BgRemove.compose(s, m, null, BgRemove.blur(s)) else BgRemove.compose(s, m, bgs[bg])
                }
                saved = withContext(Dispatchers.IO) { ImageTools.save(ctx, out, png = bg == "Transparan") }
                toast("Hasil siap")
            }
        }, colors = ButtonDefaults.buttonColors(containerColor = ImkiPurple, contentColor = Color.White)) { Text("Jadikan hasil") }
        SaveShareRow(saved, toast)
    }
}

private fun paintMask(m: FloatArray, w: Int, h: Int, x0: Float, y0: Float, x1: Float, y1: Float, r: Float, v: Float) {
    val steps = max(1, (kotlin.math.hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()) / (r / 3)).toInt())
    for (k in 0..steps) {
        val cx = x0 + (x1 - x0) * k / steps; val cy = y0 + (y1 - y0) * k / steps
        val xa = max(0, (cx - r).toInt()); val xb = min(w - 1, (cx + r).toInt())
        val ya = max(0, (cy - r).toInt()); val yb = min(h - 1, (cy + r).toInt())
        for (y in ya..yb) for (x in xa..xb) {
            val d = kotlin.math.hypot((x - cx).toDouble(), (y - cy).toDouble()).toFloat()
            if (d > r) continue
            // tepi kuas halus
            val a = ((r - d) / (r * 0.35f)).coerceIn(0f, 1f)
            val i = y * w + x
            m[i] = m[i] + (v - m[i]) * a
        }
    }
}

private fun updatePreview(src: Bitmap, m: FloatArray, preview: Bitmap, x0: Float, y0: Float, x1: Float, y1: Float, r: Float) {
    val w = src.width; val h = src.height
    val xa = max(0, (min(x0, x1) - r - 1).toInt()); val xb = min(w - 1, (max(x0, x1) + r + 1).toInt())
    val ya = max(0, (min(y0, y1) - r - 1).toInt()); val yb = min(h - 1, (max(y0, y1) + r + 1).toInt())
    if (xb < xa || yb < ya) return
    val rw = xb - xa + 1; val rh = yb - ya + 1
    val px = IntArray(rw * rh)
    src.getPixels(px, 0, rw, xa, ya, rw, rh)
    for (y in 0 until rh) for (x in 0 until rw) {
        val a = (m[(y + ya) * w + x + xa].coerceIn(0f, 1f) * 255).toInt()
        val i = y * rw + x
        px[i] = (a shl 24) or (px[i] and 0xFFFFFF)
    }
    preview.setPixels(px, 0, rw, xa, ya, rw, rh)
}

// ------------------------------------------------------------------ hapus objek

@Composable
private fun ObjectTab(startPath: String?, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var img by remember { mutableStateOf<Bitmap?>(null) }
    var overlay by remember { mutableStateOf<Bitmap?>(null) }
    var hole by remember { mutableStateOf<BooleanArray?>(null) }
    val undo = remember { mutableStateListOf<Bitmap>() }
    var version by remember { mutableIntStateOf(0) }
    var brush by remember { mutableFloatStateOf(24f) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var saved by remember { mutableStateOf<File?>(null) }
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FF3B6B.toInt(); xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    }

    fun reset(b: Bitmap) {
        img = b
        overlay = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        hole = BooleanArray(b.width * b.height)
        saved = null; version++
    }
    LaunchedEffect(startPath) { if (startPath != null) ImageTools.load(startPath, 1600)?.let { undo.clear(); reset(it) } }

    Box2 {
        Text("Coret objek yang mau dihilangin (orang, tulisan, sampah, dll.), terus tekan Hapus. Semua diproses di HP, gak perlu internet.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PickButton(if (img == null) "Pilih foto" else "Ganti foto") { p -> ImageTools.load(p, 1600)?.let { undo.clear(); reset(it) } ?: toast("Fotonya gak kebaca") }
    }
    val b = img; val o = overlay; val hm = hole
    if (b != null && o != null && hm != null) {
        BrushCanvas(b, o, version, checker = false, brushPx = brush,
            onPaint = { x0, y0, x1, y1 ->
                if (busy) return@BrushCanvas
                val c = android.graphics.Canvas(o)
                paint.strokeWidth = brush * 2; paint.strokeCap = Paint.Cap.ROUND
                c.drawLine(x0, y0, x1, y1, paint); c.drawCircle(x1, y1, brush, paint)
                markHole(hm, b.width, b.height, x0, y0, x1, y1, brush)
                version++
            },
            onEnd = {})
        Text("Ukuran kuas", fontSize = 13.sp)
        Slider(brush, { brush = it }, valueRange = 6f..80f)
        if (busy) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = ImkiPurpleLight)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = !busy, onClick = {
                if (hm.none { it }) { toast("Coret dulu objeknya"); return@Button }
                busy = true; progress = 0f
                scope.launch {
                    val out = withContext(Dispatchers.Default) {
                        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
                        val res = Inpaint.run(px, b.width, b.height, hm) { progress = it }
                        Bitmap.createBitmap(res, b.width, b.height, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
                    }
                    undo.add(b); if (undo.size > 6) undo.removeAt(0)
                    reset(out)
                    saved = withContext(Dispatchers.IO) { ImageTools.save(ctx, out, png = false) }
                    busy = false
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = ImkiPurple, contentColor = Color.White)) { Text(if (busy) "Lagi dihapus…" else "Hapus") }
            TextButton(enabled = !busy, onClick = { o.eraseColor(0); hm.fill(false); version++ }) { Text("Bersihin coretan") }
            if (undo.isNotEmpty()) IconButton(enabled = !busy, onClick = { reset(undo.removeAt(undo.lastIndex)) }) {
                Icon(Icons.AutoMirrored.Outlined.Undo, "Urungkan")
            }
        }
        SaveShareRow(saved, toast)
        Text("Tips: coret sedikit lebih lebar dari objeknya. Objek besar lebih bagus dihapus bertahap.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun markHole(m: BooleanArray, w: Int, h: Int, x0: Float, y0: Float, x1: Float, y1: Float, r: Float) {
    val steps = max(1, (kotlin.math.hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()) / (r / 3)).toInt())
    val r2 = r * r
    for (k in 0..steps) {
        val cx = x0 + (x1 - x0) * k / steps; val cy = y0 + (y1 - y0) * k / steps
        for (y in max(0, (cy - r).toInt())..min(h - 1, (cy + r).toInt()))
            for (x in max(0, (cx - r).toInt())..min(w - 1, (cx + r).toInt()))
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r2) m[y * w + x] = true
    }
}

// ------------------------------------------------------------------ video dari gambar AI

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun VideoGenTab(toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val job = id.imki.app.media.VideoJob
    val running by job.running.collectAsState()
    val status by job.status.collectAsState()
    val progress by job.progress.collectAsState()
    val result by job.result.collectAsState()
    val error by job.error.collectAsState()
    var idea by remember { mutableStateOf(job.prefill.value.orEmpty()) }
    var style by remember { mutableStateOf("Bebas") }
    var ratio by remember { mutableStateOf("9:16") }
    var seconds by remember { mutableIntStateOf(10) }
    var captions by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { job.prefill.value = null }

    Box2 {
        OutlinedTextField(idea, { idea = it }, Modifier.fillMaxWidth(), label = { Text("Video tentang apa?") },
            placeholder = { Text("mis. kucing astronot jalan-jalan di bulan") }, minLines = 2, enabled = !running)
        Text("Gaya", color = ImkiCyan, fontWeight = FontWeight.Bold)
        ChipRow(ImageTools.STYLES.keys.toList(), style) { style = it }
        Text("Ukuran", color = ImkiCyan, fontWeight = FontWeight.Bold)
        ChipRow(id.imki.app.media.VideoGen.RATIOS.keys.toList(), ratio) { ratio = it }
        Text("Durasi", color = ImkiCyan, fontWeight = FontWeight.Bold)
        ChipRow(id.imki.app.media.VideoGen.DURATIONS.keys.map { "$it detik" }, "$seconds detik") { seconds = it.removeSuffix(" detik").toInt() }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tulisan per adegan", Modifier.weight(1f)); androidx.compose.material3.Switch(captions, { captions = it })
        }
        if (running) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = ImkiPurpleLight)
            Text(status, fontSize = 13.sp)
            TextButton(onClick = { job.cancel() }) { Text("Batalkan") }
        } else Button(
            onClick = { if (idea.isBlank()) toast("Tulis dulu idenya") else job.start(idea.trim(), style, ratio, seconds, captions) },
            modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ImkiPurple, contentColor = Color.White),
        ) { Text("Bikin video", fontWeight = FontWeight.Bold) }
        Text("Video dibuat dari beberapa gambar AI yang dianimasiin (zoom, geser, transisi). Objeknya gak gerak beneran. Karena layanan gambarnya gratis, tiap adegan antre ±45 detik, jadi video 10 detik butuh sekitar 2-3 menit. Boleh ditinggal, tetap jalan.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    error?.let { Text("Gagal: $it", color = Color(0xFFFF8A8A)) }
    result?.let { f ->
        Box2 {
            Text("Videonya jadi!", fontWeight = FontWeight.Bold)
            Text("${f.name} • ${(f.length() / 1024).coerceAtLeast(1)} KB", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { FileActions.open(ctx, f) }) { Text("Putar") }
                OutlinedButton(onClick = { val w = FileActions.saveToDevice(ctx, f); toast(if (w != null) "Tersimpan di $w" else "Gagal nyimpen") }) { Text("Simpan") }
                OutlinedButton(onClick = { FileActions.share(ctx, f) }) { Text("Bagikan") }
            }
        }
    }
}
