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

    private fun normalizeKey(raw: String): String =
        raw.replace(Regex("\\s+"), "").trim()

    private fun extractGoogleErrorMessage(rawBody: String): String {
        return runCatching {
            json.parseToJsonElement(rawBody).jsonObject["error"]?.jsonObject
                ?.get("message")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        }.getOrDefault("")
    }

    private fun resolveModels(): List<String> {
        val remote = remoteConfigProvider()?.availableModels.orEmpty()
            .filter {
                it.startsWith("gemini-") &&
                    !it.startsWith("gemini-1.5-") &&
                    !it.startsWith("gemini-2.0-") &&
                    !it.startsWith("gemini-2.5-")
            }
        return (remote + AVAILABLE_MODELS).distinct()
    }

    private fun formatApiErrorBengali(statusCode: Int, model: String, googleMsg: String): String {
        val lower = googleMsg.lowercase()
        return when {
            lower.contains("api key not valid") || lower.contains("api_key_invalid") ->
                "API Key-টি সঠিক নয়। Google AI Studio (aistudio.google.com/apikey) থেকে সম্পূর্ণ Key কপি করে দিন।"
            lower.contains("location is not supported") ->
                "আপনার বর্তমান নেটওয়ার্ক লোকেশন থেকে Gemini API সমর্থিত নয়।"
            lower.contains("referer") || lower.contains("restricted") || lower.contains("permission") || statusCode == 403 ->
                "এই API Key-তে সীমাবদ্ধতা (Restriction) দেওয়া আছে বা Generative Language API চালু নেই।"
            statusCode == 429 || lower.contains("quota") || lower.contains("resource_exhausted") ->
                "ফ্রি-টিয়ার কোটা পূর্ণ হয়েছে (429)। কিছুক্ষণ পর চেষ্টা করুন অথবা gemini-3.5-flash-lite নির্বাচন করুন।"
            statusCode == 404 ->
                "নির্বাচিত মডেল '$model' সক্রিয় নয়। অনুগ্রহ করে gemini-4-hydrogen বা gemini-3.5-flash-lite নির্বাচন করুন।"
            googleMsg.isNotBlank() ->
                "ত্রুটি ($statusCode): ${googleMsg.take(120)}"
            else ->
                "সার্ভার ত্রুটি ($statusCode)। কিছুক্ষণ পর আবার চেষ্টা করুন।"
        }
    }

    data class ApiVerifyResult(
        val ok: Boolean,
        val message: String,
        val workingModel: String
    )

    suspend fun verifyApiKey(candidateKey: String, candidateModel: String): ApiVerifyResult = withContext(Dispatchers.IO) {
        val cleanKey = normalizeKey(candidateKey)
        if (cleanKey.isBlank()) {
            return@withContext ApiVerifyResult(false, "দয়া করে প্রথমে আপনার Gemini API Key লিখুন।", candidateModel)
        }
        val models = resolveModels()
        val preferred = candidateModel.takeIf { it in models } ?: DEFAULT_MODEL
        val firstTry = pingModel(cleanKey, preferred)
        if (firstTry.first) {
            return@withContext ApiVerifyResult(true, firstTry.second, preferred)
        }
        // Do not retry other models if the API key itself is invalid or offline
        if (firstTry.second.contains("API Key-টি সঠিক নয়") || firstTry.second.contains("ইন্টারনেট সংযোগ নেই")) {
            return@withContext ApiVerifyResult(false, firstTry.second, preferred)
        }

        for (alt in models) {
            if (alt == preferred) continue
            val retry = pingModel(cleanKey, alt)
            if (retry.first) {
                return@withContext ApiVerifyResult(
                    true,
                    "✓ সংযোগ সফল! স্বয়ংক্রিয়ভাবে $alt সক্রিয় করা হয়েছে।",
                    alt
                )
            }
        }
        return@withContext ApiVerifyResult(false, firstTry.second, preferred)
    }

    private fun pingModel(cleanKey: String, model: String): Pair<Boolean, String> {
        val bodyJson = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", "হ্যালো") })
                    })
                })
            })
        }
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .addHeader("x-goog-api-key", cleanKey)
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    true to "✓ সংযোগ সফল! $model সক্রিয় আছে।"
                } else {
                    val googleMsg = extractGoogleErrorMessage(raw)
                    false to formatApiErrorBengali(response.code, model, googleMsg)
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
        val apiKey = normalizeKey(apiKeyProvider())
        if (apiKey.isBlank()) {
            return@withContext AIResult.Error(
                "NO_API_KEY",
                "বুদ্ধিমত্তাভিত্তিক AI চ্যাটের জন্য Gemini API Key প্রয়োজন। উপরের 'সব মেনু → API' থেকে বিনামূল্যে আপনার Key দিন (অফলাইন কমান্ড ইতিমধ্যেই চালু আছে)।"
            )
        }

        val models = resolveModels()
        val rawModel = modelProvider().trim()
        val primaryModel = if (rawModel in models) rawModel else DEFAULT_MODEL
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
            আপনি ব্যবহারকারীর Redmi 15 (Android 16) পুরো সিস্টেম নিয়ন্ত্রণ করতে পারেন। কখনো কেবল পপআপ খুলে থেমে থাকবেন না—সম্পূর্ণ কাজ শেষ করার জন্য সঠিক টুল বা ধাপগুলো দিন। কখনো দাবি করবেন না যে কাজ শেষ হয়েছে যদি না টুল সফল হয়।
            কখনো টাকা পাঠানো, ব্যাংকিং লেনদেন, পাসওয়ার্ড বা ওটিপি-র কাজ করবেন না।
            উপলব্ধ টুলসমূহ:
            - open_app (params: appName)
            - read_notifications (কী কী নোটিফিকেশন/মেসেজ এসেছে তা সরাসরি পড়ে শোনায়; ব্যবহারকারী নোটিফিকেশন দেখতে/জানতে চাইলে অবশ্যই এটি ব্যবহার করুন, শুধু open_notifications নয়)
            - clear_notifications (সব নোটিফিকেশন মুছে ফেলে)
            - go_home, ui_back, ui_recents, open_notifications, open_quick_settings
            - open_url (params: url)
            - web_search (params: query)
            - create_task (params: title, minutesFromNow, recurring)
            - create_note (params: title, content)
            - set_alarm (params: hour [0-23], minute [0-59], label — স্বয়ংক্রিয়ভাবে ব্যাকগ্রাউন্ডে অ্যালার্ম সেট করে)
            - set_timer (params: seconds, label)
            - media_control (params: command [play|pause|next|previous])
            - system_control (params: target [flashlight|lock_screen|unlock_screen|screenshot|volume|brightness|dnd|wifi|bluetooth|mobile_data|power_menu|camera|dial], action [on|off|up|down|mute|unmute|max|min], query)
            - prepare_message (params: platform [whatsapp|telegram|messenger|gmail], recipient, message — প্রেরণের আসল বার্তাটি অবশ্যই message কী-তে লিখুন) [requiresApproval=true]
            - prepare_social_post (params: platform [facebook|youtube], content — পোস্টের আসল লেখাটি অবশ্যই content কী-তে লিখুন) [requiresApproval=true]
            - ui_tap (params: text), ui_scroll (params: direction [up|down]), ui_swipe (params: direction [up|down|left|right]), ui_input (params: text), read_screen
            কেবলমাত্র নিচের JSON ফরম্যাটে উত্তর দিন:
            {"replyBengali":"...","needsClarification":false,"steps":[{"tool":"...","params":{},"description":"...","requiresApproval":false}]}
        """.trimIndent()

        val fullPrompt = buildString {
            if (memoriesSummary.isNotBlank()) append("ব্যবহারকারীর অনুমোদিত পছন্দ:\n$memoriesSummary\n\n")
            if (recentHistory.isNotBlank()) append("সাম্প্রতিক কথোপকথন:\n$recentHistory\n\n")
            append("ব্যবহারকারীর নির্দেশ: $userText")
        }

        val firstAttempt = invokeModel(apiKey, primaryModel, systemPrompt, fullPrompt, useSchema = true)
        if (firstAttempt is AIResult.Success) return@withContext firstAttempt
        if (firstAttempt is AIResult.Error && firstAttempt.code == "SCHEMA_400") {
            val noSchema = invokeModel(apiKey, primaryModel, systemPrompt, fullPrompt, useSchema = false)
            if (noSchema is AIResult.Success) return@withContext noSchema
        }
        if (firstAttempt is AIResult.Error && firstAttempt.code in setOf("HTTP_503", "QUOTA_429", "MODEL_404")) {
            for (altModel in models) {
                if (altModel == primaryModel) continue
                delay(350L)
                val altRes = invokeModel(apiKey, altModel, systemPrompt, fullPrompt, useSchema = true)
                if (altRes is AIResult.Success) return@withContext altRes
                if (altRes is AIResult.Error && altRes.code == "SCHEMA_400") {
                    val altNoSchema = invokeModel(apiKey, altModel, systemPrompt, fullPrompt, useSchema = false)
                    if (altNoSchema is AIResult.Success) return@withContext altNoSchema
                }
            }
        }
        return@withContext firstAttempt
    }

    private fun invokeModel(
        apiKey: String,
        model: String,
        systemPrompt: String,
        fullPrompt: String,
        useSchema: Boolean
    ): AIResult {
        val paramKeys = listOf(
            "appName", "url", "query", "title", "content",
            "minutesFromNow", "recurring", "hour", "minute", "label",
            "seconds", "command", "target", "action",
            "platform", "recipient", "message", "text", "direction"
        )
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
                            put("params", buildJsonObject {
                                put("type", "OBJECT")
                                put("properties", buildJsonObject {
                                    paramKeys.forEach { k ->
                                        put(k, buildJsonObject { put("type", "STRING") })
                                    }
                                })
                            })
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
                if (useSchema) {
                    put("responseSchema", responseSchema)
                }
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
                    val googleMsg = extractGoogleErrorMessage(rawBody)
                    if (statusCode == 400 && useSchema && googleMsg.lowercase().contains("schema")) {
                        return AIResult.Error("SCHEMA_400", googleMsg)
                    }
                    val code = when (statusCode) {
                        401, 403 -> "AUTH_$statusCode"
                        429 -> "QUOTA_429"
                        404 -> "MODEL_404"
                        else -> "HTTP_$statusCode"
                    }
                    return AIResult.Error(code, formatApiErrorBengali(statusCode, model, googleMsg))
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
            val parts = parsed["candidates"]?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray
                .orEmpty()
            parts.mapNotNull { partEl ->
                val obj = partEl.jsonObject
                val isThought = obj["thought"]?.jsonPrimitive?.booleanOrNull == true
                if (isThought) null else obj["text"]?.jsonPrimitive?.contentOrNull
            }.joinToString("").takeIf { it.isNotBlank() }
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
        const val DEFAULT_MODEL = "gemini-4-hydrogen"
        const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        val AVAILABLE_MODELS = listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite")
    }
}
