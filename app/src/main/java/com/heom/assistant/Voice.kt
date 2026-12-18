package com.heom.assistant

import android.content.Context
import android.speech.tts.TextToSpeech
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
    var lang = "hi-IN"

    init {
        tts = TextToSpeech(ctx) { s ->
            if (s == TextToSpeech.SUCCESS) { tts?.language = Locale("hi", "IN"); onReady() }
        }
        loadModel(null, null)
    }

    private fun loadModel(onLoaded: (() -> Unit)?, onFail: ((String) -> Unit)?) {
        if (model != null) { onLoaded?.invoke(); return }
        if (loading) return
        loading = true
        StorageService.unpack(ctx, "model-hi", "model",
            { m -> model = m; loading = false; onLoaded?.invoke() },
            { e -> loading = false; onFail?.invoke("Model load error: ${e.message}") })
    }

    fun voices() = tts?.voices?.filter { it.locale.language in listOf("hi", "en") }?.sortedBy { it.name } ?: emptyList()
    fun setVoice(name: String) { tts?.voices?.firstOrNull { it.name == name }?.let { tts?.voice = it } }

    fun speak(text: String) {
        val hasDeva = text.any { it in '\u0900'..'\u097F' }
        val locale = if (lang == "en-IN" && !hasDeva) Locale("en", "IN") else Locale("hi", "IN")
        val result = tts?.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) tts?.language = Locale("hi", "IN")
        val spokenText = text.replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        if (spokenText.isNotBlank()) tts?.speak(spokenText, TextToSpeech.QUEUE_FLUSH, null, "heom")
    }

    fun stopSpeaking() { tts?.stop() }

    fun listen(onResult: (String) -> Unit, onError: (String) -> Unit, onState: (Boolean) -> Unit) {
        val cbResult = onResult
        val cbError = onError
        stop()
        tts?.stop()
        val m = model
        if (m == null) {
            cbError("Model load ho raha hai, thodi der baad try karo")
            loadModel(null, { msg -> cbError(msg) })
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
                    val t = try { JSONObject(h ?: "").optString("text").replace("[unk]", "").trim() } catch (e: Exception) { "" }
                    if (t.isNotBlank()) { stop(); onState(false); cbResult(t) }
                }
                override fun onError(e: Exception?) { stop(); onState(false); cbError("Mic error: ${e?.message}") }
                override fun onTimeout() { stop(); onState(false); cbError("Kuch sunai nahi diya") }
            }, 8000)
        } catch (e: Exception) {
            onState(false); cbError("Mic error: ${e.message}")
        }
    }

    fun stop() { svc?.stop(); svc?.shutdown(); svc = null }
    fun shutdown() { stop(); model?.close(); tts?.shutdown() }
}
