package id.imki.app

import android.app.Application
import android.content.Intent
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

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

    fun send(text: String, viaVoice: Boolean = false) {
        val t = text.trim()
        if (t.isEmpty() || busy.value) return
        lastViaVoice = viaVoice
        stopSpeaking()
        val user = Msg(fromUser = true, text = t)
        var c = current.value
        c = c.copy(messages = c.messages + user, updated = System.currentTimeMillis())
        commit(c)

        val quick = brain.local(t)
        if (quick != null) {
            deliver(quick, viaVoice)
            return
        }
        busy.value = true
        mood.value = Mood.THINKING
        caption.value = "Mikir dulu…"
        scope.launch {
            val ans = try {
                brain.ai(current.value.messages)
            } catch (e: Throwable) {
                Answer("Ada error: ${e.message}", "IMKI")
            }
            busy.value = false
            deliver(ans, viaVoice)
            maybeTitle()
        }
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
        val quick = brain.local(lastUser.text)
        busy.value = true
        mood.value = Mood.THINKING
        caption.value = "Ngecek ulang…"
        scope.launch {
            val ans = if (quick != null) quick else try {
                brain.ai(history, deep = true)
            } catch (e: Throwable) {
                Answer("Ada error: ${e.message}", "IMKI")
            }
            busy.value = false
            val cur = current.value
            val list = cur.messages.toMutableList()
            val i = list.indexOfFirst { it.id == msgId }
            if (i >= 0) list[i] = list[i].copy(text = ans.text, source = ans.source + " • dicek ulang", time = System.currentTimeMillis())
            commit(cur.copy(messages = list, updated = System.currentTimeMillis()))
            mood.value = if (ans.source == "IMKI") Mood.CONFUSED else Mood.HAPPY
            if (prefs.voiceReply) speak(ans.text, false)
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
    }
}
