package id.imki.app.tasks

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import id.imki.app.MainActivity
import id.imki.app.R

/** Widget layar utama: wajah IMKI, tombol ngobrol/chat, dan 3 to-do terdekat. */
class TaskWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    companion object {
        private fun open(context: Context, action: String, code: Int): PendingIntent = PendingIntent.getActivity(
            context, 9000 + code,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_ACTION, action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun views(context: Context): RemoteViews {
            TaskStore.init(context)
            val v = RemoteViews(context.packageName, R.layout.widget_imki)
            v.setOnClickPendingIntent(R.id.w_face, open(context, "chat", 1))
            v.setOnClickPendingIntent(R.id.w_talk, open(context, "listen", 2))
            v.setOnClickPendingIntent(R.id.w_chat, open(context, "chat", 3))
            v.setOnClickPendingIntent(R.id.w_tasks, open(context, "tasks", 4))
            val list = TaskStore.items.value.filter { !it.done }.take(3)
            val rows = listOf(R.id.w_t1, R.id.w_t2, R.id.w_t3)
            rows.forEachIndexed { i, id ->
                val t = list.getOrNull(i)
                if (t == null) v.setViewVisibility(id, View.GONE) else {
                    v.setViewVisibility(id, View.VISIBLE)
                    val w = TaskStore.whenText(t.due)
                    v.setTextViewText(id, "• ${t.title}" + if (w.isNotBlank()) "  ·  $w" else "")
                    v.setOnClickPendingIntent(id, open(context, "tasks", 10 + i))
                }
            }
            v.setViewVisibility(R.id.w_empty, if (list.isEmpty()) View.VISIBLE else View.GONE)
            return v
        }

        fun refresh(context: Context) {
            val m = AppWidgetManager.getInstance(context)
            val ids = m.getAppWidgetIds(ComponentName(context, TaskWidget::class.java))
            if (ids.isNotEmpty()) ids.forEach { m.updateAppWidget(it, views(context)) }
        }
    }
}
