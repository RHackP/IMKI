package id.imki.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import id.imki.app.Attachment
import id.imki.app.Attachments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.imki.app.Conversation
import id.imki.app.Imki
import id.imki.app.Msg
import id.imki.app.Net
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    onCopy: (String, String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBarcode: () -> Unit,
    onMicPermission: (() -> Unit) -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = ImkiSurface, modifier = Modifier.width(310.dp)) {
                HistoryDrawer(onPick = { scope.launch { drawer.close() } })
            }
        }
    ) {
        Box(Modifier.fillMaxSize().background(BgGradient)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                TopBar(
                    onMenu = { scope.launch { drawer.open() } },
                    onSettings = onOpenSettings,
                    onBarcode = onOpenBarcode,
                )
                Messages(Modifier.weight(1f), onCopy)
                InputBar(onMicPermission)
            }
        }
    }
}

@Composable
private fun TopBar(onMenu: () -> Unit, onSettings: () -> Unit, onBarcode: () -> Unit) {
    var voiceOn by remember { mutableStateOf(Imki.prefs.voiceReply) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onMenu) { Icon(Icons.Outlined.Menu, "Riwayat chat") }
        LiveFace(38.dp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            val c by Imki.current.collectAsState()
            Text("IMKI", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            val busy by Imki.busy.collectAsState()
            val listening by Imki.listening.collectAsState()
            val online = Net.isOnline(Imki.app)
            Text(
                when {
                    listening -> "Mendengarkan…"
                    busy -> "Sedang berpikir…"
                    c.messages.isNotEmpty() && c.title.isNotBlank() -> c.title
                    else -> if (online) "Online" else "Offline"
                },
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = {
            voiceOn = !voiceOn
            Imki.prefs.voiceReply = voiceOn
            if (!voiceOn) Imki.stopSpeaking()
        }) {
            Icon(
                if (voiceOn) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff,
                if (voiceOn) "Suara jawaban nyala" else "Suara jawaban mati"
            )
        }
        IconButton(onClick = onBarcode) { Icon(Icons.Outlined.QrCodeScanner, "Barcode") }
        IconButton(onClick = { Imki.newChat() }) { Icon(Icons.Outlined.Add, "Obrolan baru") }
        IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Pengaturan") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Messages(modifier: Modifier, onCopy: (String, String) -> Unit) {
    val conv by Imki.current.collectAsState()
    val busy by Imki.busy.collectAsState()
    val state = rememberLazyListState()
    val lastLen = conv.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(conv.messages.size, lastLen / 200) {
        val n = conv.messages.size
        if (n > 0) state.animateScrollToItem(n - 1, Int.MAX_VALUE / 2)
    }
    if (conv.messages.isEmpty()) {
        Column(
            modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            LiveFace(120.dp)
            Spacer(Modifier.height(16.dp))
            Text(Imki.brain.greeting(), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Ketik atau tekan mic. Tahan bola IMKI buat ngomong langsung.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(18.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                listOf(
                    "Nyalain senter", "Alarm jam 6 pagi", "Bandingin 3 HP flagship dalam tabel",
                    "Jelasin fotosintesis singkat", "Kamu bisa apa aja?"
                ).forEach { s ->
                    AssistChip(onClick = { Imki.send(s) }, label = { Text(s, fontSize = 12.sp) })
                }
            }
        }
        return
    }
    LazyColumn(
        modifier.fillMaxWidth(),
        state = state,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(conv.messages, key = { it.id }) { m ->
            if (m.fromUser) UserBubble(m, onCopy) else ImkiBubble(m, onCopy, busy)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun UserBubble(m: Msg, onCopy: (String, String) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        m.attachments.forEach { a -> AttachmentView(a, Modifier.padding(bottom = 4.dp)) }
        if (m.text.isNotBlank()) Box(
            Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                .background(ImkiGradient)
                .combinedClickable(onClick = {}, onLongClick = { onCopy(m.text, "Pesan disalin") })
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) { Text(m.text, color = Color.White, style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
fun AttachmentView(a: Attachment, modifier: Modifier = Modifier) {
    if (a.kind == "image") {
        val bmp = remember(a.path) { Attachments.thumbnail(a.path) }
        if (bmp != null) {
            androidx.compose.foundation.Image(
                bmp.asImageBitmap(), a.name,
                modifier = modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.FillWidth
            )
            return
        }
    }
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x26FFFFFF)).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(if (a.kind == "pdf") Icons.Outlined.PictureAsPdf else Icons.Outlined.Description, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(a.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
    }
}

@Composable
private fun ImkiBubble(m: Msg, onCopy: (String, String) -> Unit, busy: Boolean) {
    val streamingId by Imki.streamingId.collectAsState()
    val status by Imki.status.collectAsState()
    val streaming = streamingId == m.id
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp))
                .background(Color(0x22FFFFFF))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Column {
                if (m.text.isNotBlank()) MarkdownView(m.text, onCopy)
                m.attachments.forEach { a -> ResultImage(a) }
                if (streaming) WorkingStatus(status.ifBlank { "Lagi mikir…" }, top = m.text.isNotBlank())
            }
        }
        if (!streaming) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
            if (m.source.isNotBlank()) {
                Text(m.source, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            } else Spacer(Modifier.weight(1f))
            SmallIcon(Icons.Outlined.ContentCopy, "Salin jawaban") { onCopy(m.text, "Jawaban disalin") }
            SmallIcon(Icons.AutoMirrored.Outlined.VolumeUp, "Bacakan") { Imki.speaker.speak(m.text) }
            SmallIcon(Icons.Outlined.Refresh, "Ulangi jawaban (dicek ulang)", enabled = !busy) { Imki.regenerate(m.id) }
        }
    }
}

@Composable
private fun SmallIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(34.dp)) {
        Icon(icon, desc, modifier = Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Status kerja IMKI yang berubah-ubah (kayak "Nyusun kerangka…"). */
@Composable
private fun WorkingStatus(text: String, top: Boolean) {
    val t = rememberInfiniteTransition(label = "dots")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = if (top) 8.dp else 0.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(ImkiCyan.copy(alpha = a)))
        Spacer(Modifier.width(8.dp))
        androidx.compose.animation.AnimatedContent(targetState = text, label = "status") { s ->
            Text(s, color = ImkiCyan.copy(alpha = 0.55f + 0.45f * a), fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputBar(onMicPermission: (() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(listOf<Attachment>()) }
    var menu by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val listening by Imki.listening.collectAsState()
    val partial by Imki.partial.collectAsState()
    val busy by Imki.busy.collectAsState()

    fun add(uris: List<Uri>) {
        if (uris.isEmpty()) return
        loading = true
        scope.launch {
            val got = withContext(Dispatchers.IO) { uris.take(5).mapNotNull { Attachments.import(ctx, it) } }
            loading = false
            if (got.size < uris.size) Imki.toast.tryEmit("Ada file yang jenisnya belum didukung")
            pending = pending + got
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { add(it) }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { add(it) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
        AnimatedVisibility(listening) {
            Text(
                partial.ifBlank { "Aku dengerin… ngomong aja langsung." },
                color = ImkiCyan, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp)
            )
        }
        if (pending.isNotEmpty() || loading) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                pending.forEach { a ->
                    Box {
                        AttachmentView(a, Modifier.height(64.dp))
                        Box(
                            Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape).background(Color(0xCC000000))
                                .clickable { pending = pending - a },
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Outlined.Close, "Hapus", modifier = Modifier.size(14.dp)) }
                    }
                }
                if (loading) Text("Nyiapin file…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.padding(bottom = 4.dp)) {
                    Icon(Icons.Outlined.AddCircleOutline, "Lampirkan foto/file", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Foto") }, leadingIcon = { Icon(Icons.Outlined.Image, null) },
                        onClick = {
                            menu = false
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        })
                    DropdownMenuItem(
                        text = { Text("Dokumen (PDF, Word, PPT, TXT)") }, leadingIcon = { Icon(Icons.Outlined.Description, null) },
                        onClick = {
                            menu = false
                            docPicker.launch(arrayOf(
                                "application/pdf", "text/*",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            ))
                        })
                }
            }
            val dim = MaterialTheme.colorScheme.onSurface
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Tanya atau suruh IMKI…", color = dim.copy(alpha = 0.32f)) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(22.dp),
                maxLines = 6,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = dim,
                    unfocusedTextColor = dim.copy(alpha = 0.55f),
                    focusedBorderColor = ImkiPurple.copy(alpha = 0.8f),
                    unfocusedBorderColor = Color(0x22FFFFFF),
                    focusedContainerColor = Color(0x14FFFFFF),
                    unfocusedContainerColor = Color(0x0DFFFFFF),
                    cursorColor = ImkiCyan,
                )
            )
            Spacer(Modifier.width(8.dp))
            if (text.isBlank() && pending.isEmpty()) {
                MicButton(listening) { onMicPermission { Imki.toggleListening() } }
            } else {
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(ImkiGradient),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(onClick = {
                        if (!busy && !loading) {
                            Imki.send(text, attachments = pending); text = ""; pending = emptyList()
                        }
                    }) { Icon(Icons.AutoMirrored.Outlined.Send, "Kirim", tint = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun MicButton(listening: Boolean, onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "mic")
    val s by t.animateFloat(1f, 1.12f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "s")
    Box(
        Modifier.size(52.dp).scale(if (listening) s else 1f).clip(CircleShape)
            .background(if (listening) androidx.compose.ui.graphics.Brush.linearGradient(listOf(ImkiCyan, ImkiPurple)) else ImkiGradient),
        contentAlignment = Alignment.Center
    ) {
        IconButton(onClick = onClick) {
            Icon(if (listening) Icons.Outlined.Stop else Icons.Outlined.Mic, if (listening) "Berhenti" else "Ngomong", tint = Color.White)
        }
    }
}

// ---------------------------------------------------------------------------- riwayat (panel kiri)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryDrawer(onPick: () -> Unit) {
    val all by Imki.conversations.collectAsState()
    val current by Imki.current.collectAsState()
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Conversation?>(null) }
    val list = remember(all, query) { if (query.isBlank()) all else Imki.store.search(query) }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveFace(30.dp)
            Spacer(Modifier.width(8.dp))
            Text("Riwayat chat", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { Imki.newChat(); onPick() }) { Icon(Icons.Outlined.Add, "Obrolan baru") }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            placeholder = { Text("Cari obrolan…") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        )
        if (list.isEmpty()) {
            Text(
                if (query.isBlank()) "Belum ada obrolan." else "Gak ketemu.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)
            )
        }
        LazyColumn(Modifier.weight(1f)) {
            var lastGroup = ""
            list.forEach { c ->
                val g = group(c.updated)
                if (g != lastGroup) {
                    lastGroup = g
                    item(key = "g_$g") {
                        Text(
                            g, fontSize = 12.sp, color = ImkiCyan, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp)
                        )
                    }
                }
                item(key = c.id) {
                    val selected = c.id == current.id
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) Color(0x337B5CFF) else Color.Transparent)
                            .combinedClickable(
                                onClick = { Imki.open(c.id); onPick() },
                                onLongClick = { editing = c }
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        val last = c.messages.lastOrNull()?.text?.replace("\n", " ") ?: ""
                        Text(
                            last, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = Color(0x22FFFFFF))
        Text(
            "Tahan salah satu obrolan buat ganti nama atau hapus.",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)
        )
    }

    editing?.let { c ->
        var name by remember(c.id) { mutableStateOf(c.title) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Obrolan") },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Outlined.Edit, null) }, label = { Text("Nama topik") }
                )
            },
            confirmButton = {
                TextButton(onClick = { Imki.rename(c.id, name); editing = null }) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { Imki.delete(c.id); editing = null }) {
                    Icon(Icons.Outlined.Delete, null, tint = Color(0xFFFF6B8B))
                    Spacer(Modifier.width(4.dp))
                    Text("Hapus", color = Color(0xFFFF6B8B))
                }
            }
        )
    }
}

private fun group(time: Long): String {
    val now = Calendar.getInstance()
    val c = Calendar.getInstance().apply { timeInMillis = time }
    val days = ((startOfDay(now) - startOfDay(c)) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "Hari ini"
        days == 1 -> "Kemarin"
        days < 7 -> "7 hari terakhir"
        days < 30 -> "30 hari terakhir"
        else -> SimpleDateFormat("MMMM yyyy", Locale("id", "ID")).format(Date(time))
    }
}

private fun startOfDay(c: Calendar): Long = (c.clone() as Calendar).apply {
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis


/** Gambar hasil IMKI di chat: ketuk = buka, plus simpan & bagikan. */
@Composable
private fun ResultImage(a: Attachment) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val f = java.io.File(a.path)
    if (!f.exists()) return
    Column(Modifier.padding(top = 8.dp)) {
        val bmp = remember(a.path) { Attachments.thumbnail(a.path, 900) }
        if (bmp != null) androidx.compose.foundation.Image(
            bmp.asImageBitmap(), a.name,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(CheckerBrush)
                .clickable { id.imki.app.FileActions.open(ctx, f) },
            contentScale = ContentScale.FillWidth
        )
        Row {
            TextButton(onClick = {
                val w = id.imki.app.FileActions.saveToDevice(ctx, f)
                Imki.toast.tryEmit(if (w != null) "Tersimpan di $w" else "Gagal nyimpen")
            }) { Text("Simpan") }
            TextButton(onClick = { id.imki.app.FileActions.share(ctx, f) }) { Text("Bagikan") }
        }
    }
}

/** Latar kotak-kotak buat gambar transparan. */
val CheckerBrush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF3A3A4A), Color(0xFF2A2A38)))
