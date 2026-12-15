package id.imki.app

import android.app.DownloadManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Update otomatis IMKI:
 * GitHub Actions bikin rilis "build-N" berisi IMKI.apk tiap ada perubahan.
 * IMKI ngecek sendiri (tiap buka, maks 1x per 3 jam), download di belakang,
 * lalu tinggal ketuk "Pasang" (Android selalu minta 1 ketukan buat install).
 */
object Updater {
    /** Repo tempat rilis APK. */
    const val REPO = "RHackP/imki"
    private const val NOTIF_ID = 8

    data class Release(val build: Int, val apkUrl: String)

    fun currentBuild(context: Context): Int {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
    }

    private fun fetchLatest(): Release? {
        val conn = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            if (conn.responseCode != 200) return null
            val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val build = o.optString("tag_name").substringAfter("build-").toIntOrNull() ?: return null
            val assets = o.optJSONArray("assets") ?: return null
            var url: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) url = a.optString("browser_download_url")
            }
            url?.let { Release(build, it) }
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun apkFile(context: Context, build: Int) =
        File(File(context.getExternalFilesDir(null) ?: context.filesDir, "update").apply { mkdirs() }, "IMKI-$build.apk")

    /**
     * Cek & siapin update. [manual] = dipencet dari Pengaturan (abaikan jeda 3 jam).
     * Return pesan status buat ditampilkan.
     */
    suspend fun check(context: Context, manual: Boolean): String {
        val app = context.applicationContext
        val sp = app.getSharedPreferences("imki_update", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!manual && now - sp.getLong("last_check", 0) < 3 * 3600_000L) return ""
        if (!Net.isOnline(app)) return "Lagi offline, gak bisa cek update."
        sp.edit().putLong("last_check", now).apply()

        val rel = withContext(Dispatchers.IO) { fetchLatest() }
            ?: return "Belum bisa cek update (tempat update belum publik / belum ada rilis)."
        val cur = currentBuild(app)
        // bersihin file update lama
        apkFile(app, 0).parentFile?.listFiles()?.forEach { f ->
            val b = f.name.removePrefix("IMKI-").removeSuffix(".apk").toIntOrNull() ?: 0
            if (b <= cur) f.delete()
        }
        if (rel.build <= cur) return "IMKI udah paling baru."

        val file = apkFile(app, rel.build)
        if (!(file.exists() && file.length() > 1_000_000)) {
            file.delete()
            val dm = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = dm.enqueue(
                DownloadManager.Request(Uri.parse(rel.apkUrl))
                    .setTitle("Update IMKI")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationUri(Uri.fromFile(file))
            )
            // tunggu selesai (maks 15 menit)
            var ok = false
            repeat(900) {
                delay(1000)
                dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                    if (c.moveToFirst()) {
                        when (c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                            DownloadManager.STATUS_SUCCESSFUL -> ok = true
                            DownloadManager.STATUS_FAILED -> { file.delete(); return "Download update gagal, nanti dicoba lagi." }
                        }
                    }
                }
                if (ok) return@repeat
            }
            if (!ok) return "Download update kelamaan, nanti dicoba lagi."
        }
        notifyReady(app, file)
        if (MainActivity.visible) install(app, file)
        return "Update baru siap dipasang."
    }

    private fun installIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun install(context: Context, file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        runCatching { context.startActivity(installIntent(context, file)) }
    }

    private fun notifyReady(context: Context, file: File) {
        val pi = PendingIntent.getActivity(
            context, 9, installIntent(context, file),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(context, ImkiService.CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Update IMKI udah siap")
            .setContentText("Ketuk buat pasang. Data & pengaturan kamu aman.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, n) }
    }
}
