package id.imki.app

import android.app.Application
import android.content.Intent
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Mood { IDLE, LISTENING, THINKING, SPEAKING, HAPPY, CONFUSED, SLEEPY }

/**
 * Pusat kendali IMKI: riwayat chat, kirim pesan, suara, dan ekspresi.
 * Dipakai bareng oleh layar chat dan bola melayang.
 */
object Imki {
    lateinit var app: Application
        private set
    lateinit var prefs: Prefs
        private set
    lateinit var store: ChatStore
        private set
    lateinit var brain: Brain
        private set
    lateinit var speaker: Speaker
        private set

    val scope = MainScope()

    val conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val current = MutableStateFlow(Conversation())
    val busy = MutableStateFlow(false)
    val mood = MutableStateFlow(Mood.IDLE)
    val listening = MutableStateFlow(false)
    val partial = MutableStateFlow("")
    /** Teks pendek buat ditampilin di samping bola. */
    val caption = MutableStateFlow("")
    val toast = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val uiActions = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Ada yang lagi pakai mic/speaker -> pendengar "IMKI please ON/OFF" istirahat dulu. */
    val micBusy = MutableStateFlow(false)

    private var listener: Listener? = null
    private var lastViaVoice = false

    fun init(application: Application) {
        app = application
        prefs = Prefs(application)
        // Sekali aja: pindahin pengguna lama ke gaya suara imut
        val mig = application.getSharedPreferences("imki_first", Application.MODE_PRIVATE)
        if (!mig.getBoolean("voice_cute_v", false)) {
            prefs.applyVoiceStyle("imut")
            mig.edit().putBoolean("voice_cute_v", true).apply()
        }
        store = ChatStore(application)
        brain = Brain(application, prefs, CloudAi(prefs), LocalAi(application))
        speaker = Speaker(application, prefs)
        speaker.onSpeakingChanged = { s ->
            if (s) mood.value = Mood.SPEAKING else if (mood.value == Mood.SPEAKING) mood.value = Mood.IDLE
            updateMicBusy()
        }
        refreshList()
        val last = prefs.currentChatId.takeIf { it.isNotBlank() }?.let { store.load(it) }
        if (last != null) current.value = last
    }

    private fun updateMicBusy() {
        micBusy.value = listening.value || speaker.speaking
    }

    fun refreshList() {
        conversations.value = store.list()
    }

    /** Dipanggil setelah pulihkan cadangan. */
    fun reloadChats() = scope.launch { refreshList() }

    // ------------------------------------------------------------------ riwayat

    fun newChat() {
        stopSpeaking()
        current.value = Conversation()
        prefs.currentChatId = ""
    }

    fun open(id: String) {
        store.load(id)?.let {
            stopSpeaking()
            current.value = it
            prefs.currentChatId = it.id
        }
    }

    fun delete(id: String) {
        store.delete(id)
        if (current.value.id == id) newChat()
        refreshList()
    }

    fun rename(id: String, title: String) {
        val c = (if (current.value.id == id) current.value else store.load(id)) ?: return
        val n = c.copy(title = title.trim().ifBlank { c.title }, titled = true)
        store.save(n)
        if (current.value.id == id) current.value = n
        refreshList()
    }

    private fun commit(c: Conversation) {
        current.value = c
        store.save(c)
        prefs.currentChatId = c.id
        refreshList()
    }

    // ------------------------------------------------------------------ kirim pesan

    /** Status kerja IMKI yang lagi jalan (ditampilkan di chat & samping bola). */
    val status = MutableStateFlow("")
    /** Id pesan IMKI yang lagi ditulis (streaming). */
    val streamingId = MutableStateFlow("")
    /** Bola disembunyikan sementara karena aplikasi IMKI lagi dibuka. */
    val appOpen = MutableStateFlow(false)

    fun send(text: String, viaVoice: Boolean = false, attachments: List<Attachment> = emptyList()) {
        val t = text.trim()
        if ((t.isEmpty() && attachments.isEmpty()) || busy.value) return
        lastViaVoice = viaVoice
        stopSpeaking()
        val user = Msg(fromUser = true, text = t, attachments = attachments)
        var c = current.value
        c = c.copy(messages = c.messages + user, updated = System.currentTimeMillis())
        commit(c)

        mediaIntent(t, attachments)?.let { mi ->
            val reply = Msg(fromUser = false, text = "", source = "")
            current.value = current.value.copy(messages = current.value.messages + reply)
            runMedia(mi, reply.id, viaVoice)
            return
        }
        if (attachments.isEmpty()) {
            val quick = brain.local(t)
            if (quick != null) {
                deliver(quick, viaVoice)
                return
            }
        }
        val reply = Msg(fromUser = false, text = "", source = "")
        current.value = current.value.copy(messages = current.value.messages + reply)
        runAi(current.value.messages.dropLast(1), reply.id, deep = false, viaVoice = viaVoice, phases = phasesFor(user))
    }

    /** Ulangi jawaban: IMKI mikir ulang lebih teliti dan ganti jawaban itu. */
    fun regenerate(msgId: String) {
        if (busy.value) return
        val c = current.value
        val idx = c.messages.indexOfFirst { it.id == msgId }
        if (idx <= 0) return
        val history = c.messages.subList(0, idx)
        val lastUser = history.lastOrNull { it.fromUser } ?: return
        stopSpeaking()
        mediaIntent(lastUser.text, lastUser.attachments)?.let { mi ->
            replaceMsg(msgId) { it.copy(text = "", source = "", attachments = emptyList()) }
            runMedia(mi, msgId, false)
            return
        }
        if (lastUser.attachments.isEmpty()) {
            brain.local(lastUser.text)?.let { q ->
                replaceMsg(msgId) { it.copy(text = q.text, source = q.source) }
                return
            }
        }
        replaceMsg(msgId) { it.copy(text = "", source = "") }
        runAi(history, msgId, deep = true, viaVoice = false,
            phases = listOf("Ngecek ulang jawaban sebelumnya…", "Verifikasi fakta & hitungan…", "Nyusun jawaban yang lebih pasti…"))
    }

    private fun replaceMsg(id: String, f: (Msg) -> Msg) {
        val cur = current.value
        val list = cur.messages.map { if (it.id == id) f(it) else it }
        current.value = cur.copy(messages = list)
    }

    /** Teks yang boleh ditampilkan/diucapkan saat streaming (perintah [[CMD]] disembunyikan). */
    private fun visible(raw: String): String {
        var t = raw.replace(Regex("\\[\\[\\s*CMD\\s*:[^\\]]*]]", RegexOption.IGNORE_CASE), "")
        val open = t.indexOf("[[")
        if (open >= 0) t = t.substring(0, open)
        return t
    }

    private fun runAi(history: List<Msg>, replyId: String, deep: Boolean, viaVoice: Boolean, phases: List<String>) {
        busy.value = true
        mood.value = Mood.THINKING
        streamingId.value = replyId
        val speakIt = prefs.voiceReply || viaVoice
        var continueListening = false
        if (speakIt) speaker.streamStart { if (continueListening) startListening() }

        val raw = StringBuilder()
        var spokenUpTo = 0
        var gotChunk = false
        var lastUi = 0L

        // status yang ganti-ganti sesuai kerjaan sampai teks pertama muncul
        val phaseJob = scope.launch {
            var i = 0
            while (!gotChunk) {
                status.value = phases[i % phases.size]
                caption.value = status.value
                if (i < phases.size - 1) i++
                kotlinx.coroutines.delay(1700)
            }
        }

        fun speakNewSentences(final: Boolean) {
            if (!speakIt) return
            val text = visible(raw.toString())
            if (text.length <= spokenUpTo) return
            val rest = text.substring(spokenUpTo)
            // jangan bacain blok kode yang belum ditutup
            val fences = Regex("```").findAll(text.substring(0, spokenUpTo)).count()
            if (fences % 2 == 1) {
                val close = rest.indexOf("```")
                if (close < 0) return
                spokenUpTo += close + 3
                speakNewSentences(final); return
            }
            val cut = if (final) rest.length else {
                val m = Regex("[.!?…](\\s|$)|\\n").findAll(rest).lastOrNull() ?: return
                m.range.last + 1
            }
            var piece = rest.substring(0, cut)
            val fenceAt = piece.indexOf("```")
            if (fenceAt >= 0) piece = piece.substring(0, fenceAt).also { spokenUpTo += fenceAt + 3 - cut }
            spokenUpTo += cut
            speaker.streamAdd(piece)
        }

        scope.launch {
            val ans = try {
                brain.ai(
                    history, deep,
                    onChunk = { chunk ->
                        scope.launch {
                            raw.append(chunk)
                            if (!gotChunk) {
                                gotChunk = true
                                status.value = "Lagi nulis jawaban…"
                                mood.value = Mood.HAPPY
                            }
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 60) {
                                lastUi = now
                                val v = visible(raw.toString())
                                replaceMsg(replyId) { it.copy(text = v) }
                                caption.value = Speaker.cleanForSpeech(v).takeLast(140)
                            }
                            speakNewSentences(false)
                        }
                    },
                    onStatus = { st -> scope.launch { status.value = st; caption.value = st } },
                )
            } catch (e: Throwable) {
                Answer("Ada error: ${e.message}", "IMKI")
            }
            // tunggu potongan terakhir yang mungkin masih antre di main thread
            kotlinx.coroutines.yield()
            gotChunk = true
            phaseJob.cancel()
            status.value = ""
            streamingId.value = ""
            busy.value = false
            val source = if (deep) ans.source + " • dicek ulang" else ans.source
            replaceMsg(replyId) { it.copy(text = ans.text, source = source, time = System.currentTimeMillis()) }
            commit(current.value.copy(updated = System.currentTimeMillis()))
            caption.value = Speaker.cleanForSpeech(ans.text).take(140)
            mood.value = when {
                ans.source == "IMKI" -> Mood.CONFUSED
                ans.uiAction == "bubble_off" -> Mood.SLEEPY
                else -> Mood.HAPPY
            }
            ans.uiAction?.let { handleUiAction(it) }
            continueListening = viaVoice && prefs.conversationMode && !ans.endConversation && ans.uiAction == null
            if (speakIt) {
                if (raw.isEmpty()) {
                    // jawaban gak di-stream (AI offline / error) -> bacain semuanya
                    speaker.streamAdd(ans.text)
                } else {
                    raw.setLength(0); raw.append(ans.text)
                    speakNewSentences(true)
                }
                speaker.streamEnd()
            } else if (continueListening) startListening()
            if (!deep) maybeTitle()
        }
    }

    /** Status yang muncul sesuai jenis permintaan, kayak orang yang lagi ngerjain. */
    private fun phasesFor(m: Msg): List<String> {
        val t = m.text.lowercase()
        val kinds = m.attachments.map { it.kind }
        return when {
            "image" in kinds -> listOf("Ngeliat fotonya…", "Nganalisa detail di foto…", "Nyusun penjelasan…")
            "pdf" in kinds || "text" in kinds -> listOf("Membaca dokumen…", "Nyari poin-poin penting…", "Nyusun rangkuman…")
            Regex("makalah|skripsi|jurnal|proposal|essay|esai|laporan|artikel").containsMatchIn(t) ->
                listOf("Memahami tugasnya…", "Nyusun kerangka…", "Nulis isi per bagian…", "Ngerapihin bahasanya…")
            Regex("tabel|bandingkan|bandingin|perbandingan|vs\\b|beda").containsMatchIn(t) ->
                listOf("Ngumpulin datanya…", "Nyusun tabel perbandingan…")
            Regex("hitung|berapa|rumus|persamaan|matematika|\\d+\\s*[x*/+-]\\s*\\d+").containsMatchIn(t) ->
                listOf("Ngitung dulu…", "Ngecek hasil hitungan…")
            Regex("terjemah|translate|artinya|bahasa inggris").containsMatchIn(t) -> listOf("Nerjemahin…")
            Regex("kode|coding|program|script|python|kotlin|javascript|html|error").containsMatchIn(t) ->
                listOf("Baca masalahnya…", "Nulis kodenya…", "Ngecek kodenya…")
            Regex("resep|masak").containsMatchIn(t) -> listOf("Nyari resepnya…", "Nyusun langkah-langkah…")
            Regex("ringkas|rangkum|simpulkan").containsMatchIn(t) -> listOf("Membaca isinya…", "Ngerangkum…")
            Regex("ide|saran|rekomendasi").containsMatchIn(t) -> listOf("Nyari ide…", "Milih yang paling pas…")
            else -> listOf("Memahami pertanyaan…", "Mikir jawabannya…")
        }
    }

    // ------------------------------------------------------------------ gambar lewat chat

    private sealed class MediaIntent {
        data class Gen(val prompt: String) : MediaIntent()
        data class RemoveBg(val path: String) : MediaIntent()
        data class RemoveObject(val path: String) : MediaIntent()
        data class Edit(val path: String, val edit: id.imki.app.media.PhotoEdit) : MediaIntent()
        data class OpenEditor(val path: String) : MediaIntent()
    }

    private val genRe = Regex(
        "^(?:(?:tolong|imki|coba|dong|pls|please|aku mau|gua mau|gue mau|saya mau|mau) )*(?:bikin|buat|buatkan|bikinin|buatin|gambarin|gambarkan|generate|create|make|draw)(?: aku| gua| gue| saya)?(?: sebuah| satu| 1)? (?:gambar|foto|ilustrasi|lukisan|image|picture|logo|wallpaper|poster|stiker|sticker)(?: (?:tentang|dari|berupa|yang|of|soal))? (.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val gambarinRe = Regex("^(?:tolong |coba )?(?:gambarin|gambarkan|draw) (.+)$", RegexOption.IGNORE_CASE)
    private val bgRe = Regex("(hapus|buang|hilangin|hilangkan|remove|apus|ilangin)\\s+(\\w+\\s+)?(background|bg|latar)", RegexOption.IGNORE_CASE)
    private val objRe = Regex("(hapus|buang|hilangin|hilangkan|remove|apus|ilangin)\\s+(objek|object|orang|tulisan|benda|sesuatu|barang|teks|watermark)", RegexOption.IGNORE_CASE)

    private fun mediaIntent(t: String, att: List<Attachment>): MediaIntent? {
        val img = att.firstOrNull { it.kind == "image" }
        if (img != null) {
            if (bgRe.containsMatchIn(t)) return MediaIntent.RemoveBg(img.path)
            if (objRe.containsMatchIn(t)) return MediaIntent.RemoveObject(img.path)
            val editWord = Regex("(edit|ubah|jadiin|jadikan|bikin|buat|ganti|kasih|tambah|putar|puter|rotate|flip|crop|potong)", RegexOption.IGNORE_CASE).containsMatchIn(t)
            if (editWord) id.imki.app.media.PhotoOps.fromText(t)?.let { return MediaIntent.Edit(img.path, it) }
            if (Regex("^(tolong )?(edit|crop|potong|kasih teks|tambah(in)? teks)", RegexOption.IGNORE_CASE).containsMatchIn(t.trim())) return MediaIntent.OpenEditor(img.path)
            return null
        }
        if (att.isNotEmpty()) return null
        genRe.find(t.trim())?.let { return MediaIntent.Gen(it.groupValues[1].trim()) }
        gambarinRe.find(t.trim())?.let { return MediaIntent.Gen(it.groupValues[1].trim()) }
        return null
    }

    private fun runMedia(mi: MediaIntent, replyId: String, viaVoice: Boolean) {
        busy.value = true
        mood.value = Mood.THINKING
        streamingId.value = replyId
        status.value = "Siapin gambar…"
        scope.launch {
            val res: Pair<String, Attachment?> = try {
                withContext(Dispatchers.IO) {
                    when (mi) {
                        is MediaIntent.Gen -> {
                            val f = id.imki.app.media.ImageTools.generate(app, mi.prompt, "Bebas", "1:1") { st -> status.value = st; caption.value = st }
                            "Taraa, ini gambarnya, ${prefs.userCall}! Ketuk gambarnya buat lihat besar, atau tekan ulangi kalau mau versi lain." to
                                Attachment("image", f.absolutePath, f.name, "image/jpeg")
                        }
                        is MediaIntent.RemoveBg -> {
                            val bmp = id.imki.app.media.ImageTools.load(mi.path) ?: throw IllegalStateException("Fotonya gak kebaca")
                            val m = id.imki.app.media.BgRemove.mask(app, bmp) { st -> status.value = st; caption.value = st }
                            val out = id.imki.app.media.BgRemove.compose(bmp, id.imki.app.media.BgRemove.refine(m, bmp.width, bmp.height), null)
                            val f = id.imki.app.media.ImageTools.save(app, out, png = true)
                            "Udah aku hapus background-nya (PNG transparan). Kalau tepinya kurang rapi, buka menu Gambar > Hapus background buat dirapiin pakai kuas." to
                                Attachment("image", f.absolutePath, f.name, "image/png")
                        }
                        is MediaIntent.Edit -> {
                            status.value = "Lagi ngedit fotonya…"
                            val bmp = id.imki.app.media.ImageTools.load(mi.path, 3000) ?: throw IllegalStateException("Fotonya gak kebaca")
                            var ed = mi.edit
                            if (ed.squareCrop) {
                                val o = id.imki.app.media.PhotoOps.oriented(bmp, ed)
                                ed = ed.copy(crop = id.imki.app.media.PhotoOps.centerSquare(o.width, o.height))
                            }
                            val f = id.imki.app.media.ImageTools.save(app, id.imki.app.media.PhotoOps.render(bmp, ed), png = false)
                            "Udah jadi, ${prefs.userCall}! Mau diatur lebih detail? Buka menu Edit di bola IMKI." to
                                Attachment("image", f.absolutePath, f.name, "image/jpeg")
                        }
                        is MediaIntent.OpenEditor -> {
                            withContext(Dispatchers.Main) { handleUiAction("edit:photo:" + mi.path) }
                            "Aku buka editor fotonya ya." to null
                        }
                        is MediaIntent.RemoveObject -> {
                            withContext(Dispatchers.Main) { handleUiAction("image:object:" + mi.path) }
                            "Aku buka editor Hapus objek ya. Coret objek yang mau dihilangin, terus tekan Hapus." to null
                        }
                    }
                }
            } catch (e: Throwable) {
                "Yah, gagal: ${e.message ?: "coba lagi sebentar ya"}" to null
            }
            replaceMsg(replyId) { it.copy(text = res.first, source = if (res.second != null) "Gambar IMKI" else "IMKI", attachments = listOfNotNull(res.second)) }
            store.save(current.value)
            streamingId.value = ""
            status.value = ""
            busy.value = false
            mood.value = if (res.second != null) Mood.HAPPY else Mood.IDLE
            caption.value = res.first.take(140)
            if (prefs.voiceReply || viaVoice) speak(res.first, false)
        }
    }

    private fun deliver(ans: Answer, viaVoice: Boolean) {
        val reply = Msg(fromUser = false, text = ans.text, source = ans.source)
        val c = current.value
        commit(c.copy(messages = c.messages + reply, updated = System.currentTimeMillis()))
        caption.value = Speaker.cleanForSpeech(ans.text).take(140)
        mood.value = when {
            ans.source == "IMKI" && ans.text.startsWith("Maaf") -> Mood.CONFUSED
            ans.uiAction == "bubble_off" -> Mood.SLEEPY
            else -> Mood.HAPPY
        }
        ans.uiAction?.let { handleUiAction(it) }
        val shouldSpeak = !ans.silent && (prefs.voiceReply || viaVoice)
        val continueListening = viaVoice && prefs.conversationMode && !ans.endConversation && ans.uiAction == null
        if (shouldSpeak) speak(ans.text, continueListening)
        else if (continueListening) startListening()
    }

    private fun speak(text: String, thenListen: Boolean) {
        speaker.speak(text) {
            if (thenListen) startListening()
        }
    }

    private fun handleUiAction(a: String) {
        when (a) {
            "bubble_on" -> ImkiService.showBubble(app)
            "bubble_off" -> ImkiService.hideBubble(app)
            else -> {
                if (!uiActions.tryEmit(a) || !MainActivity.visible) {
                    app.startActivity(
                        Intent(app, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra(MainActivity.EXTRA_ACTION, a)
                    )
                }
            }
        }
    }

    private suspend fun maybeTitle() {
        val c = current.value
        if (c.titled) return
        val u = c.messages.firstOrNull { it.fromUser } ?: return
        val a = c.messages.firstOrNull { !it.fromUser } ?: return
        val title = brain.makeTitle(u.text, a.text)
        val now = current.value
        if (now.id == c.id) commit(now.copy(title = title, titled = true))
    }

    // ------------------------------------------------------------------ suara

    fun stopSpeaking() {
        speaker.stop()
    }

    fun toggleListening() {
        if (listening.value) stopListening() else startListening()
    }

    fun startListening() {
        stopSpeaking()
        val l = listener ?: Listener(app, object : Listener.Callback {
            override fun onListening() {
                listening.value = true
                mood.value = Mood.LISTENING
                caption.value = "Aku dengerin…"
                updateMicBusy()
            }

            override fun onLevel(level: Float) {}

            override fun onPartial(text: String) {
                partial.value = text
                caption.value = text
            }

            override fun onResult(text: String) {
                listening.value = false
                partial.value = ""
                updateMicBusy()
                send(text, viaVoice = true)
            }

            override fun onListenError(message: String, silent: Boolean) {
                listening.value = false
                partial.value = ""
                mood.value = if (silent) Mood.IDLE else Mood.CONFUSED
                caption.value = message
                updateMicBusy()
                if (!silent) toast.tryEmit(message)
            }
        }).also { listener = it }
        listening.value = true
        updateMicBusy()
        l.start(!Net.isOnline(app), prefs.preferOfflineStt, prefs.language)
    }

    fun stopListening() {
        listener?.stop()
        listening.value = false
        partial.value = ""
        if (mood.value == Mood.LISTENING) mood.value = Mood.IDLE
        updateMicBusy()
    }
}

class ImkiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Imki.init(this)
        ImkiService.createChannel(this)
        // cek update otomatis di belakang
        Imki.scope.launch { runCatching { Updater.check(this@ImkiApp, manual = false) } }
        runCatching {
            id.imki.app.tasks.TaskStore.init(this)
            id.imki.app.tasks.Reminders.channel(this)
            id.imki.app.tasks.Reminders.rescheduleAll(this)
        }
    }
}
