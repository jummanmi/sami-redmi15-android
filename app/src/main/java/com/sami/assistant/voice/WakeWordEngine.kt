package com.sami.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

interface WakeWordEngine {
    val isOfflineCapable: Boolean
    fun start(onWakeWordDetected: () -> Unit, onCommandTranscript: (String) -> Unit, onError: (String) -> Unit)
    fun pause()
    fun resume()
    fun stop()
}

class SpeechRecognizerWakeEngine(private val context: Context) : WakeWordEngine {
    override val isOfflineCapable: Boolean = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var paused = false
    private var awakeForCommand = false

    private var savedOnWake: (() -> Unit)? = null
    private var savedOnCommand: ((String) -> Unit)? = null
    private var savedOnError: ((String) -> Unit)? = null

    private val wakeTokens = setOf("সামি", "শামি", "সামী", "sami")

    override fun start(
        onWakeWordDetected: () -> Unit,
        onCommandTranscript: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("এই ডিভাইসে স্পিচ রিকগনিশন উপলব্ধ নয়।")
            return
        }
        savedOnWake = onWakeWordDetected
        savedOnCommand = onCommandTranscript
        savedOnError = onError
        running = true
        paused = false
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post { initAndListen() }
    }

    override fun pause() {
        paused = true
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }

    override fun resume() {
        if (!running || !paused) return
        paused = false
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({ initAndListen() }, 350L)
    }

    private fun initAndListen() {
        if (!running || paused) return
        val onWakeWordDetected = savedOnWake ?: return
        val onCommandTranscript = savedOnCommand ?: return
        val onError = savedOnError ?: return

        runCatching { recognizer?.destroy() }
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val best = matches.firstOrNull()?.trim().orEmpty()
                    var dispatched = false
                    if (best.isNotEmpty()) {
                        val normalized = best.lowercase()
                        val hasWakeWord = wakeTokens.any { normalized == it || normalized.startsWith("$it ") || normalized.startsWith("$it,") }
                        if (hasWakeWord) {
                            val stripped = wakeTokens.fold(best) { acc, tok ->
                                acc.replace(Regex("^$tok[\\s,।:]*", RegexOption.IGNORE_CASE), "").trim()
                            }
                            if (stripped.isBlank()) {
                                awakeForCommand = true
                                dispatched = true
                                onWakeWordDetected()
                            } else {
                                awakeForCommand = false
                                dispatched = true
                                onCommandTranscript(stripped)
                            }
                        } else if (awakeForCommand) {
                            awakeForCommand = false
                            dispatched = true
                            onCommandTranscript(best)
                        }
                    }
                    if (!dispatched && !paused) {
                        restartDelayed(600L)
                    }
                }

                override fun onError(error: Int) {
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        running = false
                        onError("মাইক্রোফোনের অনুমতি (RECORD_AUDIO) প্রয়োজন।")
                        return
                    }
                    val delayMs = if (
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                        error == SpeechRecognizer.ERROR_CLIENT
                    ) 1250L else 650L
                    restartDelayed(delayMs)
                }
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        runCatching { recognizer?.startListening(intent) }
    }

    private fun restartDelayed(delayMs: Long) {
        if (!running || paused) return
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({ initAndListen() }, delayMs)
    }

    override fun stop() {
        running = false
        paused = false
        awakeForCommand = false
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }
}
