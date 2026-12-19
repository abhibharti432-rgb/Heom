package com.heom.assistant

import android.Manifest
import android.content.ContentValues
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class Msg(val fromUser: Boolean, val text: String, val imageBase64: String? = null, val mimeType: String? = null, val timestamp: Long = System.currentTimeMillis())

class MainActivity : ComponentActivity() {
    private lateinit var voice: Voice
    private lateinit var actions: Actions

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cleanupRequest = PeriodicWorkRequestBuilder<ChatCleanupWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "OM_PRO_CHAT_CLEANUP",
            ExistingPeriodicWorkPolicy.KEEP,
            cleanupRequest
        )

        voice = Voice(this)
        actions = Actions(this)

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFFFF9933),
                    onPrimary = Color.Black,
                    background = Color(0xFFFFFBF4),
                    onBackground = Color.Black,
                    surface = Color.White,
                    onSurface = Color.Black
                )
            ) {
                Home()
            }
        }
    }

    override fun onDestroy() {
        voice.shutdown()
        super.onDestroy()
    }

    private fun saveGeneratedImage(base64: String, mimeType: String): Uri? {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        val extension = if (mimeType == "image/jpeg") "jpg" else "png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "OM_Pro_${System.currentTimeMillis()}.$extension")
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/OM Pro")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val uri = contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ) ?: return null

        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            ?: return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val done = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            contentResolver.update(uri, done, null, null)
        }
        return uri
    }

    private fun shareGeneratedImage(base64: String, mimeType: String) {
        try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val directory = File(cacheDir, "shared_images")
            if (!directory.exists()) directory.mkdirs()

            val extension = if (mimeType == "image/jpeg") "jpg" else "png"
            val file = File(directory, "OM_Pro_share_${System.currentTimeMillis()}.$extension")
            file.writeBytes(bytes)

            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "OM Pro image share"))
        } catch (e: Exception) {
            Toast.makeText(this, "Image share nahi ho paayi", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveChatHistory(messages: List<Msg>) {
        try {
            val array = JSONArray()
            messages.forEach { message ->
                val item = JSONObject()
                item.put("fromUser", message.fromUser)
                item.put("text", message.text)
                item.put("imageBase64", message.imageBase64 ?: JSONObject.NULL)
                item.put("mimeType", message.mimeType ?: JSONObject.NULL)
                item.put("timestamp", message.timestamp)
                array.put(item)
            }
            File(filesDir, "om_pro_chat_history.json").writeText(array.toString())
        } catch (_: Exception) {
            // A storage failure must not stop the assistant.
        }
    }

    private fun loadChatHistory(): List<Msg> {
        val now = System.currentTimeMillis()
        val cutoff = now - 24L * 60L * 60L * 1000L
        val file = File(filesDir, "om_pro_chat_history.json")

        return try {
            if (!file.exists()) return listOf(
                Msg(false, "Namaste! Main OM Pro hoon. Aap bolkar ya likhkar baat kar sakte hain.")
            )

            val array = JSONArray(file.readText())
            val messages = mutableListOf<Msg>()

            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val timestamp = item.optLong("timestamp", 0L)
                if (timestamp in (cutoff + 1)..now) {
                    messages.add(
                        Msg(
                            item.optBoolean("fromUser"),
                            item.optString("text", ""),
                            item.opt("imageBase64") as? String,
                            item.opt("mimeType") as? String,
                            timestamp
                        )
                    )
                }
            }

            if (messages.isEmpty()) {
                listOf(Msg(false, "Namaste! Main OM Pro hoon. Aap bolkar ya likhkar baat kar sakte hain."))
            } else messages
        } catch (_: Exception) {
            listOf(Msg(false, "Namaste! Main OM Pro hoon. Aap bolkar ya likhkar baat kar sakte hain."))
        }
    }

    private fun cleanExpiredSharedImages() {
        try {
            val directory = File(cacheDir, "shared_images")
            val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() <= cutoff) file.delete()
            }
        } catch (_: Exception) {
            // Cache cleanup is best-effort.
        }
    }

    private fun title() = listOf("Bhai", "Boss").random()

    private fun handle(text: String): String {
        val b = title()

        return when (val c = CommandParser.parse(text)) {
            Cmd.Where -> "$b, main yahin hoon. Batao kya kaam hai?"
            Cmd.TorchOn -> if (actions.torch(true)) "OK $b!" else "$b, torch nahi mili."
            Cmd.TorchOff -> if (actions.torch(false)) "Ji $b!" else "$b, torch band nahi ho paayi."
            Cmd.Camera -> if (actions.camera()) "OK $b, camera khol raha hoon." else "$b, camera nahi khul paaya."
            Cmd.Gallery -> if (actions.gallery()) "OK $b, gallery khul gayi." else "$b, gallery nahi mili."
            Cmd.YouTube -> if (actions.youtube()) "OK $b, YouTube khol raha hoon." else "$b, YouTube nahi khula."
            is Cmd.YouTubeMusic -> if (actions.youtubeSearch(c.query)) "OK $b, YouTube par ${c.query} search kar raha hoon." else "$b, YouTube search nahi khul paayi."
            Cmd.WhatsApp -> if (actions.whatsapp()) "OK $b, WhatsApp khol raha hoon." else "$b, WhatsApp install nahi hai."
            Cmd.Settings -> if (actions.settings()) "OK $b, settings khol di." else "$b, settings nahi khuli."
            Cmd.Contacts -> if (actions.contacts()) "OK $b, contacts khol raha hoon." else "$b, contacts nahi khule."
            Cmd.VolUp -> {
                actions.volume(true)
                "Ji $b, awaaz badha di."
            }
            Cmd.VolDown -> {
                actions.volume(false)
                "Ji $b, awaaz kam kar di."
            }
            is Cmd.CallContact -> "$b, contact confirmation zaroori hai."
            Cmd.Time -> "$b, abhi ${actions.timeText()} ho rahe hain."
            Cmd.Date -> "$b, aaj ${actions.dateText()} hai."
            is Cmd.Alarm -> if (actions.setAlarm(c.h, c.m)) "OK $b, alarm set kar raha hoon." else "$b, alarm set nahi ho paaya."
            is Cmd.OpenApp -> if (actions.openAppByName(c.name)) "OK $b, ${c.name} khol raha hoon." else "$b, ${c.name} naam ki app nahi mili."
            is Cmd.Unknown -> "Is command ko AI se samajhne ki koshish kar raha hoon."
        }
    }

    private fun isImageGenerationRequest(text: String): Boolean {
        val s = text.lowercase()

        val hasImage = listOf(
            "image", "picture", "photo", "tasveer", "तस्वीर",
            "फोटो", "चित्र", "sketch", "illustration",
            "wallpaper", "logo", "artwork", "drawing"
        ).any { s.contains(it) }

        val hasCreate = listOf(
            "banao", "bana do", "bana de", "बनाओ", "बना दो",
            "generate", "create", "make me"
        ).any { s.contains(it) }

        val hasDrawAction = Regex(
            "\\b(draw|paint|sketch|illustrate)\\s+"
        ).containsMatchIn(s)

        return (hasImage && hasCreate) || hasDrawAction
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Home() {
        val history = remember {
            mutableStateListOf<Msg>().apply {
                addAll(loadChatHistory())
            }
        }

        val aiContext = remember { AIContext() }
        val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
        val personalMemory = remember { PersonalMemory(appContext) }
        val aiEngine = remember {
            AIEngine(aiContext, GeminiBackendProvider(), personalMemory)
        }
        val imageProvider = remember { ImageGenerationProvider() }

        var listening by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf("OM Pro taiyar hai") }
        var selectedLanguage by remember { mutableStateOf("hi-IN") }
        var showSettings by remember { mutableStateOf(false) }
        var showMemoryManager by remember { mutableStateOf(false) }
        var memoryItems by remember { mutableStateOf(personalMemory.getAll()) }
        var memoryKey by remember { mutableStateOf("") }
        var memoryValue by remember { mutableStateOf("") }
        var showClearMemoryConfirm by remember { mutableStateOf(false) }
        var messageText by remember { mutableStateOf("") }
        var processing by remember { mutableStateOf(false) }
        var speakerEnabled by remember { mutableStateOf(true) }
        var wakeModeEnabled by remember { mutableStateOf(true) }
        var wakeReplyPending by remember { mutableStateOf(false) }
        var wakePermissionGranted by remember {
            mutableStateOf(
                ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            )
        }
        var notificationPermissionGranted by remember {
            mutableStateOf(
                Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
            )
        }
        var pendingCall by remember { mutableStateOf<ContactNumber?>(null) }
        var pendingCallChoices by remember { mutableStateOf<List<ContactNumber>>(emptyList()) }
        val contactPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            status = if (granted) "Contacts permission mil gayi. Command dobara boliye." else "Contacts permission zaroori hai."
        }

        val listState = rememberLazyListState()

        fun speakReply(text: String) {
            if (speakerEnabled) {
                wakeReplyPending = true
                voice.speak(text) {
                    wakeReplyPending = false
                }
            } else {
                wakeReplyPending = false
            }
        }

        fun respond(t: String) {
            if (t.isBlank() || processing) return

            history.add(Msg(true, t))
            processing = true

            if (pendingCallChoices.isNotEmpty()) {
                val choice = t.trim().toIntOrNull()
                val selected = if (choice != null && choice in 1..pendingCallChoices.size) pendingCallChoices[choice - 1] else pendingCallChoices.firstOrNull { it.name.contains(t.trim(), true) || it.number.contains(t.trim()) }
                if (selected != null) {
                    pendingCall = selected
                    pendingCallChoices = emptyList()
                    val msg = "Kya main ab " + selected.name + " ko call laga doon? Haan ya nahi boliye."
                    history.add(Msg(false, msg)); if (speakerEnabled) speakReply(msg)
                } else {
                    val msg = "Kripya list mein se 1, 2 ya contact ka naam boliye."
                    history.add(Msg(false, msg)); if (speakerEnabled) speakReply(msg)
                }
                processing = false
                return
            }

            val currentCall = pendingCall
            if (currentCall != null) {
                val answer = t.trim().lowercase()
                val yes = answer in listOf("haan", "ha", "han", "yes", "yeah", "ji", "हां", "हाँ", "जी")
                val no = answer in listOf("nahi", "nahin", "na", "no", "nope", "नहीं", "नही", "ना")
                val msg = when {
                    yes -> { pendingCall = null; if (actions.openDialer(currentCall.number)) "Ji, " + currentCall.name + " ka number dialer mein khol diya hai." else "Dialer nahi khul paaya." }
                    no -> { pendingCall = null; "Theek hai, call cancel kar di." }
                    else -> "Kripya haan ya nahi boliye. Kya main " + currentCall.name + " ko call laga doon?"
                }
                history.add(Msg(false, msg)); if (speakerEnabled) speakReply(msg)
                processing = false
                return
            }

            val parsedCommand = CommandParser.parse(t)
            if (parsedCommand is Cmd.CallContact) {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    contactPermission.launch(Manifest.permission.READ_CONTACTS)
                    val msg = "Contact search ke liye permission chahiye. Permission dene ke baad command dobara boliye."
                    history.add(Msg(false, msg)); if (speakerEnabled) speakReply(msg)
                    processing = false
                    return
                }
                val matches = actions.findContactNumbers(parsedCommand.name)
                val msg = when {
                    matches.isEmpty() -> "Maaf kijiye, " + parsedCommand.name + " naam ka contact nahi mila."
                    matches.size == 1 -> { pendingCall = matches.first(); "Kya main ab " + matches.first().name + " ko call laga doon? Haan ya nahi boliye." }
                    else -> { pendingCallChoices = matches; "Ek se zyada number mile hain:\n" + matches.mapIndexed { i, c -> (i + 1).toString() + ". " + c.name + " - " + c.label + " - " + c.number }.joinToString("\n") + "\nNumber chuniye." }
                }
                history.add(Msg(false, msg)); if (speakerEnabled) speakReply(msg)
                processing = false
                return
            }

            if (isImageGenerationRequest(t)) {
                status = "Image ban rahi hai..."
                lifecycleScope.launch {
                    try {
                        val generated = imageProvider.generate(t)
                        history.add(
                            Msg(
                                false,
                                generated.text,
                                generated.imageBase64,
                                generated.mimeType
                            )
                        )
                        if (speakerEnabled) speakReply(generated.text)
                        status = "OM Pro taiyar hai"
                    } catch (e: Exception) {
                        history.add(
                            Msg(false, "Image nahi ban paayi. Backend aur image API check karein.")
                        )
                        status = "Image generation error"
                    } finally {
                        processing = false
                    }
                }
            } else {
                when (CommandParser.parse(t)) {
                    is Cmd.Unknown -> {
                        status = "AI soch raha hai..."
                        lifecycleScope.launch {
                            try {
                                val response = aiEngine.ask(t)
                                history.add(Msg(false, response.text))
                                if (speakerEnabled) speakReply(response.text)
                                status = "OM Pro taiyar hai"
                            } catch (e: Exception) {
                                history.add(
                                    Msg(false, "Maaf kijiye, AI se connection nahi ho paaya. Internet aur Backend check karein.")
                                )
                                status = "Connection error"
                            } finally {
                                processing = false
                            }
                        }
                    }
                    else -> {
                        val r = handle(t)
                        history.add(Msg(false, r))
                        if (speakerEnabled) speakReply(r)
                        status = "OM Pro taiyar hai"
                        processing = false
                    }
                }
            }
        }

        fun sendTypedMessage() {
            val text = messageText.trim()

            if (text.isNotEmpty() && !processing) {
                messageText = ""
                respond(text)
            }
        }

        fun begin() {
            if (processing) return

            voice.lang = if (selectedLanguage == "en-IN") "en-IN" else "hi-IN"
            status = "Sun raha hoon..."

            voice.listen(
                resultCallback = { respond(it) },
                errorCallback = { status = it },
                onState = { listening = it }
            )
        }

        val perm = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { ok ->
            if (ok) {
                wakePermissionGranted = true
                status = "OM ko bulaiye..."
            } else {
                wakePermissionGranted = false
                status = "Microphone permission chahiye"
            }
        }

        val notificationPerm = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            notificationPermissionGranted = granted
            if (!granted) {
                wakeModeEnabled = false
                status = "Wake Mode ke liye notification permission zaroori hai. Settings mein allow karein."
            }
        }

        fun onMic() {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                stopService(
                    Intent(this@MainActivity, WakeWordService::class.java)
                )
                begin()
            } else {
                perm.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        LaunchedEffect(
            processing,
            wakeReplyPending,
            wakeModeEnabled,
            wakePermissionGranted,
            notificationPermissionGranted,
            listening
        ) {
            val serviceIntent = Intent(
                this@MainActivity,
                WakeWordService::class.java
            ).setAction(WakeWordService.ACTION_START)

            if (!wakeModeEnabled || processing || wakeReplyPending || listening) {
                stopService(serviceIntent)
                return@LaunchedEffect
            }

            if (!wakePermissionGranted) {
                perm.launch(Manifest.permission.RECORD_AUDIO)
                return@LaunchedEffect
            }

            if (
                Build.VERSION.SDK_INT >= 33 &&
                !notificationPermissionGranted
            ) {
                notificationPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                return@LaunchedEffect
            }

            status = "OM ko bulaiye..."
            try {
                ContextCompat.startForegroundService(
                    this@MainActivity,
                    serviceIntent
                )
            } catch (e: Exception) {
                status = "Wake Service start nahi ho paayi: ${e.message}"
            }
        }

        LaunchedEffect(history.toList()) {
            if (history.isNotEmpty()) {
                listState.animateScrollToItem(history.lastIndex)
            }
            saveChatHistory(history.toList())
        }

        LaunchedEffect(Unit) {
            cleanExpiredSharedImages()
            while (true) {
                delay(60_000L)
                val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
                val validMessages = history.filter {
                    it.timestamp > cutoff && it.timestamp <= System.currentTimeMillis()
                }

                if (validMessages.size != history.size) {
                    history.clear()
                    history.addAll(validMessages)
                    if (history.isEmpty()) {
                        history.add(
                            Msg(false, "Namaste! Main OM Pro hoon. Aap bolkar ya likhkar baat kar sakte hain.")
                        )
                    }
                    saveChatHistory(history.toList())
                }

                cleanExpiredSharedImages()
            }
        }

        val pulse by rememberInfiniteTransition(label = "p").animateFloat(
            1f,
            1.35f,
            infiniteRepeatable(
                tween(900),
                RepeatMode.Reverse
            ),
            label = "s"
        )

        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFFFFFBF4))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            // Header
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ॐ OM Pro",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFFF9933),
                    modifier = Modifier.weight(1f)
                )

                TextButton(
                    onClick = {
                        showMemoryManager = !showMemoryManager
                        memoryItems = personalMemory.getAll()
                    }
                ) {
                    Text("यादें")
                }

                TextButton(
                    onClick = { showSettings = !showSettings }
                ) {
                    Text(if (showSettings) "समापन" else "विन्यास")
                }
            }

            // Settings
            if (showSettings) {
                Card(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("भाषा")

                        Row {
                            listOf(
                                "hi-IN" to "हिन्दी",
                                "en-IN" to "English"
                            ).forEach { (c, n) ->
                                FilterChip(
                                    selected = selectedLanguage == c,
                                    onClick = { selectedLanguage = c },
                                    label = { Text(n) },
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                            }
                        }

                        Text(
                            "Voice",
                            Modifier.padding(top = 8.dp)
                        )

                        val vs = remember { voice.voices().take(6) }

                        vs.forEach { v ->
                            Text(
                                v.name,
                                Modifier
                                    .clickable { voice.setVoice(v.name) }
                                    .padding(vertical = 4.dp),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            if (showMemoryManager) {
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp)
                ) {
                    Column(
                        Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("मेरी स्थायी यादें", fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = memoryKey,
                            onValueChange = { if (it.length <= 100) memoryKey = it },
                            label = { Text("नाम (जैसे: पसंदीदा भाषा)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = memoryValue,
                            onValueChange = { if (it.length <= 1000) memoryValue = it },
                            label = { Text("जानकारी") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (personalMemory.save(memoryKey, memoryValue)) {
                                    memoryItems = personalMemory.getAll()
                                    memoryKey = ""
                                    memoryValue = ""
                                    Toast.makeText(this@MainActivity, "याद सुरक्षित हो गई", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(this@MainActivity, "जानकारी जाँचें या memory limit देखें", Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = memoryKey.isNotBlank() && memoryValue.isNotBlank()
                        ) {
                            Text("Save Memory")
                        }
                        Text("सुरक्षित जानकारी (${memoryItems.size}/100)")
                        memoryItems.forEach { item ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.key, fontWeight = FontWeight.SemiBold)
                                    Text(item.value, fontSize = 13.sp, color = Color.DarkGray)
                                }
                                TextButton(onClick = {
                                    if (personalMemory.delete(item.key)) {
                                        memoryItems = personalMemory.getAll()
                                    }
                                }) {
                                    Text("Delete", color = Color(0xFFB00020))
                                }
                            }
                            Divider()
                        }
                        if (memoryItems.isNotEmpty()) {
                            TextButton(onClick = { showClearMemoryConfirm = true }) {
                                Text("Clear All Memories", color = Color(0xFFB00020))
                            }
                        }
                    }
                }
                if (showClearMemoryConfirm) {
                    AlertDialog(
                        onDismissRequest = { showClearMemoryConfirm = false },
                        title = { Text("सभी यादें हटाएँ?") },
                        text = { Text("यह सभी स्थायी memories हटा देगा। यह कार्रवाई वापस नहीं होगी।") },
                        confirmButton = {
                            TextButton(onClick = {
                                if (personalMemory.clear()) memoryItems = emptyList()
                                showClearMemoryConfirm = false
                            }) {
                                Text("हाँ, हटाएँ", color = Color(0xFFB00020))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showClearMemoryConfirm = false }) {
                                Text("रद्द करें")
                            }
                        }
                    )
                }
            }

            // Chat messages
            LazyColumn(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(history) { m ->
                    val encodedImage = m.imageBase64
                    val imageMimeType = m.mimeType ?: "image/png"
                    val bitmap = remember(encodedImage) {
                        encodedImage?.let { encoded ->
                            val bytes = Base64.decode(encoded, Base64.DEFAULT)
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start
                    ) {
                        Column(
                            Modifier
                                .widthIn(max = 300.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (m.fromUser) Color(0xFFFFE2B8) else Color.White)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(m.text, color = Color.Black)
                            TextButton(onClick = {
                                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("OM Pro", m.text))
                                Toast.makeText(this@MainActivity, "Text copy ho gaya", Toast.LENGTH_SHORT).show()
                            }) {
                                Text("Copy", color = Color(0xFF9A5B00))
                            }

                            if (bitmap != null && encodedImage != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = "OM Pro generated image",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 320.dp)
                                        .clip(RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Fit
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TextButton(onClick = {
                                        try {
                                            val uri = saveGeneratedImage(encodedImage, imageMimeType)
                                            val message = if (uri != null) "Gallery mein save ho gayi" else "Save nahi ho paayi"
                                            Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
                                        } catch (e: Exception) {
                                            Toast.makeText(this@MainActivity, "Save nahi ho paayi", Toast.LENGTH_SHORT).show()
                                        }
                                    }) {
                                        Text("Save", color = Color(0xFF9A5B00))
                                    }
                                    TextButton(onClick = {
                                        shareGeneratedImage(encodedImage, imageMimeType)
                                    }) {
                                        Text("Share", color = Color(0xFF9A5B00))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    speakerEnabled = !speakerEnabled
                    if (!speakerEnabled) voice.stopSpeaking()
                }) {
                    Text(if (speakerEnabled) "Speaker: ON" else "Speaker: OFF")
                }
                TextButton(onClick = { voice.stopSpeaking() }) {
                    Text("Stop Speaking")
                }
            }

            Text(
                status,
                color = Color.DarkGray,
                modifier = Modifier.padding(8.dp)
            )

            // Text message input
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = messageText,
                    onValueChange = { messageText = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text("Yahan message likhein...")
                    },
                    enabled = !processing,
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Send
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = { sendTypedMessage() }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.Black,
                        unfocusedTextColor = Color.Black,
                        focusedBorderColor = Color(0xFFFF9933),
                        unfocusedBorderColor = Color.Gray,
                        focusedPlaceholderColor = Color.DarkGray,
                        unfocusedPlaceholderColor = Color.DarkGray,
                        cursorColor = Color(0xFFFF9933)
                    )
                )

                Spacer(Modifier.width(8.dp))

                FloatingActionButton(
                    onClick = { sendTypedMessage() },
                    shape = CircleShape,
                    containerColor = Color(0xFFFF9933),
                    modifier = Modifier.size(52.dp),
                    contentColor = Color.Black
                ) {
                    Icon(
                        Icons.Filled.Send,
                        contentDescription = "Send message"
                    )
                }
            }

            // Voice microphone
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(130.dp)
            ) {
                if (listening) {
                    Box(
                        Modifier
                            .size(100.dp)
                            .scale(pulse)
                            .clip(CircleShape)
                            .background(Color(0x55FF9933))
                    )
                }

                FloatingActionButton(
                    onClick = { onMic() },
                    shape = CircleShape,
                    containerColor = Color(0xFFFF9933),
                    modifier = Modifier.size(82.dp)
                ) {
                    Icon(
                        Icons.Filled.Mic,
                        "Mic",
                        Modifier.size(40.dp),
                        tint = Color.Black
                    )
                }
            }

            Button(
                onClick = {
                    wakeModeEnabled = false
                    stopService(
                        Intent(this@MainActivity, WakeWordService::class.java)
                    )
                    voice.stop()
                    listening = false
                    wakeReplyPending = false
                    status = "Assistant stopped"
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFB00020)
                )
            ) {
                Icon(Icons.Filled.Stop, null)
                Spacer(Modifier.width(6.dp))
                Text("Stop Listening")
            }
        }
    }
}
