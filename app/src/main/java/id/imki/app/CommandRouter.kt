package id.imki.app

import android.Manifest
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Perintah lokal yang jalan TANPA internet.
 * handle() mengembalikan null kalau kalimatnya bukan perintah (lalu dilempar ke AI kalau online).
 */
class CommandRouter(private val act: Context, private val prefs: Prefs, private val host: Host) {

    /** Yang perlu bantuan layar (minta izin). */
    interface Host {
        fun requestPermissionThen(permission: String, retryText: String)
        fun requestOptional(permission: String)
    }


    data class Result(
        val reply: String,
        val endConversation: Boolean = false,
        val silent: Boolean = false,
        /** Aksi buat layar IMKI, misal buka scanner. */
        val uiAction: String? = null,
    )

    private val idLocale = Locale("id", "ID")
    private var torchOn = false
    private val call get() = prefs.userCall

    fun handle(raw: String): Result? {
        val t = clean(TextParse.normalize(raw))
        if (t.isBlank()) return null

        // urutan penting: yang paling spesifik dulu
        return stop(t)
            ?: imkiTools(t)
            ?: help(t)
            ?: flashlight(t)
            ?: tasks(t)
            ?: timer(t)
            ?: alarm(t)
            ?: timeDate(t)
            ?: battery(t)
            ?: volume(t)
            ?: media(t)
            ?: call(t)
            ?: message(t)
            ?: navigate(t)
            ?: webSearch(t)
            ?: notes(t)
            ?: settingsPanels(t)
            ?: camera(t)
            ?: openApp(t)
            ?: calculate(t)
            ?: offlineSmallTalk(t)
    }

    /** Buang kata panggilan & basa-basi di awal/akhir kalimat. */
    private fun clean(t: String): String {
        var s = " $t "
        listOf(
            "hey imki", "hai imki", "halo imki", "oke imki", "ok imki", "imki please", "imki",
            "tolong", "dong", "ya", "please", "bisa", "coba", "kak", "bro", "bos", "sekarang"
        ).forEach { s = s.replace(Regex("(^|\\s)${Regex.escape(it)}(?=\\s|$)"), " ") }
        return s.replace(Regex("[,.]+\\s*$"), "").replace(Regex("\\s+"), " ").trim()
    }

    private fun has(t: String, vararg words: String) = words.any { Regex("(^|\\s)$it(\\s|$)").containsMatchIn(t) }
    private fun hasRe(t: String, re: String) = Regex(re).containsMatchIn(t)

    private fun start(intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        act.startActivity(intent); true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    // ---------------------------------------------------------------- stop / bantuan

    private fun stop(t: String): Result? {
        if (Regex("^(stop|berhenti|diam|udah|sudah|cukup|batal|gak jadi|nggak jadi|tidak jadi|makasih|terima kasih|thanks|thank you|dah|bye|selesai)( ya| deh| dulu| imki)*$").matches(t)) {
            val bye = if (t.startsWith("makasih") || t.startsWith("terima") || t.startsWith("thank"))
                "Sama-sama, $call." else "Oke, $call."
            return Result(bye, endConversation = true)
        }
        return null
    }

    private val studentRe = Regex(
        "^(?:(?:tolong|imki|coba|bisa|pls|please|dong|aku mau|gua mau|gue mau|saya mau|mau) )*(bikin|buat|buatkan|bikinin|buatin|garap|garapin|susun|susunin|kerjain) (makalah|skripsi|jurnal|artikel jurnal|proposal( penelitian)?|laporan( praktikum)?|esai|essay|ppt|presentasi|powerpoint|slide)( (?:tentang|mengenai|soal|judul|dengan judul|bertema)? ?(.*))?$"
    )

    private fun imkiTools(t: String): Result? {
        if (hasRe(t, "(scan|pindai|baca|cek) (barcode|qr|kode qr|qr code|kode batang)") ||
            hasRe(t, "^(scan|pindai)$")) return Result("Buka scanner.", silent = true, uiAction = "scan")
        if (hasRe(t, "(bikin|buat|buatkan|bikinin|generate) (barcode|qr|kode qr|qr code|kode batang)"))
            return Result("Buka pembuat barcode.", silent = true, uiAction = "barcode_make")
        Regex("(?:bikin|buat|generate|buatkan|bikinin|buatin) (?:sebuah |satu )?video(?: (?:tentang|soal|dari|yang|berupa))? ?(.*)$").find(t)?.let {
            return Result("Siap, aku buka pembuat video ya, $call.", silent = true, uiAction = "video:" + it.groupValues[1].trim())
        }
        studentRe.find(t)?.let { m ->
            val kind = m.groupValues[2]
            val type = when {
                kind.startsWith("skripsi") -> "SKRIPSI"
                kind.startsWith("jurnal") || kind.startsWith("artikel") -> "JURNAL"
                kind.startsWith("proposal") -> "PROPOSAL"
                kind.startsWith("laporan") -> "LAPORAN"
                kind.startsWith("esai") || kind.startsWith("essay") -> "ESAI"
                kind.startsWith("ppt") || kind.startsWith("presentasi") || kind.startsWith("powerpoint") || kind.startsWith("slide") -> "PPT"
                else -> "MAKALAH"
            }
            val topic = m.groupValues[6].trim().removeSuffix(" dong").removeSuffix(" ya")
            return Result("Siap, aku buka Mode Mahasiswa ya, $call.", silent = true, uiAction = "student:$type:$topic")
        }
        if (hasRe(t, "^(buka )?mode mahasiswa$")) return Result("Buka Mode Mahasiswa.", silent = true, uiAction = "student")
        if (hasRe(t, "^(buka )?(peta|maps|map)( imki)?$")) return Result("Buka peta.", silent = true, uiAction = "maps")
        Regex("^(?:tolong |coba )?(?:cari|cariin|tunjukin|tunjukkan|lihat|liat)(?:kan)? (.+?) (?:di|pakai|pake) (?:peta|maps|map)$").find(t)?.let {
            return Result("Aku cariin di peta ya.", silent = true, uiAction = "maps:" + it.groupValues[1])
        }
        Regex("^(?:cari|cariin|ada) (spbu|atm|masjid|apotek|minimarket|bengkel|rumah sakit|klinik|toilet)( terdekat| di dekat sini| deket sini| sekitar sini)$").find(t)?.let {
            return Result("Aku cariin di peta ya.", silent = true, uiAction = "maps:" + it.groupValues[1])
        }
        return null
    }

    private fun help(t: String): Result? {
        if (hasRe(t, "(bisa apa|bisa ngapain|apa aja yang bisa|bantuan|^help$|daftar perintah)")) {
            return Result(
                "Tanpa internet aku bisa: nyalain senter, pasang alarm dan timer, kasih tahu jam, tanggal dan baterai, " +
                    "atur volume, kontrol musik, buka aplikasi, telpon dan SMS kontak, bikin catatan, dan ngitung. " +
                    "Kalau ada internet, aku bisa ngobrol dan jawab pertanyaan apa aja. Kalau AI offline sudah didownload, aku tetap bisa ngobrol tanpa internet."
            )
        }
        return null
    }

    // ---------------------------------------------------------------- senter

    private fun flashlight(t: String): Result? {
        if (!hasRe(t, "(senter|flash ?light|lampu flash|lampu hp|torch|\\bflash\\b)")) return null
        val wantOff = hasRe(t, "(mati|matiin|matikan|off|padam|padamkan)")
        val wantOn = !wantOff && hasRe(t, "(nyala|nyalain|nyalakan|hidup|hidupin|hidupkan|on|aktif|aktifkan|idupin)")
        val target = when {
            wantOff -> false
            wantOn -> true
            else -> !torchOn
        }
        return try {
            val cm = act.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return Result("HP ini gak punya lampu flash, $call.")
            cm.setTorchMode(id, target)
            torchOn = target
            Result(if (target) "Senter nyala." else "Senter mati.")
        } catch (e: Exception) {
            Result("Senter gagal dinyalain. Mungkin kamera lagi dipakai aplikasi lain.")
        }
    }

    // ---------------------------------------------------------------- jam, tanggal, baterai

    private fun timeDate(t: String): Result? {
        val now = Date()
        if (hasRe(t, "(jam berapa|pukul berapa|what time|waktu sekarang|sekarang jam)")) {
            val s = SimpleDateFormat("HH:mm", idLocale).format(now)
            return Result("Sekarang jam $s, $call.")
        }
        if (hasRe(t, "(tanggal berapa|hari apa|hari ini tanggal|what day|what date|tanggal sekarang)")) {
            val s = SimpleDateFormat("EEEE, d MMMM yyyy", idLocale).format(now)
            return Result("Hari ini $s.")
        }
        return null
    }

    private fun battery(t: String): Result? {
        if (!hasRe(t, "(baterai|batere|batre|battery|baterei)")) return null
        val bm = act.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        val extra = when {
            charging -> " dan lagi dicas."
            pct <= 15 -> ". Udah tipis, mending dicas, $call."
            else -> "."
        }
        return Result("Baterai $pct persen$extra")
    }

    // ---------------------------------------------------------------- pengingat & to-do

    private fun tasks(t: String): Result? {
        if (hasRe(t, "^(buka )?(daftar )?(to[- ]?do|todo|pengingat|reminder)( list)?$")) return Result("Buka to-do.", silent = true, uiAction = "tasks")
        if (hasRe(t, "(apa aja|lihat|liat|cek|baca|bacain|ada) (to[- ]?do|todo|tugas|pengingat|jadwal|reminder)") ||
            hasRe(t, "^(to[- ]?do|todo|tugas|jadwal) (aku|gua|gue|saya)?( hari ini)?( apa)?$")) {
            id.imki.app.tasks.TaskStore.init(act)
            val list = id.imki.app.tasks.TaskStore.pendingToday()
            if (list.isEmpty()) return Result("Gak ada to-do yang nunggu, $call. Santai dulu~")
            val txt = list.take(6).joinToString("; ") { it.title + id.imki.app.tasks.TaskStore.whenText(it.due).let { w -> if (w.isBlank()) "" else " ($w)" } }
            return Result("Ada ${list.size} to-do: $txt.")
        }
        val isReminder = hasRe(t, "^(tolong |coba |imki )*(ingetin|ingatkan|ingetkan|ingatin|remind)")
        val isTodo = hasRe(t, "^(tolong |coba )*(tambah|tambahin|tambahkan|masukin|catat|bikin|buat)( ke)? (to[- ]?do|todo|daftar tugas|pengingat|reminder)")
        if (!isReminder && !isTodo) return null
        val due = id.imki.app.tasks.TaskParse.due(t)
        val title = id.imki.app.tasks.TaskParse.title(t)
        if (title.isBlank()) return Result("Mau diingetin soal apa, $call?")
        if (isReminder && due == null) return Result("Jam berapa aku harus ngingetin \"$title\", $call? Misal: ingetin jam 7 malam $title.")
        val repeat = when { hasRe(t, "(setiap|tiap) hari") -> "daily"; hasRe(t, "(setiap|tiap) minggu") -> "weekly"; else -> "" }
        id.imki.app.tasks.TaskStore.add(act, id.imki.app.tasks.TaskItem(title = title, due = due ?: 0L, repeat = repeat))
        id.imki.app.tasks.TaskWidget.refresh(act)
        val w = if (due != null) " ${id.imki.app.tasks.TaskStore.whenText(due)}" else ""
        return Result(if (due != null) "Siap, nanti aku ingetin$w: $title." else "Oke, \"$title\" udah masuk to-do.")
    }

    // ---------------------------------------------------------------- alarm & timer

    private fun timer(t: String): Result? {
        val isTimer = hasRe(t, "(timer|hitung mundur|countdown|stopwatch)") ||
            (hasRe(t, "(ingetin|ingatkan|bangunin|bangunkan|alarm)") && hasRe(t, "(lagi|dari sekarang)") && TextParse.parseDuration(t) != null)
        if (!isTimer) return null
        if (hasRe(t, "(stop|matikan|matiin|batal|hapus|cancel)")) {
            return Result("Timer bisa dimatiin langsung dari notifikasi jam ya, $call.")
        }
        val sec = TextParse.parseDuration(t) ?: return Result("Timer berapa lama, $call? Misal: timer 5 menit.")
        val label = extractLabel(t) ?: "IMKI"
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, sec)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (start(i)) Result("Timer ${TextParse.durationToWords(sec)} mulai jalan.")
        else Result("Aplikasi jam di HP ini gak bisa diatur dari luar.")
    }

    private fun alarm(t: String): Result? {
        if (!hasRe(t, "(alarm|bangunin|bangunkan|ingetin|ingatkan|weker)")) return null
        if (hasRe(t, "(matikan|matiin|hapus|batal|cancel|stop)")) {
            val i = Intent(AlarmClock.ACTION_DISMISS_ALARM)
            return if (start(i)) Result("Aku bukain alarmnya, pilih yang mau dimatiin.") else Result("Gak bisa buka daftar alarm.")
        }
        val clock = TextParse.parseClock(t)
        if (clock == null) {
            if (hasRe(t, "(lihat|daftar|buka|cek)")) {
                start(Intent(AlarmClock.ACTION_SHOW_ALARMS))
                return Result("Ini daftar alarmnya.")
            }
            return if (hasRe(t, "alarm")) Result("Alarm jam berapa, $call? Misal: alarm jam 6 pagi.") else null
        }
        val (h, m) = clock
        val label = extractLabel(t) ?: "IMKI"
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val hm = String.format(idLocale, "%02d:%02d", h, m)
        return if (start(i)) Result("Alarm dipasang jam $hm.")
        else Result("Aplikasi jam di HP ini gak bisa diatur dari luar.")
    }

    /** "ingetin jam 5 buat minum obat" -> "minum obat" */
    private fun extractLabel(t: String): String? =
        Regex("(?:buat|untuk|supaya|biar)\\s+(.+)$").find(t)?.groupValues?.get(1)
            ?.replace(Regex("(jam|pukul|setengah) \\d.*$"), "")?.trim()?.takeIf { it.length > 1 }

    // ---------------------------------------------------------------- volume & musik

    private fun volume(t: String): Result? {
        val about = hasRe(t, "(volume|volum|suara hp|suaranya|bunyi)")
        if (!about && !hasRe(t, "^(mute|unmute|bisukan|senyapkan)")) return null
        val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream)
        val pctMatch = Regex("(\\d{1,3})\\s*(persen|%)").find(t)
        when {
            pctMatch != null -> {
                val p = pctMatch.groupValues[1].toInt().coerceIn(0, 100)
                am.setStreamVolume(stream, Math.round(max * p / 100f), AudioManager.FLAG_SHOW_UI)
                return Result("Volume $p persen.")
            }
            hasRe(t, "(maks|max|full|paling keras|penuh)") -> {
                am.setStreamVolume(stream, max, AudioManager.FLAG_SHOW_UI); return Result("Volume maksimal.")
            }
            hasRe(t, "(unmute|nyalakan suara|bunyikan)") -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI); return Result("Suara nyala lagi.")
            }
            hasRe(t, "(mute|bisu|senyap|matikan|matiin|diamkan)") -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI); return Result("Oke.", silent = true)
            }
            hasRe(t, "(naik|naikin|naikkan|gedein|besarin|besarkan|keras|kerasin|up|tambah)") -> {
                repeat(2) { am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }
                return Result("Volume naik.")
            }
            hasRe(t, "(turun|turunin|turunkan|kecilin|kecilkan|pelan|pelanin|down|kurangi)") -> {
                repeat(2) { am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) }
                return Result("Volume turun.")
            }
        }
        val cur = am.getStreamVolume(stream)
        return Result("Volume sekarang ${Math.round(cur * 100f / max)} persen.")
    }

    private fun mediaKey(code: Int) {
        val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val now = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    private fun media(t: String): Result? {
        val music = hasRe(t, "(lagu|musik|music|song|playlist|spotify)")
        if (hasRe(t, "(lagu |musik )?(selanjutnya|berikutnya|next|skip|ganti lagu|lewati)") && (music || hasRe(t, "^(next|skip|selanjutnya|lewati)"))) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT); return Result("Lanjut.", silent = true)
        }
        if (hasRe(t, "(sebelumnya|previous|prev|balik lagu)") && (music || hasRe(t, "^(previous|prev)"))) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS); return Result("Balik.", silent = true)
        }
        if (hasRe(t, "^(pause|jeda|stop musik|stop lagu|hentikan (lagu|musik)|matikan (lagu|musik)|matiin (lagu|musik))") ||
            (music && hasRe(t, "(pause|jeda|hentikan|stop|matikan|matiin)"))
        ) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE); return Result("Musik dijeda.", silent = true)
        }
        val playRe = Regex("^(putar|puterin|puter|putarkan|mainkan|setel|setelin|play|nyanyiin)\\s*(lagu|musik|music|song)?\\s*(.*)$")
        val m = playRe.find(t) ?: return null
        val verbOnlyMusic = m.groupValues[2].isNotEmpty() || music
        var query = m.groupValues[3].trim()
        val youtube = hasRe(query, "(di|dari|pakai|pake) (youtube|yt)$")
        val spotify = hasRe(query, "(di|dari|pakai|pake) spotify$")
        query = query.replace(Regex("\\s*(di|dari|pakai|pake) (youtube|yt|spotify)$"), "").trim()
        if (query.isEmpty() || query in listOf("lagi", "lanjut", "musik", "lagunya")) {
            if (!verbOnlyMusic && m.groupValues[1] != "play" && query.isEmpty()) return null
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); return Result("Musik diputar.", silent = true)
        }
        if (youtube) {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
            return if (start(i)) Result("Nyari $query di YouTube.") else Result("YouTube gak bisa dibuka.")
        }
        if (spotify) {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(query)))
            if (start(i)) return Result("Nyari $query di Spotify.")
        }
        val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .putExtra(SearchManager.QUERY, query)
        if (start(i)) return Result("Muter $query.")
        val yt = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
        return if (start(yt)) Result("Aku cariin $query di YouTube.") else Result("Gak ada aplikasi musik yang bisa muter itu.")
    }

    // ---------------------------------------------------------------- telpon & pesan

    private fun call(t: String): Result? {
        val m = Regex("^(telpon|telepon|telfon|tlp|call|hubungi|panggil|telponin|teleponin|vc|video call)\\s+(ke\\s+)?(.+)$").find(t)
            ?: return null
        val who = m.groupValues[3].trim()
        val number = resolveNumber(who)
        if (number == NEED_PERMISSION) {
            host.requestPermissionThen(Manifest.permission.READ_CONTACTS, t)
            return Result("Kasih izin akses kontak dulu ya, $call.")
        }
        if (number == null) return Result("Kontak \"$who\" gak ketemu, $call.")
        val canCall = act.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val i = if (canCall) Intent(Intent.ACTION_CALL, Uri.parse("tel:$number"))
        else Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
        if (!canCall) host.requestOptional(Manifest.permission.CALL_PHONE)
        return if (start(i)) Result(if (canCall) "Nelpon $who." else "Nomornya udah aku siapin, tinggal pencet tombol panggil.")
        else Result("Gak bisa nelpon dari HP ini.")
    }

    private fun message(t: String): Result? {
        val m = Regex("^(sms|kirim sms|kirim pesan|pesan|chat|wa|whatsapp|kirim wa|kirim whatsapp)\\s+(ke\\s+)?(.+?)\\s+(isinya|bilang|bilangin|yang isinya|pesannya|tulis)\\s+(.+)$").find(t)
            ?: return null
        val via = m.groupValues[1]
        val who = m.groupValues[3].trim()
        val body = m.groupValues[5].trim()
        val number = resolveNumber(who)
        if (number == NEED_PERMISSION) {
            host.requestPermissionThen(Manifest.permission.READ_CONTACTS, t)
            return Result("Kasih izin akses kontak dulu ya, $call.")
        }
        if (number == null) return Result("Kontak \"$who\" gak ketemu.")
        val isWa = via.contains("wa") || via.contains("whatsapp")
        if (isWa) {
            val digits = number.replace(Regex("[^0-9+]"), "").let {
                when {
                    it.startsWith("+") -> it.substring(1)
                    it.startsWith("0") -> "62" + it.substring(1)
                    else -> it
                }
            }
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits?text=" + Uri.encode(body)))
            return if (start(i)) Result("Pesan WhatsApp ke $who udah siap, tinggal kirim.") else Result("WhatsApp gak bisa dibuka.")
        }
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).putExtra("sms_body", body)
        return if (start(i)) Result("SMS ke $who udah siap, tinggal kirim.") else Result("Aplikasi SMS gak ketemu.")
    }

    /** Nama kontak atau nomor langsung -> nomor telpon. */
    private fun resolveNumber(who: String): String? {
        val digits = who.replace(Regex("[^0-9+]"), "")
        if (digits.length >= 5) return digits
        if (act.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return NEED_PERMISSION
        val proj = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        var best: String? = null
        var bestScore = 0
        act.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = (c.getString(0) ?: "").lowercase(idLocale)
                val score = when {
                    name == who -> 100
                    name.startsWith(who) -> 80
                    name.split(" ").any { it == who } -> 70
                    name.contains(who) -> 50
                    else -> 0
                }
                if (score > bestScore) { bestScore = score; best = c.getString(1) }
            }
        }
        return best
    }

    // ---------------------------------------------------------------- navigasi & web

    private fun navigate(t: String): Result? {
        val m = Regex("^(navigasi|arahkan|antar|antarkan|rute|jalan|pergi|tunjukin jalan|tunjukkan jalan|petunjuk arah)\\s+(ke|menuju)\\s+(.+)$").find(t)
            ?: Regex("^(cari|buka) (di )?(peta|maps|google maps)\\s+(.+)$").find(t)?.let { r ->
                return openMap(r.groupValues[4], false)
            }
            ?: return null
        return openMap(m.groupValues[3], true)
    }

    private fun openMap(place: String, nav: Boolean): Result {
        val uri = if (nav) Uri.parse("google.navigation:q=" + Uri.encode(place))
        else Uri.parse("geo:0,0?q=" + Uri.encode(place))
        if (start(Intent(Intent.ACTION_VIEW, uri))) return Result(if (nav) "Rute ke $place dibuka." else "Ini $place di peta.")
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/" + Uri.encode(place)))
        return if (start(web)) Result("Aku bukain petanya.") else Result("Aplikasi peta gak ada.")
    }

    private fun webSearch(t: String): Result? {
        val m = Regex("^(cari|carikan|cariin|search|googling|google)\\s+(di\\s+)?(google|internet|web)?\\s*(.+)$").find(t) ?: return null
        val explicit = m.groupValues[3].isNotEmpty() || m.groupValues[1] in listOf("googling", "google", "search")
        if (!explicit) return null
        val q = m.groupValues[4].trim()
        if (q.isEmpty()) return null
        val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
        if (start(i)) return Result("Nyari $q.")
        val w = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))
        return if (start(w)) Result("Nyari $q.") else Result("Browser gak ketemu.")
    }

    // ---------------------------------------------------------------- catatan

    private fun notes(t: String): Result? {
        val add = Regex("^(catat|catet|catatkan|tulis catatan|simpan catatan|bikin catatan|ingat ini|inget ini|note)\\s*:?\\s*(.+)$").find(t)
        if (add != null) {
            val content = add.groupValues[2].trim()
            prefs.notes = prefs.notes + content
            return Result("Udah dicatat: $content.")
        }
        if (hasRe(t, "(baca|lihat|apa aja|bacain|cek) catatan")) {
            val n = prefs.notes
            if (n.isEmpty()) return Result("Catatannya masih kosong, $call.")
            val last = n.takeLast(5).mapIndexed { i, s -> "${i + 1}, $s" }.joinToString(". ")
            return Result("Ada ${n.size} catatan. ${if (n.size > 5) "Lima terakhir: " else ""}$last.")
        }
        if (hasRe(t, "(hapus|bersihkan|kosongkan) (semua )?catatan")) {
            prefs.notes = emptyList()
            return Result("Semua catatan dihapus.")
        }
        return null
    }

    // ---------------------------------------------------------------- pengaturan & kamera

    private fun settingsPanels(t: String): Result? {
        val wifi = hasRe(t, "(wifi|wi-fi|wi fi)")
        val bt = hasRe(t, "(bluetooth|bluetut)")
        val data = hasRe(t, "(data seluler|paket data|internet hp|mobile data)")
        val loc = hasRe(t, "(gps|lokasi)") && hasRe(t, "(nyala|mati|aktif|buka|setting)")
        val brightness = hasRe(t, "(kecerahan|brightness|terang layar|layar terang|redup)")
        val target: Pair<Intent, String> = when {
            wifi -> (if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)) to "WiFi"
            bt -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS) to "Bluetooth"
            data -> (if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)) to "data"
            loc -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS) to "lokasi"
            brightness -> Intent(Settings.ACTION_DISPLAY_SETTINGS) to "layar"
            hasRe(t, "^(buka )?(pengaturan|setting|settings|setelan)( hp)?$") -> Intent(Settings.ACTION_SETTINGS) to "pengaturan"
            else -> return null
        }
        return if (start(target.first)) {
            Result("Android gak ngizinin aplikasi ngubah ${target.second} langsung, jadi aku bukain pengaturannya.")
        } else Result("Pengaturan ${target.second} gak bisa dibuka.")
    }

    private fun camera(t: String): Result? {
        if (!hasRe(t, "(^| )(kamera|camera|foto|selfie|potret|rekam video)( |$)")) return null
        if (!hasRe(t, "(buka|ambil|jepret|selfie|foto|rekam|nyalakan)")) return null
        val video = hasRe(t, "(video|rekam)")
        val i = Intent(if (video) MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        return if (start(i)) Result("Kamera siap.", silent = true) else Result("Kamera gak bisa dibuka.")
    }

    // ---------------------------------------------------------------- buka aplikasi

    private fun openApp(t: String): Result? {
        val m = Regex("^(buka|bukain|bukakan|jalankan|jalanin|open|launch|start|masuk ke|buka aplikasi|buka app)\\s+(aplikasi\\s+|app\\s+)?(.+)$").find(t)
            ?: return null
        val name = m.groupValues[3].trim()
        // situs web
        if (Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)+(/\\S*)?$").matches(name.replace(" titik ", ".").replace(" dot ", "."))) {
            val url = "https://" + name.replace(" titik ", ".").replace(" dot ", ".")
            return if (start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))) Result("Buka $name.") else Result("Browser gak ketemu.")
        }
        val pm = act.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
        val aliases = mapOf(
            "wa" to "whatsapp", "ig" to "instagram", "yt" to "youtube", "fb" to "facebook",
            "kalkulator" to "calculator", "galeri" to "gallery", "jam" to "clock", "kalender" to "calendar",
            "pesan" to "messages", "kontak" to "contacts", "telepon" to "phone", "telpon" to "phone",
            "peta" to "maps", "musik" to "music", "toko" to "play store", "play store" to "play store",
            "browser" to "chrome", "tiktok" to "tiktok", "file" to "files", "berkas" to "files",
            "email" to "gmail", "catatan" to "notes",
        )
        val wanted = listOfNotNull(name, aliases[name]).map { it.lowercase(idLocale) }
        var bestPkg: String? = null
        var bestCls: String? = null
        var bestLabel = ""
        var bestScore = 0
        for (ri in apps) {
            val label = ri.loadLabel(pm).toString().lowercase(idLocale)
            val pkg = ri.activityInfo.packageName
            if (pkg == act.packageName) continue
            for (w in wanted) {
                val score = when {
                    label == w -> 100
                    label.replace(" ", "") == w.replace(" ", "") -> 95
                    label.startsWith(w) -> 80
                    label.split(" ").any { it == w } -> 70
                    label.contains(w) -> 60
                    pkg.lowercase().contains(w.replace(" ", "")) -> 40
                    else -> 0
                }
                if (score > bestScore) {
                    bestScore = score; bestPkg = pkg; bestCls = ri.activityInfo.name; bestLabel = ri.loadLabel(pm).toString()
                }
            }
        }
        if (bestPkg == null) return Result("Aplikasi \"$name\" gak ketemu di HP ini, $call.")
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(bestPkg!!, bestCls!!)
        return if (start(i)) Result("Buka $bestLabel.", silent = true) else Result("$bestLabel gak bisa dibuka.")
    }

    // ---------------------------------------------------------------- kalkulator

    private fun calculate(t: String): Result? {
        val v = TextParse.tryCalculate(t) ?: return null
        return Result("Hasilnya ${TextParse.formatNumber(v)}.")
    }

    // ---------------------------------------------------------------- obrolan dasar saat offline

    private fun offlineSmallTalk(t: String): Result? {
        if (Net.isOnline(act) && prefs.hasCloudKey) return null // biar AI yang jawab
        return when {
            hasRe(t, "^(halo|hai|hi|hello|hey|pagi|siang|sore|malam|selamat (pagi|siang|sore|malam))$") -> Result(greeting())
            hasRe(t, "(siapa kamu|kamu siapa|who are you|nama kamu)") -> Result("Aku IMKI, asisten pribadimu, $call.")
            hasRe(t, "(apa kabar|gimana kabar|how are you)") -> Result("Sistem normal semua, $call. Siap bantu.")
            else -> null
        }
    }

    fun greeting(): String {
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val w = when (h) {
            in 4..10 -> "Selamat pagi"
            in 11..14 -> "Selamat siang"
            in 15..17 -> "Selamat sore"
            else -> "Selamat malam"
        }
        return "$w, $call. Ada yang bisa aku bantu?"
    }

    companion object {
        private const val NEED_PERMISSION = "\u0000perm"
    }
}
