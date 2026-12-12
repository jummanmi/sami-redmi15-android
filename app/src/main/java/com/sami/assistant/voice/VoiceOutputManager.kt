package com.sami.assistant.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

class VoiceOutputManager(context: Context) : TextToSpeech.OnInitListener {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val tts = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var pendingUtterance: Triple<String, () -> Unit, () -> Unit>? = null
    var speechRate: Float = 1.0f

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val bdResult = tts.setLanguage(Locale("bn", "BD"))
            if (bdResult == TextToSpeech.LANG_MISSING_DATA || bdResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale("bn", "IN"))
            }
            val femaleBnVoice = tts.voices?.firstOrNull { v ->
                v.locale.language == "bn" && (
                    v.name.contains("female", ignoreCase = true) ||
                        v.name.contains("bdf", ignoreCase = true) ||
                        v.name.contains("inf", ignoreCase = true) ||
                        v.name.contains("tanisha", ignoreCase = true)
                    )
            }
            if (femaleBnVoice != null) {
                tts.voice = femaleBnVoice
            }
            tts.setPitch(1.18f)
            ready = true
            pendingUtterance?.let { (text, onStart, onDone) ->
                pendingUtterance = null
                speak(text, onStart, onDone)
            }
        } else {
            pendingUtterance?.let { (_, _, onDone) ->
                pendingUtterance = null
                mainHandler.post { onDone() }
            }
        }
    }

    fun speak(text: String, onStart: () -> Unit = {}, onDone: () -> Unit = {}) {
        if (text.isBlank()) {
            mainHandler.post { onDone() }
            return
        }
        if (!ready) {
            pendingUtterance = Triple(text, onStart, onDone)
            return
        }
        tts.setPitch(1.18f)
        tts.setSpeechRate(speechRate)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                mainHandler.post { onStart() }
            }

            override fun onDone(utteranceId: String?) {
                mainHandler.post { onDone() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainHandler.post { onDone() }
            }
        })
        val res = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        if (res == TextToSpeech.ERROR) {
            mainHandler.post { onDone() }
        }
    }

    fun stop() {
        pendingUtterance = null
        tts.stop()
    }

    fun shutdown() {
        pendingUtterance = null
        tts.stop()
        tts.shutdown()
    }
}
