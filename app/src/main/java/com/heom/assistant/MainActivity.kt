package com.heom.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

data class Msg(val fromUser: Boolean, val text: String)

class MainActivity : ComponentActivity() {
    private lateinit var voice: Voice
    private lateinit var actions: Actions

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        voice = Voice(this)
        actions = Actions(this)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFFF9933)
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
            Cmd.CallMummy -> if (actions.callMummy()) "OK $b, mummy ko call laga raha hoon." else "$b, contact nahi mila ya permission chahiye."
            Cmd.Time -> "$b, abhi ${actions.timeText()} ho rahe hain."
            Cmd.Date -> "$b, aaj ${actions.dateText()} hai."
            is Cmd.Alarm -> if (actions.setAlarm(c.h, c.m)) "OK $b, alarm set kar raha hoon." else "$b, alarm set nahi ho paaya."
            is Cmd.OpenApp -> if (actions.openAppByName(c.name)) "OK $b, ${c.name} khol raha hoon." else "$b, ${c.name} naam ki app nahi mili."
            is Cmd.Unknown -> "Is command ko AI se samajhne ki koshish kar raha hoon."
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Home() {
        val history = remember {
            mutableStateListOf(
                Msg(false, "Namaste! Main OM Pro hoon. Aap bolkar ya likhkar baat kar sakte hain.")
            )
        }

        val aiContext = remember { AIContext() }
        val aiEngine = remember { AIEngine(aiContext, GeminiBackendProvider()) }

        var listening by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf("OM Pro taiyar hai") }
        var selectedLanguage by remember { mutableStateOf("hi-IN") }
        var showSettings by remember { mutableStateOf(false) }
        var messageText by remember { mutableStateOf("") }
        var processing by remember { mutableStateOf(false) }

        val listState = rememberLazyListState()

        fun respond(t: String) {
            if (t.isBlank() || processing) return

            history.add(Msg(true, t))

            when (CommandParser.parse(t)) {
                is Cmd.Unknown -> {
                    processing = true
                    status = "AI soch raha hai..."

                    lifecycleScope.launch {
                        try {
                            val response = aiEngine.ask(t)
                            history.add(Msg(false, response.text))
                            voice.speak(response.text)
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
                    voice.speak(r)
                    status = "OM Pro taiyar hai"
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
                onResult = { respond(it) },
                onError = { status = it },
                onState = { listening = it }
            )
        }

        val perm = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { ok ->
            if (ok) begin()
            else status = "Microphone permission chahiye"
        }

        fun onMic() {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                begin()
            } else {
                perm.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        LaunchedEffect(history.size) {
            if (history.isNotEmpty()) {
                listState.animateScrollToItem(history.lastIndex)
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
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF0B0B1A),
                            Color(0xFF1A1033)
                        )
                    )
                )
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

            // Chat messages
            LazyColumn(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(history) { m ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (m.fromUser)
                            Arrangement.End
                        else
                            Arrangement.Start
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (m.fromUser)
                                        Color(0xFFFF9933)
                                    else
                                        Color(0xFF2A2347)
                                )
                                .padding(12.dp)
                        ) {
                            Text(
                                m.text,
                                color = if (m.fromUser)
                                    Color.Black
                                else
                                    Color.White
                            )
                        }
                    }
                }
            }

            Text(
                status,
                color = Color.LightGray,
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
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFFFF9933),
                        unfocusedBorderColor = Color.Gray,
                        focusedPlaceholderColor = Color.LightGray,
                        unfocusedPlaceholderColor = Color.LightGray,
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
                    voice.stop()
                    listening = false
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
