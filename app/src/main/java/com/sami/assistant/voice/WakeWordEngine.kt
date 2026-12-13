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
    private var latestPartial = ""
    private var sessionToken = 0L

    private var savedOnWake: (() -> Unit)? = null
    private var savedOnCommand: ((String) -> Unit)? = null
    private var savedOnError: ((String) -> Unit)? = null

    private val wakeTokens = setOf("সামি", "শামি", "সামী", "সামিহ", "স্বামী", "sami", "sammy", "samy")

    private val watchdogRunnable = Runnable {
        if (running && !paused) {
            // Google SpeechRecognizer occasionally stalls silently on HyperOS; recycle cleanly.
            restartDelayed(350L)
        }
    }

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
        awakeForCommand = false
        latestPartial = ""
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post { initAndListen() }
    }

    override fun pause() {
        paused = true
        latestPartial = ""
        sessionToken++
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            destroyRecognizer()
        }
    }

    override fun resume() {
        if (!running) return
        paused = false
        latestPartial = ""
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({ initAndListen() }, 450L)
    }

    private fun destroyRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun pickBestCandidate(matches: List<String>): String {
        if (matches.isEmpty()) return ""
        val withWake = matches.firstOrNull { candidate ->
            val norm = candidate.trim().lowercase()
            wakeTokens.any { tok ->
                norm == tok || norm.startsWith("$tok ") || norm.startsWith("$tok,") || norm.startsWith("$tok।")
            }
        }
        return (withWake ?: matches.firstOrNull { it.isNotBlank() }).orEmpty().trim()
    }

    private fun processTranscript(bestRaw: String): Boolean {
        val best = bestRaw.trim()
        if (best.isBlank()) return false
        val onWakeWordDetected = savedOnWake ?: return false
        val onCommandTranscript = savedOnCommand ?: return false

        val normalized = best.lowercase()
        val matchedToken = wakeTokens.firstOrNull { tok ->
            normalized == tok ||
                normalized.startsWith("$tok ") ||
                normalized.startsWith("$tok,") ||
                normalized.startsWith("$tok।")
        }
        if (matchedToken != null) {
            val stripped = best.replace(
                Regex("^${Regex.escape(matchedToken)}[\\s,।:!?-]*", RegexOption.IGNORE_CASE),
                ""
            ).trim()
            if (stripped.isBlank()) {
                awakeForCommand = true
                onWakeWordDetected()
            } else {
                awakeForCommand = false
                onCommandTranscript(stripped)
            }
            return true
        }
        if (awakeForCommand) {
            awakeForCommand = false
            onCommandTranscript(best)
            return true
        }
        return false
    }

    private fun initAndListen() {
        if (!running || paused) return
        val onError = savedOnError ?: return
        val activeToken = ++sessionToken
        latestPartial = ""

        destroyRecognizer()
        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        if (rec == null) {
            restartDelayed(1200L)
            return
        }

        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (activeToken != sessionToken) return
                armWatchdog()
            }

            override fun onBeginningOfSpeech() {
                if (activeToken != sessionToken) return
                armWatchdog()
            }

            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                if (activeToken != sessionToken) return
                armWatchdog(8_000L)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (activeToken != sessionToken || paused) return
                val partials = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val cand = pickBestCandidate(partials)
                if (cand.isNotBlank()) {
                    latestPartial = cand
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onResults(results: Bundle?) {
                if (activeToken != sessionToken) return
                mainHandler.removeCallbacks(watchdogRunnable)
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val best = pickBestCandidate(matches).ifBlank { latestPartial }
                latestPartial = ""
                val dispatched = processTranscript(best)
                if (!dispatched && running && !paused) {
                    restartDelayed(420L)
                }
            }

            override fun onError(error: Int) {
                if (activeToken != sessionToken) return
                mainHandler.removeCallbacks(watchdogRunnable)

                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    running = false
                    onError("মাইক্রোফোনের অনুমতি (RECORD_AUDIO) প্রয়োজন।")
                    return
                }

                // Recover speech if Android timed out right after delivering clear partial Bengali text
                if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                    latestPartial.length >= 2
                ) {
                    val recovered = latestPartial
                    latestPartial = ""
                    if (processTranscript(recovered)) {
                        return
                    }
                }
                latestPartial = ""

                val delayMs = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_AUDIO -> 1150L
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 1500L
                    else -> 450L
                }
                restartDelayed(delayMs)
            }
        })
        recognizer = rec

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 900L)
        }
        armWatchdog()
        runCatching {
            rec.startListening(intent)
        }.onFailure {
            mainHandler.removeCallbacks(watchdogRunnable)
            restartDelayed(1100L)
        }
    }

    private fun armWatchdog(timeoutMs: Long = 18_000L) {
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.postDelayed(watchdogRunnable, timeoutMs)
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
        latestPartial = ""
        sessionToken++
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            destroyRecognizer()
        }
    }
}
