package com.heom.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class WakeWordService : Service() {

    companion object {
        const val ACTION_START = "com.heom.assistant.WAKE_START"
        const val ACTION_STOP = "com.heom.assistant.WAKE_STOP"
        private const val CHANNEL_ID = "om_wake_channel"
        private const val NOTIFICATION_ID = 701
    }

    private lateinit var voice: Voice
    private lateinit var actions: Actions
    private lateinit var aiEngine: AIEngine
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var running = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var retryAttempt = 0
    private var retryScheduled = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var pendingCall: ContactNumber? = null
    private var pendingCallChoices = emptyList<ContactNumber>()

    override fun onCreate() {
        super.onCreate()
        actions = Actions(applicationContext)
        voice = Voice(applicationContext)
        aiEngine = OMProAI.get(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopWakeService()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                if (Build.VERSION.SDK_INT >= 30) {
                    startForeground(
                        NOTIFICATION_ID,
                        buildNotification(),
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                } else {
                    startForeground(NOTIFICATION_ID, buildNotification())
                }
                if (!running) {
                    acquireWakeLock()
                    running = true
                    startWakeListening()
                }
            }
        }
        return START_STICKY
    }

    private fun scheduleWakeRetry() {
        if (!running || retryScheduled) return

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            stopWakeService()
            return
        }

        val delays = longArrayOf(1500L, 3000L, 6000L, 12000L, 30000L)
        val delay = delays[retryAttempt.coerceIn(0, delays.lastIndex)]
        retryAttempt = (retryAttempt + 1).coerceAtMost(delays.lastIndex)
        retryScheduled = true

        mainHandler.postDelayed({
            retryScheduled = false
            if (running) startWakeListening()
        }, delay)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "OM Pro Wake Word",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this, 1, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, WakeWordService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 2, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("OM Pro सक्रिय है")
            .setContentText("Wake Word सुन रहा है — OM बोलें")
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_pause, "बंद करें", stopPending)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun startWakeListening() {
        if (!running) return

        voice.startWakeWordListening(
            onWake = {
                if (running) {
                    retryAttempt = 0
                    voice.speak("Ji, boliye.") {
                        listenForCommand()
                    }
                }
            },
            onError = {
                if (running) scheduleWakeRetry()
            },
            onState = { }
        )
    }

    private fun listenForCommand() {
        if (!running) return

        voice.listen(
            resultCallback = { text ->
                if (running) handleCommand(text)
            },
            errorCallback = { message ->
                if (running) {
                    when {
                        message == "Kuch sunai nahi diya" -> {
                            voice.speak("Kuch sunai nahi diya. OM bolkar dobara bulaiye.") {
                                if (running) startWakeListening()
                            }
                        }
                        message.contains("Model load ho raha hai") -> {
                            scheduleWakeRetry()
                        }
                        else -> {
                            scheduleWakeRetry()
                        }
                    }
                }
            },
            onState = { }
        )
    }

    private fun handleCommand(text: String) {
        if (!running) return

        if (pendingCallChoices.isNotEmpty()) {
            val choice = text.trim().toIntOrNull()
            val selected = if (choice != null &&
                choice in 1..pendingCallChoices.size
            ) {
                pendingCallChoices[choice - 1]
            } else {
                pendingCallChoices.firstOrNull {
                    it.name.contains(text.trim(), true)
                }
            }

            if (selected != null) {
                pendingCall = selected
                pendingCallChoices = emptyList()
                speakAndResume(
                    "Kya main ab ${selected.name} ko call laga doon? Haan ya nahi boliye."
                )
            } else {
                speakAndResume("Kripya list mein se number ya contact ka naam boliye.")
            }
            return
        }

        val currentCall = pendingCall
        if (currentCall != null) {
            val answer = text.trim().lowercase()
            val yes = answer in listOf("haan", "ha", "han", "yes", "yeah", "ji", "हाँ", "हां", "जी")
            val no = answer in listOf("nahi", "nahin", "na", "no", "नहीं", "नही", "ना")

            when {
                yes -> {
                    pendingCall = null
                    val opened = actions.openDialer(currentCall.number)
                    speakAndResume(
                        if (opened) "${currentCall.name} ka number dialer mein khol diya hai."
                        else "Dialer nahi khul paaya."
                    )
                }
                no -> {
                    pendingCall = null
                    speakAndResume("Theek hai, call cancel kar di.")
                }
                else -> speakAndResume(
                    "Kripya haan ya nahi boliye. Kya main ${currentCall.name} ko call laga doon?"
                )
            }
            return
        }

        when (val command = CommandParser.parse(text)) {
            is Cmd.CallContact -> {
                if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    speakAndResume("Contact permission chahiye. OM Pro kholkar permission dein.")
                    return
                }

                val matches = actions.findContactNumbers(command.name)
                when {
                    matches.isEmpty() ->
                        speakAndResume("${command.name} naam ka contact nahi mila.")

                    matches.size == 1 -> {
                        pendingCall = matches.first()
                        speakAndResume(
                            "Kya main ab ${matches.first().name} ko call laga doon? Haan ya nahi boliye."
                        )
                    }

                    else -> {
                        pendingCallChoices = matches.take(5)
                        val options = pendingCallChoices.mapIndexed { index, item ->
                            "${index + 1}. ${item.name}, ${item.label}"
                        }.joinToString(". ")
                        speakAndResume("Ek se zyada number mile hain. $options. Number chuniye.")
                    }
                }
            }

            Cmd.TorchOn ->
                speakAndResume(if (actions.torch(true)) "Torch chalu kar di." else "Torch nahi chal paayi.")

            Cmd.TorchOff ->
                speakAndResume(if (actions.torch(false)) "Torch band kar di." else "Torch band nahi ho paayi.")

            Cmd.VolUp -> {
                actions.volume(true)
                speakAndResume("Awaaz badha di.")
            }

            Cmd.VolDown -> {
                actions.volume(false)
                speakAndResume("Awaaz kam kar di.")
            }

            Cmd.Time -> speakAndResume("Abhi ${actions.timeText()} ho rahe hain.")

            Cmd.Date -> speakAndResume("Aaj ${actions.dateText()} hai.")

            Cmd.Where -> speakAndResume("Ji, main sun raha hoon. Bataiye.")

            is Cmd.Alarm ->
                speakAndResume(
                    if (actions.setAlarm(command.h, command.m)) "Alarm set kar raha hoon."
                    else "Alarm set nahi ho paaya."
                )

            Cmd.Camera ->
                speakAndResume(
                    if (actions.camera()) "Camera khol raha hoon."
                    else "Camera nahi khul paaya."
                )

            Cmd.Gallery ->
                speakAndResume(
                    if (actions.gallery()) "Gallery khol raha hoon."
                    else "Gallery nahi khul paayi."
                )

            Cmd.YouTube ->
                speakAndResume(
                    if (actions.youtube()) "YouTube khol raha hoon."
                    else "YouTube nahi khul paaya."
                )

            is Cmd.YouTubeMusic ->
                speakAndResume(
                    if (actions.youtubeSearch(command.query)) "YouTube par ${command.query} search kar raha hoon."
                    else "YouTube search nahi khul paaya."
                )

            Cmd.WhatsApp ->
                speakAndResume(
                    if (actions.whatsapp()) "WhatsApp khol raha hoon."
                    else "WhatsApp nahi khul paaya."
                )

            Cmd.Settings ->
                speakAndResume(
                    if (actions.settings()) "Settings khol raha hoon."
                    else "Settings nahi khul paayi."
                )

            Cmd.Contacts ->
                if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    speakAndResume("Contact permission chahiye. OM Pro kholkar permission dein.")
                } else {
                    speakAndResume(
                        if (actions.contacts()) "Contacts khol raha hoon."
                        else "Contacts nahi khul paaye."
                    )
                }

            is Cmd.OpenApp ->
                speakAndResume(
                    if (actions.openAppByName(command.name)) "${command.name} khol raha hoon."
                    else "${command.name} app nahi mil paayi."
                )

            is Cmd.Unknown -> {
                serviceScope.launch {
                    try {
                        val response = aiEngine.ask(command.text)
                        if (running) speakAndResume(response.text)
                    } catch (e: Exception) {
                        if (running) {
                            speakAndResume("AI se jawab nahi mil paaya. Dobara poochiye.")
                        }
                    }
                }
            }
        }
    }

    private fun speakAndResume(message: String) {
        if (!running) return
        voice.speak(message) {
            if (running) startWakeListening()
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return

        val powerManager = getSystemService(PowerManager::class.java)
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "$packageName:OMWakeWord"
        ).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun stopWakeService() {
        running = false
        mainHandler.removeCallbacksAndMessages(null)
        retryScheduled = false
        serviceScope.cancel()
        releaseWakeLock()
        voice.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        mainHandler.removeCallbacksAndMessages(null)
        retryScheduled = false
        serviceScope.cancel()
        releaseWakeLock()
        if (::voice.isInitialized) voice.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
