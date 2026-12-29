package com.mhaj.ai

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.concurrent.thread

data class Msg(val mine: Boolean, val text: String, val by: String = "", val fromVoice: Boolean = false)

class MainActivity : ComponentActivity() {
    private lateinit var voice: VoiceEngine
    private var voiceReady by mutableStateOf(false)
    private lateinit var box: KeyStoreBox
    private val chat = mutableStateListOf<Msg>()
    private var busy by mutableStateOf(false)
    private var handsFree by mutableStateOf(false)
    private var status by mutableStateOf("")
    private var awake = false
    private var tab by mutableStateOf(0)
    private var taskMode by mutableStateOf(TaskMode.SMART)
    private var speakingId by mutableStateOf<String?>(null)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private var ear: SpeechRecognizer? = null

    private val BgPrimary = Color(0xFF05070F)
    private val BgSecondary = Color(0xFF0A0F1C)
    private val CardBg = Color(0xFF121C32)
    private val Elevated = Color(0xFF1E2D4A)
    private val Accent = Color(0xFF00F0FF)
    private val Accent2 = Color(0xFF3B82F6)
    private val TextPrimary = Color(0xFFE8EEF8)
    private val TextSecondary = Color(0xFF8B9BB8)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        box = KeyStoreBox(this)
        AI.memory = box.prefs.getString("memory", "") ?: ""
        taskMode = runCatching { TaskMode.valueOf(box.prefs.getString("task_mode", "SMART")!!) }.getOrDefault(TaskMode.SMART)
        runCatching {
            val old = org.json.JSONArray(box.prefs.getString("chat", "[]"))
            chat.clear()
            for (i in 0 until old.length()) {
                val o = old.getJSONObject(i)
                chat.add(Msg(o.getBoolean("m"), o.getString("t"), o.optString("by", "")))
            }
        }
        voice = VoiceEngine(
            this,
            onReady = { runOnUiThread { voiceReady = true } },
            onStart = { id -> runOnUiThread { speakingId = id } },
            onDone = { id -> runOnUiThread { if (speakingId == id) speakingId = null; if (handsFree) { listen() } } },
            onError = { id -> runOnUiThread { if (speakingId == id) speakingId = null } }
        )
        voice.init()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent, secondary = Accent2, background = BgPrimary, surface = BgSecondary, onBackground = TextPrimary, onSurface = TextPrimary, onPrimary = BgPrimary)) {
                Surface(Modifier.fillMaxSize(), color = BgPrimary) { App() }
            }
        }
    }

    override fun onStop() { handsFree = false; ear?.cancel(); status = ""; super.onStop() }
    override fun onDestroy() { ear?.destroy(); voice.shutdown(); super.onDestroy() }

    private fun saveChat() {
        val out = org.json.JSONArray()
        chat.takeLast(80).forEach { out.put(org.json.JSONObject().put("m", it.mine).put("t", it.text).put("by", it.by)) }
        box.prefs.edit().putString("chat", out.toString()).apply()
    }
    private fun remember(value: String) { AI.memory = value; box.prefs.edit().putString("memory", value).apply() }
    private fun saveMode(m: TaskMode) { taskMode = m; box.prefs.edit().putString("task_mode", m.name).apply() }
    private fun say(text: String, utteranceId: String = "reply") { voice.speak(text, utteranceId) }
    private fun stopSpeaking() { voice.stop(); speakingId = null }

    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            handsFree = false; requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); status = "Mic permission dein"; return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { status = "Speech recognition nahi"; return }
        voice.stop(); speakingId = null; ear?.destroy()
        ear = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(r: Bundle?) { status = ""; heard(r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: "") }
                override fun onError(error: Int) {
                    val quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    status = if (quiet) "" else "Mic error $error"
                    if (handsFree && quiet) window.decorView.postDelayed({ if (handsFree) listen() }, 400) else handsFree = false
                }
                override fun onReadyForSpeech(p: Bundle?) { status = "Listening..." }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(p: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK"))
        }
    }

    private fun heard(text: String) {
        if (text.isBlank()) { if (handsFree) listen(); return }
        if (!handsFree) { send(text, true); return }
        val clean = text.replace('\u06BE', '\u06C1').replace('\u0647', '\u06C1')
        if (listOf("\u0645\u06C1\u0627\u062C", "\u0645\u06BE\u0627\u062C", "mhaj").any { it in clean.lowercase() || it in clean }) {
            val command = clean.replace(Regex("(?i)\u0645\u06C1\u0627\u062C|\u0645\u06BE\u0627\u062C|mhaj|mehaj"), "").trim()
            if (command.isEmpty()) { awake = true; say("\u062C\u06CC\u060C \u0645\u06CC\u06BA \u062D\u0627\u0636\u0631 \u06C1\u0648\u06BA\u06D4") } else send(command, true)
        } else if (awake) { awake = false; send(text, true) } else if (handsFree) listen()
    }

    private fun send(text: String, fromVoice: Boolean = false) {
        if (text.isBlank() || busy) return
        tab = 1
        val mention = Regex("@(\\w+)").find(text)?.groupValues?.get(1)
        val wanted = if (mention.equals("chatgpt", true)) "OpenAI" else mention
        val prompt = text.replace(Regex("@\\w+\\s*"), "").trim()
        val history = chat.filter { it.text.isNotBlank() } + Msg(true, prompt)
        chat.add(Msg(true, text, fromVoice = fromVoice))
        val note = listOf("yaad rakho", "remember that", "\u06CC\u0627\u062F \u0631\u06A9\u06BE\u0648").firstOrNull { prompt.startsWith(it, true) }
        if (note != null) {
            remember((AI.memory + "\n" + prompt.substring(note.length).trim()).trim())
            chat.add(Msg(false, "Yaad rakh liya.")); saveChat(); if (fromVoice) say("Yaad rakh liya."); return
        }
        val lower = prompt.lowercase()
        if (listOf("image", "photo", "video", "audio", "tasveer", "\u062A\u0635\u0648\u06CC\u0631").any { lower.contains(it) } && listOf("bana", "make", "generate", "\u0628\u0646\u0627").any { lower.contains(it) }) {
            val r = "Image/video/audio generation is version mein nahi. Coding aur phone control available hain."
            chat.add(Msg(false, r)); saveChat(); if (fromVoice) say(r); return
        }
        val order = AI.route(prompt, taskMode).filter { box.get(it.keyName).isNotBlank() && (wanted == null || it.id.equals(wanted, true)) }
        if (order.isEmpty()) {
            val r = if (wanted == null) "Settings mein API key save karein." else "@$wanted ki key nahi."
            chat.add(Msg(false, r)); saveChat(); if (fromVoice) say(r); return
        }
        chat.add(Msg(false, "")); val at = chat.lastIndex; busy = true
        fun edit(f: (Msg) -> Msg) = runOnUiThread { chat[at] = f(chat[at]) }
        fun add(t: String) = edit { it.copy(text = it.text + t) }
        thread {
            var done = false; var failure = "Model nahi mila."
            for (p in order) {
                if (done) break
                try {
                    val key = box.get(p.keyName); val base = box.base(p)
                    val all = cache.getOrPut(p.id) { if (p.id == "Gemini") Gemini.models(key) else AI.models(p, base, key) }
                    for (model in AI.candidates(p.id, all, taskMode)) {
                        try {
                            edit { it.copy(by = "${p.id} \u00B7 $model") }
                            if (p.id == "Gemini") {
                                var got = false
                                Gemini.stream(key, model, history, taskMode, { got = true; add(it) }) { n, a -> got = true; add("\n\u26A1 ${Phone.run(this@MainActivity, n, a)}\n") }
                                if (got) { done = true; break }
                            } else {
                                edit { it.copy(text = AI.ask(p, base, key, model, history, taskMode)) }; done = true; break
                            }
                        } catch (e: Exception) { failure = e.message ?: failure }
                    }
                } catch (e: Exception) { failure = e.message ?: failure }
            }
            runOnUiThread {
                if (!done) edit { it.copy(text = failure) }; busy = false; saveChat()
                if (fromVoice && chat[at].text.isNotBlank()) say(chat[at].text, "msg_$at")
            }
        }
    }

    @Composable private fun App() {
        Column(Modifier.fillMaxSize()) {
            when (tab) { 0 -> HomeScreen(); 1 -> ChatScreen(); 2 -> SettingsScreen() }
            NavigationBar(containerColor = BgSecondary) {
                listOf(0 to "Home", 1 to "Chat", 2 to "Settings").forEach { (i, label) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(if (i == 0) Icons.Default.Home else if (i == 1) Icons.Default.Chat else Icons.Default.Settings, null) }, label = { Text(label) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = Accent, selectedTextColor = Accent, indicatorColor = Elevated))
                }
            }
        }
    }

    @Composable private fun HomeScreen() {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(32.dp))
            Text("MHAJ AI", style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, color = Accent))
            Text("\u0645\u06BE\u0627\u062C", color = TextSecondary)
            Text("v0.6 \u00B7 Muhammad Hassan", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(40.dp))
            IconButton(onClick = { if (handsFree) { handsFree = false; ear?.cancel(); status = "" } else { handsFree = true; listen() } }, modifier = Modifier.size(96.dp)) {
                Icon(if (handsFree) Icons.Default.Mic else Icons.Default.MicOff, null, tint = Accent, modifier = Modifier.size(48.dp))
            }
            Text(if (handsFree) "VOICE ON \u00B7 \u06A9\u06C1\u0648 \u0645\u06BE\u0627\u062C" else "Mic dabao", color = if (handsFree) Accent else TextSecondary)
            if (status.isNotBlank()) Text(status, color = Accent)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = taskMode == TaskMode.SMART, onClick = { saveMode(TaskMode.SMART) }, label = { Text("Smart") })
                FilterChip(selected = taskMode == TaskMode.FAST, onClick = { saveMode(TaskMode.FAST) }, label = { Text("Fast") })
                FilterChip(selected = taskMode == TaskMode.BUILD, onClick = { saveMode(TaskMode.BUILD) }, label = { Text("Build") })
            }
            Spacer(Modifier.height(16.dp))
            Button(onClick = { chat.clear(); saveChat(); tab = 1 }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = BgPrimary)) { Text("Open Chat") }
        }
    }

    @Composable private fun ChatScreen() {
        var input by remember { mutableStateOf("") }
        val listState = rememberLazyListState()
        LaunchedEffect(chat.size) { if (chat.isNotEmpty()) listState.animateScrollToItem(chat.lastIndex) }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(BgSecondary).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("MHAJ", color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(taskMode.name, color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                IconButton(onClick = { if (handsFree) { handsFree = false; ear?.cancel(); status = "" } else { handsFree = true; listen() } }) {
                    Icon(if (handsFree) Icons.Default.Mic else Icons.Default.MicOff, null, tint = if (handsFree) Accent else TextSecondary)
                }
            }
            LazyColumn(state = listState, modifier = Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(count = chat.size) { i ->
                    val msg = chat[i]
                    Box(Modifier.fillMaxWidth(), contentAlignment = if (msg.mine) Alignment.CenterEnd else Alignment.CenterStart) {
                        Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(16.dp)).background(if (msg.mine) Accent2.copy(0.25f) else CardBg).padding(12.dp)) {
                            if (!msg.mine && msg.by.isNotBlank()) Text(msg.by, color = Accent, style = MaterialTheme.typography.labelSmall)
                            SelectionContainer { Text(msg.text.ifBlank { if (busy && i == chat.lastIndex) "\u2026" else "" }, color = TextPrimary, style = TextStyle(textDirection = TextDirection.Content, fontSize = 15.sp)) }
                            if (!msg.mine && msg.text.isNotBlank()) {
                                Row {
                                    val uid = "msg_$i"
                                    IconButton(onClick = { if (speakingId == uid) stopSpeaking() else say(msg.text, uid) }, modifier = Modifier.size(32.dp)) {
                                        Icon(if (speakingId == uid) Icons.Default.StopCircle else Icons.Default.VolumeUp, null, tint = if (speakingId == uid) Accent else TextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("MHAJ", msg.text)) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.ContentCopy, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().background(BgSecondary).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), placeholder = { Text("Message\u2026", color = TextSecondary) }, shape = RoundedCornerShape(24.dp), maxLines = 4, textStyle = TextStyle(textDirection = TextDirection.Content, color = TextPrimary), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, unfocusedBorderColor = Elevated, cursorColor = Accent))
                IconButton(onClick = { val t = input.trim(); if (t.isNotEmpty()) { input = ""; send(t, false) } }, enabled = !busy && input.isNotBlank()) {
                    Icon(Icons.Default.Send, null, tint = if (busy || input.isBlank()) TextSecondary else Accent)
                }
            }
        }
    }

    @Composable private fun SettingsScreen() {
        var selected by remember { mutableStateOf(AI.providers.first()) }
        var keyInput by remember { mutableStateOf("") }
        var testStatus by remember { mutableStateOf("") }
        var memoryText by remember { mutableStateOf(AI.memory) }
        LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("Settings", color = Accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall) }
            item {
                Text("Mode", color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = taskMode == TaskMode.SMART, onClick = { saveMode(TaskMode.SMART) }, label = { Text("Smart") })
                    FilterChip(selected = taskMode == TaskMode.FAST, onClick = { saveMode(TaskMode.FAST) }, label = { Text("Fast") })
                    FilterChip(selected = taskMode == TaskMode.BUILD, onClick = { saveMode(TaskMode.BUILD) }, label = { Text("Build") })
                }
            }
            item {
                Text("Providers", color = TextSecondary)
                AI.providers.forEach { p ->
                    val has = box.get(p.keyName).isNotBlank()
                    Row(Modifier.fillMaxWidth().clickable { selected = p; keyInput = ""; testStatus = "" }.padding(vertical = 4.dp)) {
                        Text(p.id, color = if (selected == p) Accent else TextPrimary, modifier = Modifier.weight(1f))
                        Text(if (has) "ON" else "OFF", color = if (has) Color(0xFF34D399) else TextSecondary, style = MaterialTheme.typography.labelSmall)
                    }
                }
                OutlinedTextField(value = keyInput, onValueChange = { keyInput = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("API key", color = TextSecondary) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, unfocusedBorderColor = Elevated, cursorColor = Accent, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { box.set(selected.keyName, keyInput.trim()); cache.remove(selected.id); testStatus = "Saved"; keyInput = "" }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = BgPrimary)) { Text("Save") }
                    OutlinedButton(onClick = { box.set(selected.keyName, ""); cache.remove(selected.id); testStatus = "Removed" }) { Text("Remove") }
                    OutlinedButton(onClick = {
                        thread {
                            try {
                                val key = box.get(selected.keyName).ifBlank { keyInput.trim() }
                                require(key.isNotBlank())
                                val list = if (selected.id == "Gemini") Gemini.models(key) else AI.models(selected, box.base(selected), key)
                                cache[selected.id] = list
                                runOnUiThread { testStatus = "OK \u00B7 ${list.size}" }
                            } catch (e: Exception) { runOnUiThread { testStatus = "Fail: ${e.message}" } }
                        }
                    }) { Text("Test") }
                }
                if (testStatus.isNotBlank()) Text(testStatus, color = Accent)
            }
            item { Text("Voice: Google TTS engine, young medium pitch. Phone Settings \u2192 Accessibility \u2192 Text-to-speech \u2192 Google + Urdu voice data install karein.", color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
            item {
                OutlinedTextField(value = memoryText, onValueChange = { memoryText = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp), placeholder = { Text("Memory\u2026", color = TextSecondary) }, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, unfocusedBorderColor = Elevated, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary, cursorColor = Accent))
                Button(onClick = { remember(memoryText.trim()) }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = BgPrimary)) { Text("Save Memory") }
            }
        }
    }
}
