package com.heom.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import java.util.Locale

class Voice(private val ctx: Context, private val onReady: () -> Unit = {}) {
    private var tts: TextToSpeech? = null
    private var sr: SpeechRecognizer? = null
    var lang = "hi-IN"

    init {
        tts = TextToSpeech(ctx) { s ->
            if (s == TextToSpeech.SUCCESS) { tts?.language = Locale("hi", "IN"); onReady() }
        }
    }

    fun voices() = tts?.voices?.filter { it.locale.language in listOf("hi", "en") }?.sortedBy { it.name } ?: emptyList()
    fun setVoice(name: String) { tts?.voices?.firstOrNull { it.name == name }?.let { tts?.voice = it } }

    fun speak(text: String) {
        val hasDeva = text.any { it in '\u0900'..'\u097F' }
        tts?.language = if (lang == "en-IN" && !hasDeva) Locale("en", "IN") else Locale("hi", "IN")
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "heom")
    }

    fun listen(onResult: (String) -> Unit, onError: (String) -> Unit, onState: (Boolean) -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { onError("Speech recognition available nahi hai"); return }
        stop()
        tts?.stop()
        sr = (if (android.os.Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)).also { r ->
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) = onState(true)
                override fun onResults(b: Bundle?) {
                    onState(false)
                    val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (t.isNullOrBlank()) onError("Kuch sunai nahi diya") else onResult(t)
                }
                override fun onError(e: Int) { onState(false); onError("Speech error code $e") }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(b: Bundle?) {}
                override fun onEvent(t: Int, b: Bundle?) {}
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false); putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            })
        }
    }

    fun stop() { sr?.cancel(); sr?.destroy(); sr = null }
    fun shutdown() { stop(); tts?.shutdown() }
}
