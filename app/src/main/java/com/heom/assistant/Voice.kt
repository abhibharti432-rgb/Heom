package com.heom.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.util.Locale

class Voice(private val ctx: Context, private val onReady: () -> Unit = {}) {
    private var tts: TextToSpeech? = null
    private var model: Model? = null
    private var svc: SpeechService? = null
    private var loading = false
    @Volatile private var shutDown = false
    private val pendingModelCallbacks = mutableListOf<Pair<(() -> Unit)?, ((String) -> Unit)?>>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var wakeTriggered = false
    private var wakeListener: RecognitionListener? = null
    var lang = "hi-IN"

    init {
        tts = TextToSpeech(ctx) { s ->
            if (s == TextToSpeech.SUCCESS && !shutDown) {
                tts?.language = Locale("hi", "IN")
                onReady()
            }
        }
        loadModel(null, null)
    }

    private fun loadModel(onLoaded: (() -> Unit)?, onFail: ((String) -> Unit)?) {
        if (shutDown) return

        if (model != null) {
            onLoaded?.invoke()
            return
        }

        pendingModelCallbacks.add(onLoaded to onFail)
        if (loading) return

        loading = true
        StorageService.unpack(
            ctx,
            "model-hi",
            "model",
            { m ->
                if (shutDown) {
                    m.close()
                    return@unpack
                }

                model = m
                loading = false
                val callbacks = pendingModelCallbacks.toList()
                pendingModelCallbacks.clear()
                callbacks.forEach {
                    if (!shutDown) it.first?.invoke()
                }
            },
            { e ->
                loading = false
                val callbacks = pendingModelCallbacks.toList()
                pendingModelCallbacks.clear()
                if (!shutDown) {
                    val message = "Model load error: ${e.message}"
                    callbacks.forEach { it.second?.invoke(message) }
                }
            }
        )
    }

    fun voices() =
        tts?.voices?.filter { it.locale.language in listOf("hi", "en") }
            ?.sortedBy { it.name } ?: emptyList()

    fun setVoice(name: String) {
        tts?.voices?.firstOrNull { it.name == name }?.let {
            tts?.voice = it
        }
    }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        val hasDeva = text.any { it in '\u0900'..'\u097F' }
        val locale = if (lang == "en-IN" && !hasDeva) {
            Locale("en", "IN")
        } else {
            Locale("hi", "IN")
        }

        val result = tts?.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            tts?.language = Locale("hi", "IN")
        }

        val spokenText = text
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (spokenText.isBlank()) {
            onDone?.invoke()
            return
        }

        if (onDone != null) {
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    mainHandler.post { onDone() }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post { onDone() }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    mainHandler.post { onDone() }
                }
            })
        }

        tts?.speak(
            spokenText,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "heom_${System.currentTimeMillis()}"
        )
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    fun startWakeWordListening(
        onWake: () -> Unit,
        onError: (String) -> Unit,
        onState: (Boolean) -> Unit
    ) {
        stop()
        wakeTriggered = false

        val m = model
        if (m == null) {
            loadModel(
                onLoaded = {
                    startWakeWordListening(onWake, onError, onState)
                },
                onFail = onError
            )
            return
        }

        try {
            val phrases = JSONArray().apply {
                put("ओम")
                put("हे ओम")
                put("ओम जी")
                put("om")
                put("hey om")
                put("[unk]")
            }

            val recognizer = Recognizer(m, 16000.0f, phrases.toString())
            val wakeErrorCallback = onError
            val listener = object : RecognitionListener {
                override fun onPartialResult(h: String?) {
                    checkWake(h)
                }

                override fun onResult(h: String?) {
                    checkWake(h)
                }

                override fun onFinalResult(h: String?) {
                    checkWake(h)
                }

                override fun onError(e: Exception) {
                    stop()
                    onState(false)
                    wakeErrorCallback("Wake word mic error: ${e.message}")
                }

                override fun onTimeout() {
                    stop()
                    onState(false)
                    mainHandler.post {
                        if (!wakeTriggered) {
                            startWakeWordListening(onWake, wakeErrorCallback, onState)
                        }
                    }
                }

                private fun checkWake(h: String?) {
                    if (wakeTriggered) return

                    val text = try {
                        JSONObject(h ?: "").optString("partial")
                            .ifBlank { JSONObject(h ?: "").optString("text") }
                            .lowercase()
                            .trim()
                    } catch (e: Exception) {
                        ""
                    }

                    val normalized = text
                        .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()

                    val wakeWords = listOf("ओम", "हे ओम", "ओम जी", "om", "hey om")
                    if (wakeWords.any { normalized == it || normalized.endsWith(" $it") }) {
                        wakeTriggered = true
                        stop()
                        onState(false)
                        mainHandler.post { onWake() }
                    }
                }
            }

            wakeListener = listener
            svc = SpeechService(recognizer, 16000.0f)
            onState(true)
            svc?.startListening(listener)
        } catch (e: Exception) {
            stop()
            onState(false)
            onError("Wake word mic error: ${e.message}")
        }
    }

    fun listen(
        resultCallback: (String) -> Unit,
        errorCallback: (String) -> Unit,
        onState: (Boolean) -> Unit
    ) {
        stop()
        tts?.stop()

        val m = model
        if (m == null) {
            errorCallback("Model load ho raha hai, thodi der baad try karo")
            loadModel(null, errorCallback)
            return
        }

        try {
            val rec = Recognizer(m, 16000.0f)
            svc = SpeechService(rec, 16000.0f)
            onState(true)

            svc?.startListening(object : RecognitionListener {
                override fun onPartialResult(h: String?) {}

                override fun onFinalResult(h: String?) {}

                override fun onResult(h: String?) {
                    val t = try {
                        JSONObject(h ?: "")
                            .optString("text")
                            .replace("[unk]", "")
                            .trim()
                    } catch (e: Exception) {
                        ""
                    }

                    if (t.isNotBlank()) {
                        stop()
                        onState(false)
                        resultCallback(t)
                    }
                }

                override fun onError(e: Exception) {
                    stop()
                    onState(false)
                    errorCallback("Mic error: ${e?.message}")
                }

                override fun onTimeout() {
                    stop()
                    onState(false)
                    errorCallback("Kuch sunai nahi diya")
                }
            }, 8000)
        } catch (e: Exception) {
            onState(false)
            errorCallback("Mic error: ${e.message}")
        }
    }

    fun stop() {
        val old = svc
        svc = null
        wakeListener = null
        try {
            old?.stop()
            old?.shutdown()
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        if (shutDown) return
        shutDown = true
        pendingModelCallbacks.clear()
        stop()
        model?.close()
        model = null
        tts?.shutdown()
        tts = null
    }
}
