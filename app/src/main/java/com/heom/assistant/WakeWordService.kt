package com.heom.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

class WakeWordService : Service() {

    companion object {
        const val ACTION_START = "com.heom.assistant.WAKE_START"
        const val ACTION_STOP = "com.heom.assistant.WAKE_STOP"
        private const val CHANNEL_ID = "om_wake_channel"
        private const val NOTIFICATION_ID = 701
    }

    private lateinit var voice: Voice
    private lateinit var actions: Actions

    private var running = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var pendingCall: ContactNumber? = null
    private var pendingCallChoices = emptyList<ContactNumber>()

    override fun onCreate() {
        super.onCreate()
        actions = Actions(applicationContext)
        voice = Voice(applicationContext)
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
        return START_NOT_STICKY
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
                    voice.speak("Ji, boliye.") {
                        listenForCommand()
                    }
                }
            },
            onError = {
                if (running) {
                    voice.speak("Wake Word mein dikkat hai. OM Pro kholkar dobara shuru karein.") {
                        stopWakeService()
                    }
                }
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
                            startWakeListening()
                        }
                        else -> {
                            voice.speak("Mic mein dikkat aa gayi. OM Pro kholkar Wake Mode dobara shuru karein.") {
                                stopWakeService()
                            }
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

            else -> speakAndResume("Ji, ye command abhi Wake Mode mein available nahi hai.")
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
        releaseWakeLock()
        voice.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        releaseWakeLock()
        if (::voice.isInitialized) voice.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
