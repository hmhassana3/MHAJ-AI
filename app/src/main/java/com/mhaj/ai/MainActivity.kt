package com.mhaj.ai

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.concurrent.thread

data class Msg(
    val mine: Boolean,
    val text: String,
    val by: String = "",
    val fromVoice: Boolean = false
)

class MainActivity : ComponentActivity() {

    private lateinit var tts: TextToSpeech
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
    private var lastInputWasVoice = false

    private val BgPrimary = Color(0xFF080D18)
    private val BgSecondary = Color(0xFF101827)
    private val CardBg = Color(0xFF142137)
    private val Elevated = Color(0xFF18243A)
    private val Accent = Color(0xFF00D9FF)
    private val Accent2 = Color(0xFF397BFF)
    private val TextPrimary = Color(0xFFF4F7FB)
    private val TextSecondary = Color(0xFF94A3B8)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        box = KeyStoreBox(this)
        AI.memory = box.prefs.getString("memory", "") ?: ""
        taskMode = runCatching {
            TaskMode.valueOf(box.prefs.getString("task_mode", "SMART")!!)
        }.getOrDefault(TaskMode.SMART)

        runCatching {
            val old = org.json.JSONArray(box.prefs.getString("chat", "[]"))
            chat.clear()
            for (i in 0 until old.length()) {
                val o = old.getJSONObject(i)
                chat.add(Msg(o.getBoolean("m"), o.getString("t"), o.optString("by", "")))
            }
        }

        tts = TextToSpeech(this) { }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                runOnUiThread { speakingId = id }
            }
            override fun onDone(id: String?) {
                runOnUiThread {
                    if (speakingId == id) speakingId = null
                    if (handsFree) listen()
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                runOnUiThread { if (speakingId == id) speakingId = null }
            }
        })

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    secondary = Accent2,
                    background = BgPrimary,
                    surface = BgSecondary,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary,
                    onPrimary = BgPrimary
                )
            ) {
                Surface(Modifier.fillMaxSize(), color = BgPrimary) {
                    App()
                }
            }
        }
    }

    override fun onStop() {
        handsFree = false
        ear?.cancel()
        status = ""
        super.onStop()
    }

    override fun onDestroy() {
        ear?.destroy()
        tts.shutdown()
        super.onDestroy()
    }

    private fun saveChat() {
        val out = org.json.JSONArray()
        chat.takeLast(80).forEach {
            out.put(
                org.json.JSONObject()
                    .put("m", it.mine)
                    .put("t", it.text)
                    .put("by", it.by)
            )
        }
        box.prefs.edit().putString("chat", out.toString()).apply()
    }

    private fun remember(value: String) {
        AI.memory = value
        box.prefs.edit().putString("memory", value).apply()
    }

    private fun saveMode(m: TaskMode) {
        taskMode = m
        box.prefs.edit().putString("task_mode", m.name).apply()
    }

    private fun say(text: String, utteranceId: String = "reply") {
        val clean = text
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("`[^`]+`"), " ")
            .trim()
        if (clean.isBlank()) return
        tts.language = if (clean.any { it in '\u0600'..'\u06FF' }) Locale("ur", "PK") else Locale.US
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun stopSpeaking() {
        tts.stop()
        speakingId = null
    }

    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            handsFree = false
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            status = "Mic permission dein, phir dobara try karein"
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status = "Speech recognition available nahi"
            return
        }
        tts.stop()
        speakingId = null
        ear?.destroy()
        ear = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(r: Bundle?) {
                    status = ""
                    heard(r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: "")
                }
                override fun onError(error: Int) {
                    val quiet = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    status = if (quiet) "" else "Mic error $error"
                    if (handsFree && quiet) {
                        window.decorView.postDelayed({ if (handsFree) listen() }, 400)
                    } else {
                        handsFree = false
                    }
                }
                override fun onReadyForSpeech(p: Bundle?) { status = "\uD83C\uDF99 Sun raha hoon\u2026" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(p: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ur-PK")
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            )
        }
    }

    private fun heard(text: String) {
        if (text.isBlank()) {
            if (handsFree) listen()
            return
        }
        lastInputWasVoice = true
        if (!handsFree) {
            send(text, fromVoice = true)
            return
        }
        val clean = text.replace('\u06BE', '\u06C1').replace('\u0647', '\u06C1')
        val wake = "\u0645\u06C1\u0627\u062C"
        if (wake in clean || "mhaj" in clean.lowercase() || "\u0645\u06BE\u0627\u062C" in clean) {
            val command = clean
                .substringAfter(wake, "")
                .ifBlank { clean.substringAfter("\u0645\u06BE\u0627\u062C", "") }
                .ifBlank { clean.substringAfter("mhaj", "") }
                .trim()
            if (command.isEmpty()) {
                awake = true
                say("\u062C\u06CC\u060C \u0645\u06CC\u06BA \u062D\u0627\u0636\u0631 \u06C1\u0648\u06BA\u06D4")
            } else {
                send(command, fromVoice = true)
            }
        } else if (awake) {
            awake = false
            send(text, fromVoice = true)
        } else {
            if (handsFree) listen()
        }
    }

    private fun send(text: String, fromVoice: Boolean = false) {
        if (text.isBlank() || busy) return
        tab = 1
        lastInputWasVoice = fromVoice

        val mention = Regex("@(\\w+)").find(text)?.groupValues?.get(1)
        val wanted = when {
            mention.equals("chatgpt", true) -> "OpenAI"
            else -> mention
        }
        val prompt = text.replace(Regex("@\\w+\\s*"), "").trim()
        val history = chat.filter { it.text.isNotBlank() } + Msg(true, prompt)
        chat.add(Msg(true, text, fromVoice = fromVoice))

        val note = listOf("yaad rakho", "remember that", "\u06CC\u0627\u062F \u0631\u06A9\u06BE\u0648", "yaad rakh").firstOrNull {
            prompt.startsWith(it, ignoreCase = true)
        }
        if (note != null) {
            remember((AI.memory + "\n" + prompt.substring(note.length).trim()).trim())
            val reply = "Yaad rakh liya."
            chat.add(Msg(false, reply))
            saveChat()
            if (fromVoice) say(reply)
            return
        }

        val lower = prompt.lowercase()
        val mediaWords = listOf(
            "image", "photo", "picture", "tasveer", "\u062A\u0635\u0648\u06CC\u0631", "\u0641\u0648\u0679\u0648",
            "video", "\u0648\u06CC\u0688\u06CC\u0648", "audio", "\u0622\u0688\u06CC\u0648", "song", "music generate",
            "draw me", "generate image", "make a picture"
        )
        if (mediaWords.any { lower.contains(it) } &&
            listOf("bana", "make", "generate", "create", "draw", "\u0628\u0646\u0627").any { lower.contains(it) }
        ) {
            val reply = "Is version mein image, video aur audio generation nahi hai. Coding, phone control aur normal chat available hain."
            chat.add(Msg(false, reply))
            saveChat()
            if (fromVoice) say(reply)
            return
        }

        val order = AI.route(prompt, taskMode)
            .filter { box.get(it.keyName).isNotBlank() && (wanted == null || it.id.equals(wanted, true)) }

        if (order.isEmpty()) {
            val reply = if (wanted == null)
                "Settings mein kam az kam ek API key save karein."
            else
                "@$wanted ki key save nahi hai."
            chat.add(Msg(false, reply))
            saveChat()
            if (fromVoice) say(reply)
            return
        }

        chat.add(Msg(false, "", by = ""))
        val at = chat.lastIndex
        busy = true

        fun edit(f: (Msg) -> Msg) = runOnUiThread { chat[at] = f(chat[at]) }
        fun add(t: String) = edit { it.copy(text = it.text + t) }

        thread {
            var done = false
            var failure = "Is kaam ke liye koi munasib model nahi mila."

            for (p in order) {
                if (done) break
                try {
                    val key = box.get(p.keyName)
                    val base = box.base(p)
                    val all = cache.getOrPut(p.id) {
                        if (p.id == "Gemini") Gemini.models(key) else AI.models(p, base, key)
                    }
                    val list = AI.candidates(p.id, all, taskMode)

                    for (model in list) {
                        try {
                            edit { it.copy(by = "${p.id} \u00B7 $model") }
                            if (p.id == "Gemini") {
                                var got = false
                                Gemini.stream(key, model, history, taskMode, { t ->
                                    got = true
                                    add(t)
                                }) { toolName, args ->
                                    got = true
                                    val result = Phone.run(this@MainActivity, toolName, args)
                                    add("\n\u2699\uFE0F $toolName \u2192 $result\n")
                                }
                                if (got) {
                                    done = true
                                    break
                                }
                            } else {
                                val reply = AI.ask(p, base, key, model, history, taskMode)
                                edit { it.copy(text = reply) }
                                done = true
                                break
                            }
                        } catch (e: Exception) {
                            failure = e.message ?: failure
                        }
                    }
                } catch (e: Exception) {
                    failure = e.message ?: failure
                }
            }

            runOnUiThread {
                if (!done) edit { it.copy(text = failure) }
                busy = false
                saveChat()
                val finalText = chat[at].text
                if (fromVoice && finalText.isNotBlank()) {
                    say(finalText, "msg_$at")
                }
            }
        }
    }

    // UI continues in companion - see full source in repo artifacts
    // NOTE: This push includes core logic. Full Compose UI is in the complete local build.

    @Composable
    private fun App() {
        Column(Modifier.fillMaxSize()) {
            when (tab) {
                0 -> HomeScreen()
                1 -> ChatScreen()
                2 -> SettingsScreen()
            }
            BottomBar()
        }
    }

    @Composable
    private fun BottomBar() {
        NavigationBar(containerColor = BgSecondary) {
            NavigationBarItem(
                selected = tab == 0,
                onClick = { tab = 0 },
                icon = { Icon(Icons.Default.Home, null) },
                label = { Text("Home") },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Accent,
                    selectedTextColor = Accent,
                    indicatorColor = Elevated
                )
            )
            NavigationBarItem(
                selected = tab == 1,
                onClick = { tab = 1 },
                icon = { Icon(Icons.Default.Chat, null) },
                label = { Text("Chat") },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Accent,
                    selectedTextColor = Accent,
                    indicatorColor = Elevated
                )
            )
            NavigationBarItem(
                selected = tab == 2,
                onClick = { tab = 2 },
                icon = { Icon(Icons.Default.Settings, null) },
                label = { Text("Settings") },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Accent,
                    selectedTextColor = Accent,
                    indicatorColor = Elevated
                )
            )
        }
    }

    @Composable
    private fun HomeScreen() {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(32.dp))
            Text("MHAJ AI", style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, color = Accent))
            Text("\u0645\u06BE\u0627\u062C", style = MaterialTheme.typography.titleLarge.copy(color = TextSecondary))
            Text("Created by Muhammad Hassan", style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary))
            Spacer(Modifier.height(40.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(160.dp).clickable {
                    if (handsFree) { handsFree = false; ear?.cancel(); status = "" }
                    else { handsFree = true; listen() }
                }
            ) {
                Icon(
                    if (handsFree) Icons.Default.Mic else Icons.Default.MicNone,
                    contentDescription = "Voice",
                    tint = Accent,
                    modifier = Modifier.size(48.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                if (handsFree) "Voice mode ON \u2014 \"\u0645\u06BE\u0627\u062C\" kaho" else "Orb dabao \u00B7 Voice mode",
                color = TextSecondary
            )
            if (status.isNotBlank()) Text(status, color = Accent)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = taskMode == TaskMode.SMART, onClick = { saveMode(TaskMode.SMART) }, label = { Text("Smart") })
                FilterChip(selected = taskMode == TaskMode.FAST, onClick = { saveMode(TaskMode.FAST) }, label = { Text("Fast") })
                FilterChip(selected = taskMode == TaskMode.BUILD, onClick = { saveMode(TaskMode.BUILD) }, label = { Text("Build") })
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = { chat.clear(); saveChat(); tab = 1 }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = BgPrimary)) {
                Text("New Chat")
            }
        }
    }

    @Composable
    private fun ChatScreen() {
        var input by remember { mutableStateOf("") }
        val listState = rememberLazyListState()
        LaunchedEffect(chat.size) { if (chat.isNotEmpty()) listState.animateScrollToItem(chat.lastIndex) }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(BgSecondary).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("MHAJ", color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(taskMode.name, color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                IconButton(onClick = {
                    if (handsFree) { handsFree = false; ear?.cancel(); status = "" }
                    else { handsFree = true; listen() }
                }) {
                    Icon(if (handsFree) Icons.Default.Mic else Icons.Default.MicNone, null, tint = if (handsFree) Accent else TextSecondary)
                }
            }
            if (status.isNotBlank()) Text(status, color = Accent, modifier = Modifier.fillMaxWidth().background(Elevated).padding(8.dp), textAlign = TextAlign.Center)
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                items(chat.size) { i -> MessageBubble(chat[i], i) }
            }
            Row(Modifier.fillMaxWidth().background(BgSecondary).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), placeholder = { Text("Message\u2026", color = TextSecondary) }, shape = RoundedCornerShape(24.dp), maxLines = 4, textStyle = TextStyle(textDirection = TextDirection.Content))
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = { val t = input.trim(); if (t.isNotEmpty()) { input = ""; send(t, fromVoice = false) } }, enabled = !busy && input.isNotBlank()) {
                    Icon(Icons.Default.Send, null, tint = if (busy || input.isBlank()) TextSecondary else Accent)
                }
            }
        }
    }

    @Composable
    private fun MessageBubble(msg: Msg, index: Int) {
        val isMine = msg.mine
        val bubbleColor = if (isMine) Accent2.copy(alpha = 0.25f) else CardBg
        Box(Modifier.fillMaxWidth(), contentAlignment = if (isMine) Alignment.CenterEnd else Alignment.CenterStart) {
            Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(16.dp)).background(bubbleColor).padding(12.dp)) {
                if (!isMine && msg.by.isNotBlank()) Text(msg.by, color = Accent, style = MaterialTheme.typography.labelSmall)
                SelectionContainer {
                    Text(msg.text.ifBlank { if (busy && index == chat.lastIndex) "\u2026" else "" }, color = TextPrimary, style = TextStyle(textDirection = TextDirection.Content, fontSize = 15.sp))
                }
                if (!isMine && msg.text.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val uid = "msg_$index"
                        IconButton(onClick = { if (speakingId == uid) stopSpeaking() else say(msg.text, uid) }, modifier = Modifier.size(32.dp)) {
                            Icon(if (speakingId == uid) Icons.Default.Stop else Icons.Default.VolumeUp, null, tint = if (speakingId == uid) Accent else TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager; cm.setPrimaryClip(ClipData.newPlainText("MHAJ", msg.text)) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.ContentCopy, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg.text), "Share")) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Share, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SettingsScreen() {
        var selectedProvider by remember { mutableStateOf(AI.providers.first()) }
        var keyInput by remember { mutableStateOf("") }
        var testStatus by remember { mutableStateOf("") }
        var memoryText by remember { mutableStateOf(AI.memory) }
        LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item { Text("Settings", style = MaterialTheme.typography.headlineSmall.copy(color = Accent, fontWeight = FontWeight.Bold)) }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Task Mode", color = Accent, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = taskMode == TaskMode.SMART, onClick = { saveMode(TaskMode.SMART) }, label = { Text("Smart") })
                            FilterChip(selected = taskMode == TaskMode.FAST, onClick = { saveMode(TaskMode.FAST) }, label = { Text("Fast") })
                            FilterChip(selected = taskMode == TaskMode.BUILD, onClick = { saveMode(TaskMode.BUILD) }, label = { Text("Build") })
                        }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("AI Providers", color = Accent, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        AI.providers.forEach { p ->
                            val hasKey = box.get(p.keyName).isNotBlank()
                            Row(Modifier.fillMaxWidth().clickable { selectedProvider = p; keyInput = ""; testStatus = "" }.padding(vertical = 6.dp)) {
                                Text(p.id, color = if (selectedProvider == p) Accent else TextPrimary, modifier = Modifier.weight(1f))
                                Text(if (hasKey) "Connected" else "Not set", color = if (hasKey) Color(0xFF4ADE80) else TextSecondary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(value = keyInput, onValueChange = { keyInput = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("API key", color = TextSecondary) }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { box.set(selectedProvider.keyName, keyInput.trim()); cache.remove(selectedProvider.id); testStatus = "Saved"; keyInput = "" }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = BgPrimary)) { Text("Save") }
                            OutlinedButton(onClick = { box.set(selectedProvider.keyName, ""); cache.remove(selectedProvider.id); testStatus = "Removed" }) { Text("Remove") }
                            OutlinedButton(onClick = {
                                thread {
                                    try {
                                        val key = box.get(selectedProvider.keyName).ifBlank { keyInput.trim() }
                                        require(key.isNotBlank()) { "Key empty" }
                                        val list = if (selectedProvider.id == "Gemini") Gemini.models(key) else AI.models(selectedProvider, box.base(selectedProvider), key)
                                        cache[selectedProvider.id] = list
                                        runOnUiThread { testStatus = "OK \u00B7 ${list.size} models" }
                                    } catch (e: Exception) {
                                        runOnUiThread { testStatus = "Fail: ${e.message}" }
                                    }
                                }
                            }) { Text("Test") }
                        }
                        if (testStatus.isNotBlank()) Text(testStatus, color = Accent, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Personal Memory", color = Accent, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(value = memoryText, onValueChange = { memoryText = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp))
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { remember(memoryText.trim()) }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = BgPrimary)) { Text("Save Memory") }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardBg), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("About", color = Accent, fontWeight = FontWeight.SemiBold)
                        Text("MHAJ AI v0.5", color = TextPrimary)
                        Text("Created by Muhammad Hassan", color = TextSecondary)
                        Text("Speak \u2192 speaks back \u00B7 Type \u2192 types back \u00B7 Speaker on every reply \u00B7 Build mode for coding \u00B7 Phone control \u00B7 No image/video/audio gen", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
