package id.imki.app

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import java.util.Locale

object Net {
    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}

/** Bahasa yang bisa dipilih buat dengerin & ngomong. */
data class Lang(val code: String, val name: String) {
    val locale: Locale get() = Locale.forLanguageTag(code)
}

object Languages {
    val all = listOf(
        Lang("id-ID", "Bahasa Indonesia"),
        Lang("en-US", "English (US)"),
        Lang("en-GB", "English (UK)"),
        Lang("ms-MY", "Bahasa Melayu"),
        Lang("jv-ID", "Basa Jawa"),
        Lang("su-ID", "Basa Sunda"),
        Lang("ar-SA", "العربية (Arab)"),
        Lang("zh-CN", "中文 (Mandarin)"),
        Lang("ja-JP", "日本語 (Jepang)"),
        Lang("ko-KR", "한국어 (Korea)"),
        Lang("th-TH", "ไทย (Thai)"),
        Lang("vi-VN", "Tiếng Việt"),
        Lang("fil-PH", "Filipino"),
        Lang("hi-IN", "हिन्दी (Hindi)"),
        Lang("es-ES", "Español"),
        Lang("pt-BR", "Português (Brasil)"),
        Lang("fr-FR", "Français"),
        Lang("de-DE", "Deutsch"),
        Lang("it-IT", "Italiano"),
        Lang("nl-NL", "Nederlands"),
        Lang("ru-RU", "Русский"),
        Lang("tr-TR", "Türkçe"),
    )

    fun find(code: String) = all.firstOrNull { it.code == code } ?: all.first()
}

/** IMKI ngecek sendiri spesifikasi HP yang lagi dipakai. */
data class DeviceInfo(
    val brand: String,
    val model: String,
    val android: String,
    val sdk: Int,
    val chipset: String,
    val ramGb: Double,
    val freeStorageGb: Double,
    val abi: String,
) {
    val summary: String
        get() = "$brand $model • Android $android • RAM ${"%.1f".format(ramGb)} GB • " +
            "sisa memori ${"%.1f".format(freeStorageGb)} GB • $chipset"

    companion object {
        fun read(context: Context): DeviceInfo {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val stat = StatFs(context.filesDir.absolutePath)
            val chip = if (Build.VERSION.SDK_INT >= 31) {
                listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL).filter { it.isNotBlank() && it != "unknown" }.joinToString(" ")
            } else Build.HARDWARE
            return DeviceInfo(
                brand = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
                model = Build.MODEL,
                android = Build.VERSION.RELEASE,
                sdk = Build.VERSION.SDK_INT,
                chipset = chip.ifBlank { Build.HARDWARE },
                ramGb = mi.totalMem / 1_073_741_824.0,
                freeStorageGb = stat.availableBytes / 1_073_741_824.0,
                abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "",
            )
        }
    }
}
