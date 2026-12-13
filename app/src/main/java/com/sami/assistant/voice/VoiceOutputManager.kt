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
    var preferredPhoneVoiceName: String = ""
    var fastVoiceMode: Boolean = true
    var activeEngineSummary: String = "ফোনের বাংলা কণ্ঠ ইঞ্জিন"
        private set
    var onVoicesReady: ((List<String>) -> Unit)? = null

    @Volatile
    private var ttsQuotaCooldownUntilMs: Long = 0L

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    private val femaleVoiceHints = listOf("female", "woman", "girl", "-bnf", "-bdf", "-inf", "-bna", "-bnc", "-bdc", "tanisha", "nabanita", "kalpana")
    private val maleVoiceHints = listOf("male", "man", "-ban", "-bnm", "-bdm", "-inm", "-bnd", "pradeep", "bashkar")
    private val ttsCache = object : LinkedHashMap<String, Pair<ByteArray, Int>>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<ByteArray, Int>>?): Boolean = size > 20
    }

    private fun normalizeFemaleProfile(raw: String): String =
        if (raw in FEMALE_PROFILES) raw else "Kore"

    private fun pitchForProfile(): Float = when (normalizeFemaleProfile(voiceProfile)) {
        "Leda" -> 1.36f
        "Zephyr" -> 1.34f
        "Aoede" -> 1.28f
        else -> 1.38f // Kore (তরুণী · উষ্ণ)
    }

    private fun rateForProfile(): Float = when (normalizeFemaleProfile(voiceProfile)) {
        "Leda" -> (speechRate * 1.07f).coerceIn(0.7f, 1.6f)
        "Zephyr" -> (speechRate * 1.04f).coerceIn(0.7f, 1.6f)
        "Aoede" -> (speechRate * 0.98f).coerceIn(0.7f, 1.6f)
        else -> (speechRate * 1.02f).coerceIn(0.7f, 1.6f)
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
            ready = true
            applyVoiceSelection()
            mainHandler.post { onVoicesReady?.invoke(getAvailableBengaliVoiceNames()) }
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

    private fun isFemaleVoiceName(name: String): Boolean {
        val n = name.lowercase()
        return femaleVoiceHints.any { n.contains(it) }
    }

    private fun isMaleVoiceName(name: String): Boolean {
        val n = name.lowercase()
        return maleVoiceHints.any { n.contains(it) } && !isFemaleVoiceName(name)
    }

    fun getAvailableBengaliVoiceNames(): List<String> {
        if (!ready) return emptyList()
        val allBn = tts.voices?.filter { it.locale.language == "bn" }.orEmpty()
        val onlyFemale = allBn.filter { isFemaleVoiceName(it.name) }
        val pool = if (onlyFemale.isNotEmpty()) {
            onlyFemale
        } else {
            allBn.filterNot { isMaleVoiceName(it.name) }
        }
        return pool
            .sortedWith(
                compareByDescending<android.speech.tts.Voice> { isFemaleVoiceName(it.name) }
                    .thenBy { it.name.lowercase().endsWith("-network") }
                    .thenBy { it.name.lowercase().endsWith("-language") }
                    .thenBy { it.name }
            )
            .map { it.name }
            .distinct()
    }

    fun applyVoiceSelection() {
        if (!ready) return
        voiceProfile = normalizeFemaleProfile(voiceProfile)
        val voices = tts.voices?.filter { it.locale.language == "bn" }.orEmpty()

        // Strictly reject any legacy male selection
        val safePref = preferredPhoneVoiceName.takeIf { it.isNotBlank() && !isMaleVoiceName(it) }
        if (preferredPhoneVoiceName.isNotBlank() && safePref == null) {
            preferredPhoneVoiceName = ""
        }

        val manualChoice = safePref?.let { pref ->
            voices.firstOrNull { it.name == pref }
        }

        val chosen = manualChoice ?: voices.firstOrNull { v ->
            isFemaleVoiceName(v.name) && !v.name.lowercase().endsWith("-network")
        } ?: voices.firstOrNull { v ->
            isFemaleVoiceName(v.name)
        } ?: voices.firstOrNull { v ->
            !isMaleVoiceName(v.name) && !v.name.lowercase().endsWith("-language")
        } ?: voices.firstOrNull { v ->
            !isMaleVoiceName(v.name)
        } ?: voices.firstOrNull()

        if (chosen != null) {
            runCatching { tts.voice = chosen }
            val note = when {
                manualChoice != null && isFemaleVoiceName(chosen.name) -> "নির্বাচিত · নারী ✓"
                manualChoice != null -> "নির্বাচিত · নারী পিচ"
                isFemaleVoiceName(chosen.name) -> "নারী ✓"
                else -> "তরুণী পিচ (Google TTS-এ নারী বাংলা ভয়েস ইনস্টল করুন)"
            }
            activeEngineSummary = "অফলাইন নারী ভয়েস: ${chosen.name} ($note)"
        } else {
            activeEngineSummary = "অফলাইন নারী ভয়েস ($voiceProfile)"
        }
        runCatching {
            tts.setPitch(pitchForProfile())
            tts.setSpeechRate(rateForProfile())
        }
    }

    fun speak(
        text: String,
        onStart: () -> Unit = {},
        onDone: () -> Unit = {},
        preferNeural: Boolean = false
    ) {
        if (text.isBlank()) {
            mainHandler.post { onDone() }
            return
        }

        stopPlaybackOnly()

        val apiKey = apiKeyProvider().replace(Regex("\\s+"), "").trim()
        val nowMs = System.currentTimeMillis()
        val inQuotaCooldown = nowMs < ttsQuotaCooldownUntilMs
        val skipNetworkForSpeed = fastVoiceMode && !preferNeural && text.length <= 80

        if (apiKey.isNotBlank() && !inQuotaCooldown && !skipNetworkForSpeed) {
            activeNeuralJob = scope.launch {
                val ttsRes = fetchGeminiTtsAudio(apiKey, text, voiceProfile)
                if (ttsRes.pcmBytes != null && ttsRes.pcmBytes.isNotEmpty()) {
                    activeEngineSummary = "Gemini আসল AI কণ্ঠ ($voiceProfile) ✓"
                    withContext(Dispatchers.Main) { onStart() }
                    playPcmMono(ttsRes.pcmBytes, ttsRes.sampleRate)
                    withContext(Dispatchers.Main) { onDone() }
                } else {
                    withContext(Dispatchers.Main) {
                        speakWithAndroidTts(text, ttsRes.errorReason, onStart, onDone)
                    }
                }
            }
            return
        }

        speakWithAndroidTts(text, null, onStart, onDone)
    }

    private fun speakWithAndroidTts(
        text: String,
        fallbackReason: String?,
        onStart: () -> Unit,
        onDone: () -> Unit
    ) {
        if (!ready) {
            pendingUtterance = Triple(text, onStart, onDone)
            return
        }
        applyVoiceSelection()
        if (!fallbackReason.isNullOrBlank()) {
            activeEngineSummary = "$activeEngineSummary · ($fallbackReason)"
        }
        tts.setPitch(pitchForProfile())
        tts.setSpeechRate(rateForProfile())

        val utteranceId = UUID.randomUUID().toString()
        var settled = false
        var safetyRunnable: Runnable? = null
        val finishOnce: () -> Unit = {
            if (!settled) {
                settled = true
                safetyRunnable?.let { mainHandler.removeCallbacks(it) }
                onDone()
            }
        }
        val safeRate = rateForProfile().coerceAtLeast(0.7f)
        val watchdogMs = (text.length * 160f / safeRate).toLong().coerceAtLeast(5000L)
        safetyRunnable = Runnable { finishOnce() }
        mainHandler.postDelayed(safetyRunnable, watchdogMs)

        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {
                if (id == utteranceId) {
                    mainHandler.post { onStart() }
                }
            }

            override fun onDone(id: String?) {
                if (id == utteranceId) {
                    mainHandler.post { finishOnce() }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId) {
                    mainHandler.post { finishOnce() }
                }
            }
        })
        val res = runCatching {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)
        if (res == TextToSpeech.ERROR) {
            mainHandler.post { finishOnce() }
        }
    }

    private data class TtsAudioResult(
        val pcmBytes: ByteArray?,
        val sampleRate: Int = 24000,
        val errorReason: String? = null
    )

    private fun fetchGeminiTtsAudio(apiKey: String, rawText: String, rawProfile: String): TtsAudioResult {
        val profile = normalizeFemaleProfile(rawProfile)
        val cleanText = rawText.replace(Regex("[✓✕•]"), " ").trim().take(420)
        if (cleanText.isBlank()) return TtsAudioResult(null, errorReason = "খালি লেখা")

        val cacheKey = "$profile|$cleanText"
        val cachedHit = synchronized(ttsCache) { ttsCache[cacheKey] }
        if (cachedHit != null && cachedHit.first.isNotEmpty()) {
            return TtsAudioResult(cachedHit.first, cachedHit.second, null)
        }

        val styleHint = when (profile) {
            "Leda" -> "Youthful, energetic young Bangladeshi woman speaking cheerfully in natural Bengali"
            "Zephyr" -> "Bright, crystal-clear young Bangladeshi woman speaking warmly in Bengali"
            "Aoede" -> "Breezy, gentle, relaxed young Bangladeshi woman speaking naturally in Bengali"
            else -> "Warm, sweet young Bangladeshi woman speaking expressively in natural Bengali"
        }

        fun buildTtsBody(includeSpeechMetadata: Boolean) = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", cleanText)
                            if (includeSpeechMetadata) {
                                put("speechMetadata", buildJsonObject {
                                    put("style", styleHint)
                                })
                            }
                        })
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
        }.toString()

        val bodyWithStyle = buildTtsBody(includeSpeechMetadata = true)
        val bodyPlain = buildTtsBody(includeSpeechMetadata = false)

        val ttsModels = listOf(
            "gemini-3.8-flash-lite-tts" to true,
            "gemini-3.8-flash-tts" to true,
            "gemini-3.1-flash-tts-preview" to false,
            "gemini-2.5-flash-preview-tts" to false
        )
        var lastErr = "AI ভয়েস অনুপলব্ধ"

        for ((ttsModel, supportsMetadata) in ttsModels) {
            val payload = if (supportsMetadata) bodyWithStyle else bodyPlain
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$ttsModel:generateContent")
                .addHeader("x-goog-api-key", apiKey)
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            var abortImmediate = false
            val attemptResult: TtsAudioResult? = try {
                httpClient.newCall(request).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        lastErr = when (resp.code) {
                            429 -> {
                                ttsQuotaCooldownUntilMs = System.currentTimeMillis() + 30 * 60_000L
                                abortImmediate = true
                                "AI TTS কোটা পূর্ণ (429)"
                            }
                            401, 403 -> {
                                abortImmediate = true
                                "API Key ভয়েস অনুমতি নেই"
                            }
                            else -> "AI TTS HTTP ${resp.code}"
                        }
                        return@use null
                    }
                    val obj = json.parseToJsonElement(raw).jsonObject
                    val b64 = obj["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("content")?.jsonObject
                        ?.get("parts")?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("inlineData")?.jsonObject
                        ?.get("data")?.jsonPrimitive?.contentOrNull
                    if (!b64.isNullOrBlank()) {
                        val decoded = Base64.decode(b64, Base64.DEFAULT)
                        val (pcm, rate) = extractPcmAndSampleRate(decoded)
                        if (pcm.isNotEmpty() && pcm.size <= 1_200_000) {
                            synchronized(ttsCache) { ttsCache[cacheKey] = pcm to rate }
                        }
                        TtsAudioResult(pcm, rate, null)
                    } else {
                        null
                    }
                }
            } catch (_: Exception) {
                lastErr = "অফলাইন/নেটওয়ার্ক ত্রুটি"
                null
            }
            if (attemptResult != null) return attemptResult
            if (abortImmediate) return TtsAudioResult(null, errorReason = lastErr)
        }
        return TtsAudioResult(null, errorReason = lastErr)
    }

    private fun extractPcmAndSampleRate(bytes: ByteArray): Pair<ByteArray, Int> {
        if (bytes.size > 44 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
        ) {
            val sampleRate = readIntLe(bytes, 24).takeIf { it in 8000..48000 } ?: 24000
            var offset = 12
            while (offset + 8 <= bytes.size) {
                val id = String(bytes, offset, 4, Charsets.US_ASCII)
                val size = readIntLe(bytes, offset + 4)
                val dataStart = offset + 8
                if (id == "data" && size > 0 && dataStart < bytes.size) {
                    val dataEnd = minOf(dataStart + size, bytes.size)
                    return bytes.copyOfRange(dataStart, dataEnd) to sampleRate
                }
                if (size < 0) break
                offset = dataStart + size + (size and 1)
            }
            return bytes.copyOfRange(44, bytes.size) to sampleRate
        }
        return bytes to 24000
    }

    private fun readIntLe(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun playPcmMono(pcmBytes: ByteArray, sampleRate: Int) {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = runCatching {
            AudioTrack.Builder()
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
        }.getOrNull() ?: return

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

    companion object {
        val FEMALE_PROFILES = setOf("Kore", "Leda", "Zephyr", "Aoede")
    }
}
