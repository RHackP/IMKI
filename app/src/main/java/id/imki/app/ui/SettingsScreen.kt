package id.imki.app.ui

import android.content.Intent
import android.speech.tts.Voice
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.imki.app.AiException
import id.imki.app.CloudAi
import id.imki.app.DeviceInfo
import id.imki.app.Imki
import id.imki.app.ImkiService
import id.imki.app.Languages
import id.imki.app.Listener
import id.imki.app.Msg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onBubbleToggle: (Boolean) -> Unit,
    onWakeToggle: (Boolean) -> Unit,
    toast: (String) -> Unit,
) {
    val p = Imki.prefs
    Column(Modifier.fillMaxSize().background(BgGradient).statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Kembali") }
            LiveFace(30.dp)
            Spacer(Modifier.width(8.dp))
            Text("Pengaturan IMKI", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BubbleSection(onBubbleToggle, onWakeToggle)
            ProfileSection()
            VoiceSection(toast)
            CloudSection(toast)
            RewindSection(toast)
            OfflineSection(toast)
            BackupSection(toast)
            UpdateSection()
            Text(
                "IMKI • update terus otomatis, tanpa nomor versi.",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp)
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color(0x1AFFFFFF), RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, fontWeight = FontWeight.Bold, color = ImkiCyan)
        content()
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (desc.isNotBlank()) Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun BubbleSection(onBubbleToggle: (Boolean) -> Unit, onWakeToggle: (Boolean) -> Unit) {
    var bubble by remember { mutableStateOf(Imki.prefs.bubbleEnabled && ImkiService.overlayShown) }
    var wake by remember { mutableStateOf(Imki.prefs.wakeEnabled) }
    Section("Bola IMKI") {
        SwitchRow(
            "Tampilkan IMKI di layar",
            "Bola melayang di atas aplikasi lain. Ketuk = menu tools, tahan = ngomong, geser = pindahin.",
            bubble
        ) { bubble = it; onBubbleToggle(it) }
        SwitchRow(
            "\"IMKI please ON / OFF\"",
            "Munculin / sembunyiin IMKI pakai suara. Diproses offline di HP, cuma kalimat itu yang direspon. " +
                "Ada notifikasi kecil & titik mic selama aktif, dan sedikit makan baterai.",
            wake
        ) { wake = it; onWakeToggle(it) }
    }
}

@Composable
private fun ProfileSection() {
    var call by remember { mutableStateOf(Imki.prefs.userCall) }
    Section("Profil") {
        OutlinedTextField(
            value = call, onValueChange = { call = it; Imki.prefs.userCall = it },
            label = { Text("IMKI manggil kamu apa?") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun VoiceSection(toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val p = Imki.prefs
    var lang by remember { mutableStateOf(p.language) }
    var langMenu by remember { mutableStateOf(false) }
    var voiceName by remember { mutableStateOf(p.voiceName) }
    var rate by remember { mutableFloatStateOf(p.speechRate) }
    var pitch by remember { mutableFloatStateOf(p.speechPitch) }
    var reply by remember { mutableStateOf(p.voiceReply) }
    var conv by remember { mutableStateOf(p.conversationMode) }
    var offStt by remember { mutableStateOf(p.preferOfflineStt) }
    var voices by remember { mutableStateOf<List<Voice>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(lang, refresh) {
        repeat(10) {
            voices = Imki.speaker.voicesFor(lang)
            if (voices.isNotEmpty()) return@LaunchedEffect
            delay(400)
        }
    }

    Section("Bahasa & Suara") {
        Text("Bahasa", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column {
            OutlinedButton(onClick = { langMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(Languages.find(lang).name)
            }
            DropdownMenu(expanded = langMenu, onDismissRequest = { langMenu = false }) {
                Languages.all.forEach { l ->
                    DropdownMenuItem(text = { Text(l.name) }, onClick = {
                        lang = l.code; p.language = l.code; p.voiceName = ""; voiceName = ""; langMenu = false
                    })
                }
            }
        }
        Text(
            "Suara IMKI (suara cewek ditaruh paling atas). Ketuk ▶ buat dengerin.",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = voiceName.isBlank(), onClick = { voiceName = ""; p.voiceName = "" })
            Text("Otomatis (pilih suara cewek paling natural)", modifier = Modifier.weight(1f))
        }
        if (voices.isEmpty()) {
            Text(
                "Belum ada suara buat bahasa ini. Install di pengaturan suara HP (Google Speech Services).",
                fontSize = 12.sp, color = ImkiPink
            )
        }
        voices.take(12).forEachIndexed { i, v ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = voiceName == v.name, onClick = { voiceName = v.name; p.voiceName = v.name })
                Column(Modifier.weight(1f)) {
                    Text("Suara ${i + 1}" + if (v.isNetworkConnectionRequired) " • online, paling natural" else " • offline")
                    Text(v.name, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = {
                    Imki.speaker.preview(v.name, sample(lang))
                }) { Icon(Icons.Outlined.PlayArrow, "Coba") }
            }
        }
        Text("Gaya suara", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        var style by remember { mutableStateOf(p.voiceStyle) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("imut" to "Imut & ceria", "lembut" to "Lembut", "normal" to "Normal").forEach { (k, label) ->
                FilterChip(selected = style == k, onClick = {
                    style = k; p.applyVoiceStyle(k); rate = p.speechRate; pitch = p.speechPitch
                    Imki.speaker.preview(voiceName.ifBlank { voices.firstOrNull()?.name ?: "" }, sample(lang))
                }, label = { Text(label) })
            }
        }
        Text("Kecepatan bicara: ${"%.2f".format(rate)}", fontSize = 13.sp)
        Slider(value = rate, onValueChange = { rate = it; p.speechRate = it }, valueRange = 0.6f..1.6f)
        Text("Nada suara: ${"%.2f".format(pitch)}", fontSize = 13.sp)
        Slider(value = pitch, onValueChange = { pitch = it; p.speechPitch = it }, valueRange = 0.7f..1.5f)
        HorizontalDivider(color = Color(0x22FFFFFF))
        SwitchRow("Jawaban dibacakan", "Matikan kalau mau chat teks aja.", reply) { reply = it; p.voiceReply = it }
        SwitchRow("Mode ngobrol", "Abis IMKI ngomong, otomatis dengerin lagi.", conv) { conv = it; p.conversationMode = it }
        SwitchRow("Utamakan pengenalan suara offline", "Lebih cepat & hemat kuota. Butuh paket bahasa offline.", offStt) {
            offStt = it; p.preferOfflineStt = it
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                if (Listener.triggerOfflineDownload(ctx, lang)) toast("Download paket suara offline dimulai")
                else toast("Buka Google > Setelan > Suara > Pengenalan ucapan offline")
            }) { Text("Paket suara offline", fontSize = 12.sp) }
            OutlinedButton(onClick = {
                runCatching { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { toast("Gak bisa buka pengaturan suara") }
                refresh++
            }) { Text("Suara HP", fontSize = 12.sp) }
        }
    }
}

private fun sample(lang: String) = when (lang.substringBefore('-')) {
    "id" -> "Haii! Aku IMKI. Seneng banget bisa nemenin kamu hari ini, hehe!"
    "ms" -> "Hai, saya IMKI. Gembira dapat membantu anda hari ini."
    "jv" -> "Halo, aku IMKI. Seneng iso mbantu kowe."
    "su" -> "Halo, abdi IMKI. Bungah tiasa ngabantos anjeun."
    "ja" -> "こんにちは、IMKIです。今日もよろしくね。"
    "ko" -> "안녕하세요, 저는 IMKI예요. 반가워요."
    "zh" -> "你好，我是IMKI，很高兴帮助你。"
    "ar" -> "مرحبا، أنا إمكي. سعيدة بمساعدتك."
    "es" -> "Hola, soy IMKI. Encantada de ayudarte."
    "fr" -> "Bonjour, je suis IMKI. Ravie de t'aider."
    "de" -> "Hallo, ich bin IMKI. Schön, dir zu helfen."
    "pt" -> "Olá, eu sou a IMKI. Prazer em ajudar."
    "th" -> "สวัสดีค่ะ ฉันชื่อ IMKI ยินดีที่ได้ช่วยนะคะ"
    "vi" -> "Xin chào, mình là IMKI. Rất vui được giúp bạn."
    else -> "Hi, I'm IMKI. Happy to help you today."
}

@Composable
private fun KeyField(label: String, value: String, onChange: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { show = !show }) {
                Icon(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null)
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun CloudSection(toast: (String) -> Unit) {
    val p = Imki.prefs
    val scope = rememberCoroutineScope()
    var gk by remember { mutableStateOf(p.geminiKey) }
    var gm by remember { mutableStateOf(p.geminiModel) }
    var qk by remember { mutableStateOf(p.groqKey) }
    var qm by remember { mutableStateOf(p.groqModel) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    Section("AI Online (gratis, pakai key sendiri)") {
        KeyField("Gemini API key", gk) { gk = it; p.geminiKey = it }
        OutlinedTextField(gm, { gm = it; p.geminiModel = it }, label = { Text("Model Gemini") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        KeyField("Groq API key (cadangan)", qk) { qk = it; p.groqKey = it }
        OutlinedTextField(qm, { qm = it; p.groqModel = it }, label = { Text("Model Groq") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(enabled = !testing, onClick = {
            testing = true; result = ""
            scope.launch {
                result = withContext(Dispatchers.IO) {
                    try {
                        val r = CloudAi(p).ask("Jawab singkat.", listOf(Msg(fromUser = true, text = "Balas dengan kata: siap")))
                        "Berhasil lewat ${r.provider}: ${r.text.take(60)}"
                    } catch (e: AiException) {
                        "Gagal: ${e.message}"
                    }
                }
                testing = false
            }
        }) { Text(if (testing) "Ngetes…" else "Tes koneksi AI") }
        if (result.isNotBlank()) Text(result, fontSize = 13.sp, color = if (result.startsWith("Berhasil")) ImkiCyan else ImkiPink)
    }
}

@Composable
private fun OfflineSection(toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val local = Imki.brain.local
    val info = remember { DeviceInfo.read(ctx) }
    val rec = remember { local.recommended(info) }
    var tick by remember { mutableIntStateOf(0) }
    var enabled by remember { mutableStateOf(Imki.prefs.offlineAiEnabled) }

    LaunchedEffect(tick) {
        delay(1000); tick++
    }

    Section("AI Offline (ciri khas IMKI)") {
        Text("HP terdeteksi otomatis:", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(info.summary, fontSize = 13.sp)
        SwitchRow("Pakai AI offline saat gak ada internet", "", enabled) { enabled = it; Imki.prefs.offlineAiEnabled = it }
        if (rec == null) {
            Text(
                "HP ini kurang kuat / memorinya kurang buat AI offline (butuh prosesor 64-bit, RAM ≥ 3 GB, dan sisa memori cukup).",
                color = ImkiPink, fontSize = 13.sp
            )
        }
        if (tick < 0) Text("")
        local.models.forEach { m ->
            val ready = local.isReady(m)
            val st = local.status(m)
            val downloading = st != null && !st.done && !st.failed
            Column(
                Modifier.fillMaxWidth().background(Color(0x14FFFFFF), RoundedCornerShape(14.dp)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(m.label + if (m == rec) "  ⭐ cocok buat HP ini" else "", fontWeight = FontWeight.SemiBold)
                Text("Ukuran ${m.sizeLabel}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Terpasang ✓", color = ImkiCyan, modifier = Modifier.weight(1f))
                        TextButton(onClick = { local.delete(m); toast("Model dihapus") }) { Text("Hapus") }
                    }
                    downloading -> {
                        LinearProgressIndicator(progress = { st!!.percent / 100f }, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Download ${st!!.percent}% (${st.downloaded / 1_048_576} MB)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { local.cancel(m) }) { Text("Batal") }
                        }
                    }
                    else -> Button(
                        onClick = {
                            if (info.freeStorageGb < 2.0 && m == local.models[0]) toast("Memori HP kurang buat model ini")
                            else { local.startDownload(m); toast("Download dimulai, bisa ditinggal") }
                        },
                        enabled = m.minRamGb <= info.ramGb + 0.1
                    ) { Text(if (st?.failed == true) "Coba download lagi" else "Download & pasang otomatis") }
                }
            }
        }
        Text(
            "Model didownload sekali lewat internet (disarankan pakai WiFi), lalu IMKI bisa ngobrol tanpa internet. " +
                "Jawaban offline lebih lambat & gak sepinter versi online.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun UpdateSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf("IMKI ngecek update sendiri tiap dibuka.") }
    var busy by remember { mutableStateOf(false) }
    Section("Update") {
        Text(msg, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(enabled = !busy, onClick = {
            busy = true; msg = "Ngecek update…"
            scope.launch {
                msg = runCatching { id.imki.app.Updater.check(ctx, manual = true) }.getOrElse { "Gagal cek update." }
                busy = false
            }
        }) { Text(if (busy) "Ngecek…" else "Cek update sekarang") }
    }
}

@Composable
private fun BackupSection(toast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { id.imki.app.Backup.export(ctx, uri) } }
            busy = false
            r.onSuccess { toast("Cadangan tersimpan: ${it.chats} obrolan, ${it.tasks} to-do, ${it.notes} catatan") }
                .onFailure { toast(it.message ?: "Gagal bikin cadangan") }
        }
    }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { id.imki.app.Backup.restore(ctx, uri) } }
            busy = false
            r.onSuccess { toast("Dipulihkan: ${it.chats} obrolan, ${it.tasks} to-do, ${it.notes} catatan baru") }
                .onFailure { toast(it.message ?: "Gagal memulihkan") }
        }
    }
    Section("Cadangan") {
        Text("Simpan riwayat chat (plus foto/lampiran), catatan, dan to-do ke file .zip. Bisa dipulihkan di HP baru. API key gak ikut disimpan.",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = {
                val d = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())
                save.launch("IMKI-cadangan-$d.zip")
            }) { Text(if (busy) "Tunggu…" else "Bikin cadangan") }
            OutlinedButton(enabled = !busy, onClick = { open.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Pulihkan") }
        }
    }
}

@Composable
private fun RewindSection(toast: (String) -> Unit) {
    val p = Imki.prefs
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(p.rewindKey) }
    var model by remember { mutableStateOf(p.rewindModel) }
    var studentModel by remember { mutableStateOf(p.rewindStudentModel) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var all by remember { mutableStateOf(p.rewindAll) }
    var chatFirst by remember { mutableStateOf(p.rewindChatFirst) }
    var student by remember { mutableStateOf(p.rewindStudent) }
    var images by remember { mutableStateOf(p.rewindImages) }
    var video by remember { mutableStateOf(p.rewindVideo) }
    var imgModel by remember { mutableStateOf(p.rewindImageModel) }
    var busy by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf("chat") }
    Section("Rewind AI (opsional)") {
        Text("Pakai token akun Rewind lu buat ngobrol, tugas Mahasiswa, gambar, dan video AI yang gerak beneran. Key cuma disimpan di HP ini, gak ikut di APK buat temen.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        KeyField("Rewind API key (sk-rewind-…)", key) { key = it; p.rewindKey = it }
        if (key.isNotBlank()) {
            SwitchRow("Pakai Rewind buat semua fitur", "Chat, Mahasiswa, gambar, dan video pakai Rewind duluan. Kalau Rewind gagal/token habis, otomatis balik ke Gemini/Groq/gratisan", all) { all = it; p.rewindAll = it }
            if (!all) {
                Text("Pilih fitur yang pakai Rewind:", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                SwitchRow("Chat", "Kalau mati, Rewind cuma jadi cadangan pas Gemini/Groq gagal", chatFirst) { chatFirst = it; p.rewindChatFirst = it }
                SwitchRow("Mahasiswa (makalah, skripsi, PPT, dll.)", "Nulis, cek ulang tiap bab, dan nyusun slide", student) { student = it; p.rewindStudent = it }
                SwitchRow("Gambar", "Bikin gambar, gambar slide PPT, dan adegan video", images) { images = it; p.rewindImages = it }
                SwitchRow("Video AI gerak beneran", "Makan token lumayan banyak per video. Kalau gagal, balik ke video animasi gratis", video) { video = it; p.rewindVideo = it }
            }
            OutlinedTextField(model, { model = it; p.rewindModel = it }, label = { Text("Model Rewind buat chat") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(studentModel, { studentModel = it; p.rewindStudentModel = it }, label = { Text("Model Rewind buat Mahasiswa") },
                placeholder = { Text("kosong = sama kayak chat") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Tips: buat Mahasiswa pilih model yang lebih pinter (misal Claude/GPT/Gemini Pro) biar tulisan & slide lebih bagus. Makan token lebih banyak.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { id.imki.app.Rewind.models(key.trim()) } }
                        busy = false
                        r.onSuccess { models = it; if (it.isEmpty()) toast("Daftar model kosong") else toast("Key oke, ada ${it.size} model") }
                            .onFailure { toast(it.message ?: "Gagal nyambung ke Rewind") }
                    }
                }) { Text(if (busy) "Ngecek…" else "Cek key & daftar model") }
            }
            if (models.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(pickFor == "chat", { pickFor = "chat" }, label = { Text("Pilih buat chat", fontSize = 12.sp) })
                    FilterChip(pickFor == "student", { pickFor = "student" }, label = { Text("Pilih buat Mahasiswa", fontSize = 12.sp) })
                }
                val current = if (pickFor == "chat") model else studentModel
                fun choose(m: String) { if (pickFor == "chat") { model = m; p.rewindModel = m } else { studentModel = m; p.rewindStudentModel = m } }
                val shown = if (showAll) models else models.take(12)
                shown.forEach { m ->
                    Row(Modifier.fillMaxWidth().clickable { choose(m) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(m == current, { choose(m) })
                        Text(m, fontSize = 13.sp)
                    }
                }
                if (models.size > 12) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Ringkas" else "Lihat semua (${models.size})") }
            }
            if (all || images) {
                Text("Model gambar", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("black-forest-labs/flux.2-klein-4b" to "Flux Klein (hemat)", "black-forest-labs/flux.2-pro" to "Flux Pro (bagus)").forEach { (id, l) ->
                        FilterChip(imgModel == id, { imgModel = id; p.rewindImageModel = id }, label = { Text(l, fontSize = 12.sp) })
                    }
                }
            }
        }
    }
}
