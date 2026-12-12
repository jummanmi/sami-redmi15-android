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
    var voiceProfile: String = "Kore"

    private fun pitchForProfile(): Float = when (voiceProfile) {
        "Puck" -> 1.08f
        "Charon" -> 0.94f
        "Fenrir" -> 0.86f
        else -> 1.18f // Kore (তরুণী · উষ্ণ)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val bdResult = tts.setLanguage(Locale("bn", "BD"))
            if (bdResult == TextToSpeech.LANG_MISSING_DATA || bdResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                val inResult = tts.setLanguage(Locale("bn", "IN"))
                if (inResult == TextToSpeech.LANG_MISSING_DATA || inResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.getDefault())
                }
            }
            applyVoiceSelection()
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

    fun applyVoiceSelection() {
        if (!ready) return
        val preferMale = voiceProfile in setOf("Charon", "Fenrir")
        val voices = tts.voices?.filter { it.locale.language == "bn" }.orEmpty()
        val chosen = if (preferMale) {
            voices.firstOrNull {
                it.name.contains("male", ignoreCase = true) && !it.name.contains("female", ignoreCase = true)
            } ?: voices.firstOrNull()
        } else {
            voices.firstOrNull { v ->
                v.name.contains("female", ignoreCase = true) ||
                    v.name.contains("bdf", ignoreCase = true) ||
                    v.name.contains("inf", ignoreCase = true) ||
                    v.name.contains("tanisha", ignoreCase = true)
            } ?: voices.firstOrNull()
        }
        if (chosen != null) {
            runCatching { tts.voice = chosen }
        }
        runCatching { tts.setPitch(pitchForProfile()) }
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
        tts.setPitch(pitchForProfile())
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
        val res = runCatching {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }.getOrDefault(TextToSpeech.ERROR)
        if (res == TextToSpeech.ERROR) {
            mainHandler.post { onDone() }
        }
    }

    fun stop() {
        pendingUtterance = null
        runCatching { tts.stop() }
    }

    fun shutdown() {
        pendingUtterance = null
        runCatching {
            tts.stop()
            tts.shutdown()
        }
    }
}
