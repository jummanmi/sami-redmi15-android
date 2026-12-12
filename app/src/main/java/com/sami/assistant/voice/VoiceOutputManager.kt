package com.sami.assistant.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

class VoiceOutputManager(
    context: Context,
    private val apiKeyProvider: () -> String = { "" }
) : TextToSpeech.OnInitListener {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tts = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var pendingUtterance: Triple<String, () -> Unit, () -> Unit>? = null
    private var activeNeuralJob: Job? = null
    private var activeTrack: AudioTrack? = null

    var speechRate: Float = 1.0f
    var voiceProfile: String = "Kore"
    var activeEngineSummary: String = "ফোনের বাংলা কণ্ঠ ইঞ্জিন"
        private set

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    private fun pitchForProfile(): Float = when (voiceProfile) {
        "Puck" -> 1.18f
        "Charon" -> 0.84f
        "Fenrir" -> 0.76f
        else -> 1.34f // Kore (তরুণী · স্পষ্ট উচ্চ পিচ)
    }

    private fun rateForProfile(): Float = when (voiceProfile) {
        "Puck" -> (speechRate * 1.10f).coerceIn(0.7f, 1.7f)
        "Charon" -> (speechRate * 0.92f).coerceIn(0.65f, 1.5f)
        "Fenrir" -> (speechRate * 0.96f).coerceIn(0.7f, 1.5f)
        else -> (speechRate * 1.03f).coerceIn(0.7f, 1.6f)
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

        // Google TTS Bangla internal engine codes (plus descriptive names)
        val femaleHints = listOf("female", "woman", "girl", "-ban", "-bdc", "-bnf", "-bnb", "-bna", "bdf", "inf", "tanisha", "nabanita", "kalpana")
        val maleHints = listOf("male", "man", "-bdb", "-bdd", "-bnd", "-bnc", "bdm", "inm", "pradeep", "bashkar")

        val chosen = if (preferMale) {
            voices.firstOrNull { v ->
                val n = v.name.lowercase()
                maleHints.any { n.contains(it) } && !n.contains("female")
            } ?: voices.lastOrNull()
        } else {
            voices.firstOrNull { v ->
                val n = v.name.lowercase()
                femaleHints.any { n.contains(it) }
            } ?: voices.firstOrNull { v ->
                val n = v.name.lowercase()
                maleHints.none { n.contains(it) }
            } ?: voices.firstOrNull()
        }

        if (chosen != null) {
            runCatching { tts.voice = chosen }
            activeEngineSummary = "অফলাইন ভয়েস: ${chosen.name} (${if (preferMale) "পুরুষ" else "তরুণী পিচ"})"
        } else {
            activeEngineSummary = "অফলাইন ভয়েস (${voiceProfile})"
        }
        runCatching {
            tts.setPitch(pitchForProfile())
            tts.setSpeechRate(rateForProfile())
        }
    }

    fun speak(text: String, onStart: () -> Unit = {}, onDone: () -> Unit = {}) {
        if (text.isBlank()) {
            mainHandler.post { onDone() }
            return
        }

        stopPlaybackOnly()

        val apiKey = apiKeyProvider().replace(Regex("\\s+"), "").trim()
        if (apiKey.isNotBlank()) {
            activeNeuralJob = scope.launch {
                val pcmBytes = fetchGeminiTtsPcm(apiKey, text, voiceProfile)
                if (pcmBytes != null && pcmBytes.isNotEmpty()) {
                    activeEngineSummary = "Gemini AI ভয়েস ($voiceProfile)"
                    withContext(Dispatchers.Main) { onStart() }
                    playPcm24kMono(pcmBytes)
                    withContext(Dispatchers.Main) { onDone() }
                } else {
                    withContext(Dispatchers.Main) {
                        speakWithAndroidTts(text, onStart, onDone)
                    }
                }
            }
            return
        }

        speakWithAndroidTts(text, onStart, onDone)
    }

    private fun speakWithAndroidTts(text: String, onStart: () -> Unit, onDone: () -> Unit) {
        if (!ready) {
            pendingUtterance = Triple(text, onStart, onDone)
            return
        }
        applyVoiceSelection()
        tts.setPitch(pitchForProfile())
        tts.setSpeechRate(rateForProfile())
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

    private fun fetchGeminiTtsPcm(apiKey: String, rawText: String, profile: String): ByteArray? {
        val cleanText = rawText.replace(Regex("[✓✕•]"), " ").trim().take(420)
        if (cleanText.isBlank()) return null

        val styleHint = when (profile) {
            "Puck" -> "Lively, cheerful young Bangladeshi woman speaking naturally in Bengali:"
            "Charon" -> "Calm, deep Bangladeshi male assistant speaking clearly in Bengali:"
            "Fenrir" -> "Confident, firm Bangladeshi male assistant speaking crisply in Bengali:"
            else -> "Warm, sweet young Bangladeshi woman speaking expressively in natural Bengali:"
        }

        val bodyJson = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", "$styleHint $cleanText") })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseModalities", buildJsonArray { add("AUDIO") })
                put("speechConfig", buildJsonObject {
                    put("voiceConfig", buildJsonObject {
                        put("prebuiltVoiceConfig", buildJsonObject {
                            put("voiceName", profile)
                        })
                    })
                })
            })
        }

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-preview-tts:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        return try {
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(raw).jsonObject
                val b64 = obj["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("content")?.jsonObject
                    ?.get("parts")?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("inlineData")?.jsonObject
                    ?.get("data")?.jsonPrimitive?.contentOrNull
                    ?: return null
                Base64.decode(b64, Base64.DEFAULT)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun playPcm24kMono(pcmBytes: ByteArray) {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        try {
            track.play()
            var offset = 0
            val chunkSize = 4096
            while (offset < pcmBytes.size && activeTrack === track) {
                val count = minOf(chunkSize, pcmBytes.size - offset)
                val written = track.write(pcmBytes, offset, count)
                if (written <= 0) break
                offset += written
            }
        } catch (_: Exception) {
            // Stop cleanly on cancel
        } finally {
            runCatching {
                track.stop()
                track.release()
            }
            if (activeTrack === track) activeTrack = null
        }
    }

    private fun stopPlaybackOnly() {
        activeNeuralJob?.cancel()
        activeNeuralJob = null
        activeTrack?.let { tr ->
            activeTrack = null
            runCatching {
                tr.pause()
                tr.flush()
                tr.release()
            }
        }
        runCatching { tts.stop() }
    }

    fun stop() {
        pendingUtterance = null
        stopPlaybackOnly()
    }

    fun shutdown() {
        pendingUtterance = null
        stopPlaybackOnly()
        scope.cancel()
        runCatching { tts.shutdown() }
    }
}
