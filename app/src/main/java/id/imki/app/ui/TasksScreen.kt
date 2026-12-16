package id.imki.app.ui

import android.app.AlarmManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.imki.app.tasks.TaskItem
import id.imki.app.tasks.TaskParse
import id.imki.app.tasks.TaskStore
import id.imki.app.tasks.TaskWidget
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(onBack: () -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    remember { TaskStore.init(ctx); 0 }
    val items by TaskStore.items.collectAsState()
    var text by remember { mutableStateOf("") }
    var due by remember { mutableLongStateOf(0L) }
    var repeat by remember { mutableStateOf("") }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var dateMs by remember { mutableLongStateOf(0L) }

    fun add() {
        if (text.isBlank()) return
        val parsedDue = if (due == 0L) TaskParse.due(text.lowercase()) else null
        val title = if (parsedDue != null) TaskParse.title(text.lowercase()).ifBlank { text.trim() } else text.trim()
        TaskStore.add(ctx, TaskItem(title = title, due = if (due != 0L) due else parsedDue ?: 0L, repeat = repeat))
        TaskWidget.refresh(ctx)
        text = ""; due = 0L; repeat = ""
    }

    Column(Modifier.fillMaxSize().background(BgGradient).statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Kembali") }
            LiveFace(30.dp)
            Spacer(Modifier.width(8.dp))
            Text("Pengingat & To-do", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (Build.VERSION.SDK_INT in 31..32 && !ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
                Column(Modifier.fillMaxWidth().background(Color(0x33FFC857), RoundedCornerShape(14.dp)).padding(12.dp)) {
                    Text("Biar pengingat bunyi tepat waktu, izinkan \"Alarm & pengingat\" buat IMKI.", fontSize = 13.sp)
                    TextButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)) }) { Text("Izinkan") }
                }
            }
            Column(
                Modifier.fillMaxWidth().background(Color(0x1AFFFFFF), RoundedCornerShape(18.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(),
                    placeholder = { Text("mis. besok jam 7 kuliah statistik") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
                    trailingIcon = { IconButton(onClick = { add() }) { Icon(Icons.Outlined.Add, "Tambah") } },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { pickDate = true }) {
                        Icon(Icons.Outlined.Schedule, null); Spacer(Modifier.width(4.dp))
                        Text(if (due == 0L) "Atur waktu" else TaskStore.whenText(due))
                    }
                    if (due != 0L) TextButton(onClick = { due = 0L }) { Text("Hapus waktu") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("" to "Sekali", "daily" to "Tiap hari", "weekly" to "Tiap minggu").forEach { (k, l) ->
                        FilterChip(repeat == k, { repeat = k }, label = { Text(l, fontSize = 12.sp) })
                    }
                }
                Text("Bisa juga lewat suara/chat: \"ingetin 30 menit lagi angkat jemuran\".", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            val now = System.currentTimeMillis()
            val endToday = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59) }.timeInMillis
            val groups = listOf(
                "Terlewat" to items.filter { !it.done && it.due in 1 until now },
                "Hari ini" to items.filter { !it.done && it.due in now..endToday },
                "Nanti" to items.filter { !it.done && it.due > endToday },
                "Tanpa waktu" to items.filter { !it.done && it.due == 0L },
                "Selesai" to items.filter { it.done },
            )
            if (items.isEmpty()) Text("Belum ada to-do.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            groups.filter { it.second.isNotEmpty() }.forEach { (label, list) ->
                Text(label, color = if (label == "Terlewat") Color(0xFFFF8A8A) else ImkiCyan, fontWeight = FontWeight.Bold)
                list.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().background(Color(0x14FFFFFF), RoundedCornerShape(14.dp)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(t.done, { d -> TaskStore.update(ctx, t.copy(done = d)); TaskWidget.refresh(ctx) })
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(t.title, textDecoration = if (t.done) TextDecoration.LineThrough else null,
                                color = if (t.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                            val w = TaskStore.whenText(t.due) + when (t.repeat) { "daily" -> " • tiap hari"; "weekly" -> " • tiap minggu"; else -> "" }
                            if (w.isNotBlank()) Text(w.trim(' ', '•'), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { TaskStore.remove(ctx, t); TaskWidget.refresh(ctx) }) { Icon(Icons.Outlined.DeleteOutline, "Hapus") }
                    }
                }
            }
            if (items.any { it.done }) TextButton(onClick = {
                items.filter { it.done }.forEach { TaskStore.remove(ctx, it) }; TaskWidget.refresh(ctx)
            }) { Text("Bersihkan yang selesai") }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (pickDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = { TextButton(onClick = { dateMs = st.selectedDateMillis ?: System.currentTimeMillis(); pickDate = false; pickTime = true }) { Text("Lanjut") } },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Batal") } },
        ) { DatePicker(st) }
    }
    if (pickTime) {
        val st = rememberTimePickerState(8, 0, true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    // DatePicker ngasih tengah malam UTC
                    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = dateMs }
                    val c = Calendar.getInstance().apply {
                        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), st.hour, st.minute, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    if (c.timeInMillis < System.currentTimeMillis()) toast("Waktunya udah lewat, pilih lagi ya") else due = c.timeInMillis
                    pickTime = false
                }) { Text("Pasang") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Batal") } },
            text = { TimePicker(st) },
        )
    }
}
