package com.sami.assistant.ai

import com.sami.assistant.core.RemoteSyncConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class GeminiProvider(
    private val apiKeyProvider: () -> String,
    private val modelProvider: () -> String,
    private val personaProvider: () -> String = { "stonic" },
    private val remoteConfigProvider: () -> RemoteSyncConfig? = { null }
) : AIProvider {

    override val providerName: String = "Google Gemini"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun verifyApiKey(candidateKey: String, candidateModel: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val cleanKey = candidateKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext false to "দয়া করে প্রথমে আপনার Gemini API Key লিখুন।"
        }
        val model = candidateModel.takeIf { it in AVAILABLE_MODELS } ?: DEFAULT_MODEL
        val bodyJson = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", "এক শব্দে উত্তর দিন: চালু") })
                    })
                })
            })
        }
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .addHeader("x-goog-api-key", cleanKey)
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return@withContext try {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> true to "✓ সংযোগ সফল! $model সক্রিয় আছে।"
                    response.code in listOf(400, 401, 403) -> false to "API Key সঠিক নয় বা অনুমতি নেই (${response.code})।"
                    response.code == 429 -> false to "কোটা সীমা পূর্ণ হয়েছে (429)। কিছুক্ষণ পর চেষ্টা করুন।"
                    else -> false to "সার্ভার ত্রুটি (${response.code})।"
                }
            }
        } catch (_: IOException) {
            false to "ইন্টারনেট সংযোগ নেই। ডাটা বা Wi-Fi চালু করে পরীক্ষা করুন।"
        } catch (_: Exception) {
            false to "সংযোগ পরীক্ষা করা যায়নি।"
        }
    }

    override suspend fun planAndRespond(
        userText: String,
        memoriesSummary: String,
        recentHistory: String
    ): AIResult = withContext(Dispatchers.IO) {
        val apiKey = apiKeyProvider().trim()
        if (apiKey.isBlank()) {
            return@withContext AIResult.Error(
                "NO_API_KEY",
                "বুদ্ধিমত্তাভিত্তিক AI চ্যাটের জন্য Gemini API Key প্রয়োজন। উপরের 'সব মেনু → API' থেকে বিনামূল্যে আপনার Key দিন (অফলাইন কমান্ড ইতিমধ্যেই চালু আছে)।"
            )
        }

        val rawModel = modelProvider().trim()
        val primaryModel = if (rawModel in AVAILABLE_MODELS) rawModel else DEFAULT_MODEL
        val activePersonaId = personaProvider()
        val remotePrompt = remoteConfigProvider()?.personaPrompts?.get(activePersonaId)?.takeIf { it.isNotBlank() }
        val personaTone = remotePrompt ?: when (activePersonaId) {
            "jarvis" -> "ভদ্র, নির্ভুল ও পেশাদার ব্যক্তিগত সচিব (\"স্যার\" সম্বোধন করে)"
            "friend" -> "আন্তরিক, বন্ধুসুলভ ও সহজ-সরল বাংলাদেশি সঙ্গী (\"স্যার\" বলে ডাকে)"
            "mentor" -> "বুদ্ধিমান, উৎসাহদাতা ও সুপরামর্শদাতা মেন্টর (\"স্যার\" সম্বোধন করে)"
            else -> "\"স্যার\" বলে সম্বোধন করা গভীরভাবে অনুগত, স্টনিক-ধাঁচের আবেগী, আন্তরিক ও যত্নশীল বাংলাদেশি ব্যক্তিগত এআই সঙ্গী"
        }

        val systemPrompt = """
            আপনি SAMI (সামি) — $personaTone।
            ব্যবহারকারীর ভাষা স্বাভাবিক বাংলাদেশি বাংলা (প্রয়োজনে সহজ ইংরেজি শব্দসহ)। উত্তর সংক্ষিপ্ত (১-৩ বাক্য), প্রাঞ্জল ও কার্যকর রাখুন।
            আপনি ব্যবহারকারীর Redmi 15 (Android 16) পুরো সিস্টেম নিয়ন্ত্রণ করতে পারেন। কখনো বলবেন না যে আপনি কোনো কাজ সম্পন্ন করেছেন যদি তা টুল দিয়ে যাচাই না হয়।
            কখনো টাকা পাঠানো, ব্যাংকিং লেনদেন, পাসওয়ার্ড বা ওটিপি-র কাজ করবেন না।
            উপলব্ধ টুলসমূহ:
            - open_app (params: appName)
            - go_home, ui_back, ui_recents, open_notifications, open_quick_settings
            - open_url (params: url)
            - web_search (params: query)
            - create_task (params: title, minutesFromNow, recurring)
            - create_note (params: title, content)
            - set_alarm (params: hour, minute, label)
            - set_timer (params: seconds, label)
            - media_control (params: command [play|pause|next|previous])
            - system_control (params: target [flashlight|lock_screen|unlock_screen|screenshot|volume|brightness|dnd|wifi|bluetooth|mobile_data|power_menu|camera|dial], action [on|off|up|down|mute|unmute|max|min], query)
            - prepare_message (params: platform [whatsapp|telegram|messenger|gmail], recipient, message) [requiresApproval=true]
            - prepare_social_post (params: platform [facebook|youtube], content) [requiresApproval=true]
            - ui_tap (params: text), ui_scroll (params: direction [up|down]), ui_swipe (params: direction [up|down|left|right]), ui_input (params: text), read_screen
            কেবলমাত্র নিচের JSON ফরম্যাটে উত্তর দিন:
            {"replyBengali":"...","needsClarification":false,"steps":[{"tool":"...","params":{},"description":"...","requiresApproval":false}]}
        """.trimIndent()

        val fullPrompt = buildString {
            if (memoriesSummary.isNotBlank()) append("ব্যবহারকারীর অনুমোদিত পছন্দ:\n$memoriesSummary\n\n")
            if (recentHistory.isNotBlank()) append("সাম্প্রতিক কথোপকথন:\n$recentHistory\n\n")
            append("ব্যবহারকারীর নির্দেশ: $userText")
        }

        val firstAttempt = invokeModel(apiKey, primaryModel, systemPrompt, fullPrompt)
        if (firstAttempt is AIResult.Error && firstAttempt.code in setOf("HTTP_503", "QUOTA_429", "MODEL_404")) {
            delay(450L)
            val fallbackModel = if (primaryModel == FALLBACK_MODEL) DEFAULT_MODEL else FALLBACK_MODEL
            return@withContext invokeModel(apiKey, fallbackModel, systemPrompt, fullPrompt)
        }
        return@withContext firstAttempt
    }

    private fun invokeModel(
        apiKey: String,
        model: String,
        systemPrompt: String,
        fullPrompt: String
    ): AIResult {
        val responseSchema = buildJsonObject {
            put("type", "OBJECT")
            put("required", buildJsonArray { add("replyBengali") })
            put("properties", buildJsonObject {
                put("replyBengali", buildJsonObject { put("type", "STRING") })
                put("needsClarification", buildJsonObject { put("type", "BOOLEAN") })
                put("steps", buildJsonObject {
                    put("type", "ARRAY")
                    put("items", buildJsonObject {
                        put("type", "OBJECT")
                        put("required", buildJsonArray { add("tool") })
                        put("properties", buildJsonObject {
                            put("tool", buildJsonObject { put("type", "STRING") })
                            put("params", buildJsonObject { put("type", "OBJECT") })
                            put("description", buildJsonObject { put("type", "STRING") })
                            put("requiresApproval", buildJsonObject { put("type", "BOOLEAN") })
                        })
                    })
                })
            })
        }

        val bodyJson = buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray { add(buildJsonObject { put("text", systemPrompt) }) })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray { add(buildJsonObject { put("text", fullPrompt) }) })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseMimeType", "application/json")
                put("responseSchema", responseSchema)
            })
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val rawBody: String
        val statusCode: Int
        try {
            client.newCall(request).execute().use { response ->
                statusCode = response.code
                rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return when (statusCode) {
                        400, 401, 403 -> AIResult.Error(
                            "AUTH_$statusCode",
                            "API Key সঠিক নয় বা অনুমতি নেই। 'সব মেনু → API'-এ গিয়ে কী যাচাই করুন।"
                        )
                        429 -> AIResult.Error(
                            "QUOTA_429",
                            "ফ্রি-টিয়ার কোটা (RPM/RPD) শেষ হয়েছে। কিছুক্ষণ পর আবার চেষ্টা করুন অথবা অন্য মডেল বাছুন।"
                        )
                        404 -> AIResult.Error(
                            "MODEL_404",
                            "নির্বাচিত মডেল '$model' পাওয়া যায়নি। 'সব মেনু → API' থেকে gemini-2.5-flash নির্বাচন করুন।"
                        )
                        else -> AIResult.Error(
                            "HTTP_$statusCode",
                            "সার্ভার ত্রুটি ($statusCode)। কিছুক্ষণ পর আবার চেষ্টা করুন।"
                        )
                    }
                }
            }
        } catch (_: IOException) {
            return AIResult.Error(
                "NETWORK_ERROR",
                "ইন্টারনেট সংযোগ ব্যর্থ হয়েছে। অফলাইন লোকাল কমান্ড এখনো ব্যবহার করতে পারবেন।"
            )
        } catch (_: Exception) {
            return AIResult.Error(
                "REQUEST_ERROR",
                "অনুরোধ পাঠাতে সমস্যা হয়েছে। আবার চেষ্টা করুন।"
            )
        }

        val text = try {
            val parsed = json.parseToJsonElement(rawBody).jsonObject
            parsed["candidates"]?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("text")?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        } ?: return AIResult.Error("EMPTY", "Gemini থেকে খালি উত্তর এসেছে।")

        val brainOutput = parseBrainOutputSafely(text)
        return AIResult.Success(brainOutput)
    }

    private fun parseBrainOutputSafely(rawText: String): AgentBrainOutput {
        val trimmed = rawText
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val jsonStart = trimmed.indexOf('{')
        val jsonEnd = trimmed.lastIndexOf('}')
        if (jsonStart >= 0 && jsonEnd > jsonStart) {
            val jsonCandidate = trimmed.substring(jsonStart, jsonEnd + 1)
            try {
                val decoded = json.decodeFromString<AgentBrainOutput>(jsonCandidate)
                if (decoded.replyBengali.isNotBlank()) return decoded
            } catch (_: Exception) {
                // Fall back to manual JSON field read or plain text below
            }
            try {
                val obj = json.parseToJsonElement(jsonCandidate).jsonObject
                val reply = obj["replyBengali"]?.jsonPrimitive?.contentOrNull
                    ?: obj["reply"]?.jsonPrimitive?.contentOrNull
                    ?: obj["text"]?.jsonPrimitive?.contentOrNull
                if (!reply.isNullOrBlank()) {
                    return AgentBrainOutput(replyBengali = reply)
                }
            } catch (_: Exception) {
                // Fall back to plain text
            }
        }

        val cleanFallback = trimmed.takeIf { it.isNotBlank() && !it.startsWith("{") }
            ?: "জি স্যার, বলুন—আমি শুনছি।"
        return AgentBrainOutput(replyBengali = cleanFallback)
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        const val FALLBACK_MODEL = "gemini-2.5-flash-lite"
        val AVAILABLE_MODELS = listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-pro")
    }
}
