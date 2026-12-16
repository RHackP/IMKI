package id.imki.app.tasks

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import id.imki.app.MainActivity
import id.imki.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class TaskItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val due: Long = 0L, // 0 = tanpa waktu
    val done: Boolean = false,
    val created: Long = System.currentTimeMillis(),
    val repeat: String = "", // "", "daily", "weekly"
) {
    val code get() = id.hashCode()
}

/** Daftar to-do & pengingat (disimpan di HP). */
object TaskStore {
    val items = MutableStateFlow<List<TaskItem>>(emptyList())
    private var file: File? = null

    fun init(context: Context) {
        if (file != null) return
        file = File(context.filesDir, "tasks.json")
        items.value = load()
    }

    private fun load(): List<TaskItem> = runCatching {
        val a = JSONArray(file!!.readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            TaskItem(o.getString("id"), o.getString("t"), o.optLong("d"), o.optBoolean("x"), o.optLong("c"), o.optString("r"))
        }
    }.getOrDefault(emptyList())

    fun toJson(list: List<TaskItem> = items.value): JSONArray = JSONArray(list.map {
        JSONObject().put("id", it.id).put("t", it.title).put("d", it.due).put("x", it.done).put("c", it.created).put("r", it.repeat)
    })

    private fun save(list: List<TaskItem>) {
        items.value = sorted(list)
        file?.writeText(toJson().toString())
    }

    fun sorted(l: List<TaskItem>) = l.sortedWith(compareBy<TaskItem>({ it.done }, { if (it.due == 0L) Long.MAX_VALUE else it.due }, { -it.created }))

    fun add(context: Context, t: TaskItem): TaskItem { init(context); save(items.value + t); Reminders.schedule(context, t); return t }

    fun update(context: Context, t: TaskItem) {
        init(context)
        save(items.value.map { if (it.id == t.id) t else it })
        if (t.done || t.due == 0L) Reminders.cancel(context, t) else Reminders.schedule(context, t)
    }

    fun remove(context: Context, t: TaskItem) { init(context); Reminders.cancel(context, t); save(items.value.filter { it.id != t.id }) }

    fun get(id: String) = items.value.firstOrNull { it.id == id }

    /** Gabung dari cadangan. */
    fun merge(context: Context, a: JSONArray) {
        init(context)
        val have = items.value.map { it.id }.toSet()
        val add = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.getString("id") !in have }.map { o ->
            TaskItem(o.getString("id"), o.getString("t"), o.optLong("d"), o.optBoolean("x"), o.optLong("c"), o.optString("r"))
        }
        save(items.value + add)
        Reminders.rescheduleAll(context)
    }

    fun pendingToday(): List<TaskItem> {
        val end = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59) }.timeInMillis
        return items.value.filter { !it.done && (it.due == 0L || it.due <= end) }
    }

    fun whenText(due: Long): String {
        if (due == 0L) return ""
        val now = Calendar.getInstance(); val d = Calendar.getInstance().apply { timeInMillis = due }
        val hm = SimpleDateFormat("HH:mm", Locale.US).format(Date(due))
        val dayDiff = ((d.apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis -
            (now.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis) / 86_400_000L).toInt()
        return when (dayDiff) {
            0 -> "hari ini $hm"; 1 -> "besok $hm"; 2 -> "lusa $hm"
            else -> SimpleDateFormat("EEEE, d MMM HH:mm", Locale("id", "ID")).format(Date(due))
        }
    }
}

object Reminders {
    const val CHANNEL = "imki_remind"
    const val FIRE = "id.imki.app.REMIND"
    const val DONE = "id.imki.app.REMIND_DONE"
    const val SNOOZE = "id.imki.app.REMIND_SNOOZE"

    fun channel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val ch = NotificationChannel(CHANNEL, "Pengingat IMKI", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Pengingat dan to-do"
            enableVibration(true)
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun pi(context: Context, t: TaskItem, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, t.code + action.hashCode(),
            Intent(context, ReminderReceiver::class.java).setAction(action).putExtra("id", t.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    @SuppressLint("ScheduleExactAlarm")
    fun schedule(context: Context, t: TaskItem, at: Long = t.due) {
        if (t.done || at <= 0L || at < System.currentTimeMillis() - 60_000) return
        val am = context.getSystemService(AlarmManager::class.java)
        val p = pi(context, t, FIRE)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        }
    }

    fun cancel(context: Context, t: TaskItem) {
        context.getSystemService(AlarmManager::class.java).cancel(pi(context, t, FIRE))
        NotificationManagerCompat.from(context).cancel(t.code)
    }

    fun rescheduleAll(context: Context) {
        TaskStore.init(context)
        TaskStore.items.value.filter { !it.done && it.due > System.currentTimeMillis() }.forEach { schedule(context, it) }
    }

    fun notify(context: Context, t: TaskItem) {
        channel(context)
        val open = PendingIntent.getActivity(
            context, t.code, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_ACTION, "tasks")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Pengingat dari IMKI")
            .setContentText(t.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(t.title))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open).setAutoCancel(true)
            .addAction(0, "Selesai", pi(context, t, DONE))
            .addAction(0, "Tunda 10 menit", pi(context, t, SNOOZE))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(t.code, n) }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TaskStore.init(context)
        val t = TaskStore.get(intent.getStringExtra("id") ?: return) ?: return
        when (intent.action) {
            Reminders.FIRE -> {
                Reminders.notify(context, t)
                when (t.repeat) {
                    "daily" -> TaskStore.update(context, t.copy(due = t.due + 86_400_000L))
                    "weekly" -> TaskStore.update(context, t.copy(due = t.due + 7 * 86_400_000L))
                }
            }
            Reminders.DONE -> {
                NotificationManagerCompat.from(context).cancel(t.code)
                if (t.repeat.isBlank()) TaskStore.update(context, t.copy(done = true))
            }
            Reminders.SNOOZE -> {
                NotificationManagerCompat.from(context).cancel(t.code)
                Reminders.schedule(context, t, System.currentTimeMillis() + 10 * 60_000L)
            }
        }
        TaskWidget.refresh(context)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.rescheduleAll(context)
        TaskWidget.refresh(context)
    }
}
