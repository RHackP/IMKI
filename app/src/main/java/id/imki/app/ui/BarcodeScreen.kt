package id.imki.app.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.util.concurrent.Executors

data class ScanResult(val value: String, val format: String, val isUrl: Boolean)

@Composable
fun BarcodeScreen(
    startTab: Int,
    onBack: () -> Unit,
    onCopy: (String, String) -> Unit,
    onCameraPermission: (() -> Unit) -> Unit,
) {
    var tab by remember { mutableIntStateOf(startTab) }
    Column(Modifier.fillMaxSize().background(BgGradient).statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Kembali") }
            Text("Barcode & QR", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Scan") })
            Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Bikin") })
        }
        if (tab == 0) ScanTab(onCopy, onCameraPermission) else MakeTab(onCopy)
    }
}

private fun formatName(f: Int) = when (f) {
    Barcode.FORMAT_QR_CODE -> "QR Code"
    Barcode.FORMAT_EAN_13 -> "EAN-13"
    Barcode.FORMAT_EAN_8 -> "EAN-8"
    Barcode.FORMAT_UPC_A -> "UPC-A"
    Barcode.FORMAT_UPC_E -> "UPC-E"
    Barcode.FORMAT_CODE_128 -> "Code 128"
    Barcode.FORMAT_CODE_39 -> "Code 39"
    Barcode.FORMAT_CODE_93 -> "Code 93"
    Barcode.FORMAT_CODABAR -> "Codabar"
    Barcode.FORMAT_ITF -> "ITF"
    Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
    Barcode.FORMAT_PDF417 -> "PDF417"
    Barcode.FORMAT_AZTEC -> "Aztec"
    else -> "Barcode"
}

private fun toResult(b: Barcode): ScanResult? {
    val v = b.rawValue ?: b.displayValue ?: return null
    return ScanResult(v, formatName(b.format), b.valueType == Barcode.TYPE_URL || v.startsWith("http"))
}

@Composable
private fun ScanTab(onCopy: (String, String) -> Unit, onCameraPermission: (() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    var result by remember { mutableStateOf<ScanResult?>(null) }
    var camOk by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var galleryMsg by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            try {
                val img = InputImage.fromFilePath(ctx, uri)
                BarcodeScanning.getClient().process(img)
                    .addOnSuccessListener { list ->
                        val r = list.firstNotNullOfOrNull { toResult(it) }
                        if (r != null) result = r else galleryMsg = "Gak ada barcode di gambar itu."
                    }
                    .addOnFailureListener { galleryMsg = "Gagal baca gambar." }
            } catch (e: Exception) {
                galleryMsg = "Gagal buka gambar."
            }
        }
    }

    if (!camOk) {
        DisposableEffect(Unit) {
            onCameraPermission { camOk = true }
            onDispose { }
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        val r = result
        if (r == null) {
            Box(
                Modifier.fillMaxWidth().weight(1f).background(Color.Black, RoundedCornerShape(20.dp))
                    .border(2.dp, ImkiGradient, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (camOk) CameraScanner(torch) { result = it }
                else Text("Butuh izin kamera", color = Color.White)
                Box(Modifier.size(230.dp).border(3.dp, ImkiCyan.copy(alpha = 0.8f), RoundedCornerShape(24.dp)))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Arahkan kamera ke barcode / QR. Jalan tanpa internet.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (galleryMsg.isNotBlank()) Text(galleryMsg, color = ImkiPink, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = { torch = !torch }) {
                    Icon(if (torch) Icons.Outlined.FlashlightOff else Icons.Outlined.FlashlightOn, null)
                    Spacer(Modifier.width(6.dp)); Text(if (torch) "Senter mati" else "Senter")
                }
                OutlinedButton(onClick = {
                    galleryMsg = ""
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Icon(Icons.Outlined.Image, null); Spacer(Modifier.width(6.dp)); Text("Dari galeri")
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                    .background(Color(0x22FFFFFF), RoundedCornerShape(20.dp)).padding(16.dp)
            ) {
                Text(r.format, color = ImkiCyan, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                SelectionContainer { Text(r.value, fontSize = 18.sp) }
            }
            Spacer(Modifier.height(10.dp))
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onCopy(r.value, "Isi barcode disalin") }) {
                    Icon(Icons.Outlined.ContentCopy, null); Spacer(Modifier.width(6.dp)); Text("Salin")
                }
                if (r.isUrl) OutlinedButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.value))) }
                }) { Icon(Icons.Outlined.OpenInBrowser, null); Spacer(Modifier.width(6.dp)); Text("Buka") }
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r.value), "Bagikan"))
                }) { Icon(Icons.Outlined.Share, null); Spacer(Modifier.width(6.dp)); Text("Bagikan") }
                OutlinedButton(onClick = { result = null }) { Text("Scan lagi") }
            }
        }
    }
}

@Composable
private fun CameraScanner(torch: Boolean, onFound: (ScanResult) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient() }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var found by remember { mutableStateOf(false) }

    camera?.cameraControl?.enableTorch(torch)

    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() }
            executor.shutdown()
            scanner.close()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { c ->
            val view = PreviewView(c).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            val future = ProcessCameraProvider.getInstance(c)
            future.addListener({
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                @Suppress("DEPRECATION")
                val analysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(1280, 720))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { proxy ->
                    val media = proxy.image
                    if (media == null || found) {
                        proxy.close(); return@setAnalyzer
                    }
                    val img = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                    scanner.process(img)
                        .addOnSuccessListener { list ->
                            val r = list.firstNotNullOfOrNull { toResult(it) }
                            if (r != null && !found) {
                                found = true
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                                onFound(r)
                            }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
                runCatching {
                    provider.unbindAll()
                    camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }
            }, ContextCompat.getMainExecutor(c))
            view
        }
    )
}

// ---------------------------------------------------------------------------- bikin barcode

private val makeFormats = listOf(
    "QR Code" to BarcodeFormat.QR_CODE,
    "Code 128" to BarcodeFormat.CODE_128,
    "EAN-13" to BarcodeFormat.EAN_13,
    "Code 39" to BarcodeFormat.CODE_39,
    "Data Matrix" to BarcodeFormat.DATA_MATRIX,
    "PDF417" to BarcodeFormat.PDF_417,
    "Aztec" to BarcodeFormat.AZTEC,
)

fun generateBarcode(text: String, format: BarcodeFormat): Bitmap {
    val square = format == BarcodeFormat.QR_CODE || format == BarcodeFormat.DATA_MATRIX || format == BarcodeFormat.AZTEC
    val w = 900
    val h = if (square) 900 else if (format == BarcodeFormat.PDF_417) 360 else 420
    val hints = mutableMapOf<EncodeHintType, Any>(EncodeHintType.MARGIN to 2, EncodeHintType.CHARACTER_SET to "UTF-8")
    if (format == BarcodeFormat.QR_CODE) hints[EncodeHintType.ERROR_CORRECTION] = ErrorCorrectionLevel.M
    val m = MultiFormatWriter().encode(text, format, w, h, hints)
    val pixels = IntArray(m.width * m.height)
    for (y in 0 until m.height) for (x in 0 until m.width) {
        pixels[y * m.width + x] = if (m.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.ARGB_8888)
}

private fun saveToGallery(ctx: Context, bmp: Bitmap): Boolean = try {
    val name = "IMKI_barcode_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/IMKI")
    }
    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
    ctx.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    true
} catch (e: Exception) {
    false
}

private fun share(ctx: Context, bmp: Bitmap) {
    val f = File(ctx.cacheDir, "barcode.png")
    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    ctx.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Bagikan barcode"
        )
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MakeTab(onCopy: (String, String) -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var fmt by remember { mutableIntStateOf(0) }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it; error = "" },
            label = { Text("Isi (teks, link, nomor, dll)") },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            makeFormats.forEachIndexed { i, (name, _) ->
                FilterChip(selected = fmt == i, onClick = { fmt = i }, label = { Text(name) })
            }
        }
        if (makeFormats[fmt].second == BarcodeFormat.EAN_13) {
            Text("EAN-13 harus 12 atau 13 angka.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            try {
                bmp = generateBarcode(text.trim(), makeFormats[fmt].second); error = ""
            } catch (e: Exception) {
                bmp = null
                error = "Isi gak cocok buat format ${makeFormats[fmt].first}."
            }
        }, enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Bikin") }
        if (error.isNotBlank()) Text(error, color = ImkiPink, modifier = Modifier.padding(top = 6.dp))
        bmp?.let { b ->
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(b.asImageBitmap(), "Barcode", modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    error = if (saveToGallery(ctx, b)) "Tersimpan di Galeri > Pictures/IMKI" else "Gagal simpan."
                }) { Icon(Icons.Outlined.Download, null); Spacer(Modifier.width(6.dp)); Text("Simpan") }
                OutlinedButton(onClick = { share(ctx, b) }) {
                    Icon(Icons.Outlined.Share, null); Spacer(Modifier.width(6.dp)); Text("Bagikan")
                }
                OutlinedButton(onClick = { onCopy(text, "Isi disalin") }) {
                    Icon(Icons.Outlined.ContentCopy, null); Spacer(Modifier.width(6.dp)); Text("Salin isi")
                }
            }
        }
    }
}
