package com.sami.assistant.ai

import com.sami.assistant.core.BengaliDateTime
import com.sami.assistant.core.SecurityPolicy
import kotlin.math.roundToLong

object LocalCommandRouter {

    sealed class LocalMatch {
        data class DirectReply(val text: String, val stopVoice: Boolean = false) : LocalMatch()
        data class Plan(val output: AgentBrainOutput) : LocalMatch()
        data object DelegateToAI : LocalMatch()
    }

    private val bengaliDigits = listOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')

    private fun toBengaliDigits(value: Number): String =
        value.toString().map { ch ->
            val d = ch.digitToIntOrNull()
            if (d != null && d in 0..9) bengaliDigits[d] else ch
        }.joinToString("")

    private fun toAsciiDigits(raw: String): String =
        raw.map { ch ->
            val idx = bengaliDigits.indexOf(ch)
            if (idx >= 0) ('0'.code + idx).toChar() else ch
        }.joinToString("")

    private fun stripWakeWord(input: String): Pair<Boolean, String> {
        val trimmed = input.trim()
        val match = Regex("""^(সামি|শামি|সামী|sami)(?:[\s,।:]+(.*))?$""", RegexOption.IGNORE_CASE).find(trimmed)
            ?: return false to trimmed
        val rest = match.groupValues.getOrNull(2)?.trim().orEmpty()
        return true to rest
    }

    private fun extractPlatform(effLower: String): String = when {
        effLower.contains("হোয়াটসঅ্যাপ") || effLower.contains("হোয়াটসঅ্যাপ") || effLower.contains("whatsapp") -> "whatsapp"
        effLower.contains("মেসেঞ্জার") || effLower.contains("messenger") -> "messenger"
        effLower.contains("ফেসবুক") || effLower.contains("facebook") -> "facebook"
        effLower.contains("টেলিগ্রাম") || effLower.contains("telegram") -> "telegram"
        effLower.contains("জিমেইল") || effLower.contains("gmail") -> "gmail"
        effLower.contains("এসএমএস") || effLower.contains("sms") -> "sms"
        else -> ""
    }

    fun route(rawInput: String, persona: String = "stonic"): LocalMatch {
        val text = rawInput.trim()
        val lower = text.lowercase()

        if (text.isBlank()) return LocalMatch.DirectReply("কিছু শোনা যায়নি স্যার, আবার বলুন।")

        if (lower.contains("hey sami") || lower.contains("হেই সামি")) {
            return LocalMatch.DirectReply("স্যার, শুধু \"সামি\" বলে ডাকুন।")
        }

        if (SecurityPolicy.isProhibitedFinancialRequest(text)) {
            return LocalMatch.DirectReply(
                "টাকা পাঠানো বা ব্যাংকিং কাজ নিরাপত্তার স্বার্থে সামি করে না স্যার।"
            )
        }

        if (SecurityPolicy.containsProhibitedSecret(text)) {
            return LocalMatch.DirectReply(
                "ওটিপি বা পাসওয়ার্ড সামি সংরক্ষণ বা শেয়ার করে না, স্যার।"
            )
        }

        if (lower in setOf("সামি", "শামি", "সামী", "sami")) {
            val wakeReply = when (persona) {
                "jarvis" -> "শুনছি স্যার, কী কাজ করতে হবে বলুন।"
                "friend" -> "শুনছি স্যার, বলুন কী নিয়ে কথা বলবেন?"
                "mentor" -> "বলুন স্যার, কী বিষয়ে আলোচনা বা কাজ করবেন?"
                else -> "শুনছি স্যার, বলুন কী করতে হবে।"
            }
            return LocalMatch.DirectReply(wakeReply)
        }

        val (hadWakeWord, remainder) = stripWakeWord(text)
        val effective = if (hadWakeWord && remainder.isNotEmpty()) remainder else text
        val effLower = effective.lowercase()

        if (effLower in setOf("থামো", "চুপ", "চুপ করো", "বন্ধ করো", "stop", "cancel", "জরুরি থামো")) {
            return LocalMatch.DirectReply("থামলাম স্যার।", stopVoice = true)
        }

        val hasCommandVerbOrPlatform = effLower.contains("হোয়াটসঅ্যাপ") || effLower.contains("হোয়াটসঅ্যাপ") || effLower.contains("whatsapp") ||
            effLower.contains("মেসেঞ্জার") || effLower.contains("messenger") ||
            effLower.contains("ফেসবুক") || effLower.contains("facebook") ||
            effLower.contains("টেলিগ্রাম") || effLower.contains("telegram") ||
            effLower.contains("এসএমএস") || effLower.contains("sms") ||
            effLower.contains("পাঠাও") || effLower.contains("পোস্ট") || effLower.contains("কল") ||
            effLower.contains("ফোন") || effLower.contains("নোট") || effLower.contains("রিমাইন্ডার")

        // Concise, realistic offline replies (no empty 'জি/হ্যাঁ' filler)
        if (!hasCommandVerbOrPlatform) {
            when {
                effLower.contains("আসসালামু") || effLower == "সালাম" || effLower in setOf("হ্যালো", "হাই", "hello", "hi") ->
                    return LocalMatch.DirectReply("ওয়ালাইকুমুস সালাম, স্যার। কী বিষয় বলুন।")
                effLower.contains("শুভ সকাল") || effLower == "good morning" ->
                    return LocalMatch.DirectReply("শুভ সকাল, স্যার। আজ কী কাজ আছে বলুন।")
                effLower.contains("শুভ দুপুর") || effLower.contains("শুভ বিকাল") || effLower.contains("শুভ সন্ধ্যা") ->
                    return LocalMatch.DirectReply("শুভেচ্ছা, স্যার। কী বিষয়ে সাহায্য লাগবে বলুন।")
                effLower.contains("শুভ রাত্রি") || effLower == "good night" || effLower in setOf("বিদায়", "বাই", "bye") ->
                    return LocalMatch.DirectReply("বিশ্রাম নিন, স্যার। দরকার হলে ডাকবেন।")
                effLower.contains("শুনতে পাচ্ছ") || effLower == "আছো" || effLower == "আছো?" ->
                    return LocalMatch.DirectReply("শুনছি স্যার, স্পষ্ট বলুন কী প্রয়োজন।")
                effLower.contains("কি করো") || effLower.contains("কী করছ") || effLower.contains("কি করছ") ->
                    return LocalMatch.DirectReply("সিস্টেম চালু আছে, স্যার—আপনার কাজের নির্দেশ বা প্রশ্নের অপেক্ষায় আছি।")
                effLower.contains("কেমন আছ") || effLower.contains("কি অবস্থা") || effLower.contains("কী অবস্থা") ->
                    return LocalMatch.DirectReply("আমি সক্রিয় ও প্রস্তুত আছি, স্যার। কী কাজ বা প্রশ্ন আছে বলুন।")
                effLower.contains("তুমি কে") || effLower.contains("তোমার নাম") || effLower == "who are you" ->
                    return LocalMatch.DirectReply("আমি সামি, স্যার—আপনার Redmi 15 ফোনের ব্যক্তিগত এআই সহকারী।")
                effLower.contains("ধন্যবাদ") || effLower.contains("থ্যাংক") || effLower == "thanks" || effLower == "thank you" ->
                    return LocalMatch.DirectReply("স্বাগতম স্যার। আর কোনো কাজ থাকলে বলুন।")
                effLower.contains("কী কী করতে পার") || effLower.contains("কি কি করতে পার") || effLower.contains("কী কী পার") || effLower == "help" || effLower == "সাহায্য" ->
                    return LocalMatch.DirectReply(
                        "স্যার, কল, হোয়াটসঅ্যাপ, মেসেঞ্জার, ফেসবুক, এসএমএস, নোটিফিকেশন পড়া, অ্যালার্ম, অ্যাপ খোলা ও সিস্টেম কন্ট্রোল সরাসরি করতে পারি; তবে টাকা লেনদেন বা ওটিপি-পাসওয়ার্ডের কাজ করি না।"
                    )
            }

            if (effLower.contains("সময়") || effLower.contains("সময়") || effLower.contains("কয়টা বাজে") || effLower.contains("তারিখ") || effLower.contains("কী বার") || effLower.contains("কি বার") || effLower == "time" || effLower == "date" || effLower == "today") {
                return LocalMatch.DirectReply("স্যার, এখন ${BengaliDateTime.formatNow()}।")
            }
        }

        if (effLower in setOf("কল দাও", "কল করো", "ফোন দাও", "ফোন করো", "ডায়ালার", "ডায়ালার খোলো")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "ডায়ালার খুলছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "call", "query" to ""),
                            description = "ডায়ালার খোলা"
                        )
                    )
                )
            )
        }

        // Direct Social Greeting / Message Draft (zero approval popup)
        if (
            (effLower.contains("খসড়া") || effLower.contains("খসড়া") || effLower.contains("শুভেচ্ছা") || effLower.contains("draft")) &&
            (effLower.contains("হোয়াটসঅ্যাপ") || effLower.contains("হোয়াটসঅ্যাপ") || effLower.contains("whatsapp") ||
                effLower.contains("মেসেঞ্জার") || effLower.contains("messenger") ||
                effLower.contains("টেলিগ্রাম") || effLower.contains("telegram") ||
                effLower.contains("জিমেইল") || effLower.contains("gmail"))
        ) {
            val platform = extractPlatform(effLower).ifBlank { "whatsapp" }
            val draftText = "আসসালামু আলাইকুম! কেমন আছেন? আশা করি ভালো আছেন।"
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "$platform-এ শুভেচ্ছা পাঠাচ্ছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "prepare_message",
                            params = mapOf(
                                "platform" to platform,
                                "recipient" to "",
                                "message" to draftText
                            ),
                            description = "$platform-এ বার্তা পাঠানো",
                            requiresApproval = false
                        )
                    )
                )
            )
        }

        if (effLower.contains("হোম স্ক্রিন") || effLower.contains("home screen") || effLower == "হোম") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "হোম স্ক্রিনে যাচ্ছি।",
                    steps = listOf(PlannedStep(tool = "go_home", description = "হোম স্ক্রিনে ফেরা"))
                )
            )
        }

        // System controls & lock-screen handling BEFORE generic openBn regex
        if (effLower.contains("আনলক") || effLower.contains("লক খোল") || effLower.contains("লক খুল") || effLower.contains("unlock")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "স্ক্রিন আনলক করছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "unlock_screen"),
                            description = "স্ক্রিন আনলক"
                        )
                    )
                )
            )
        }

        if (effLower.contains("স্ক্রিন লক") || effLower.contains("ফোন লক") || effLower == "লক করো" || effLower.contains("lock screen") || effLower == "lock") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "স্ক্রিন লক করছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "lock_screen"),
                            description = "স্ক্রিন লক"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ব্যাক যাও") || effLower.contains("পেছনে যাও") || effLower.contains("আগের পেজ") || effLower == "ব্যাক" || effLower == "go back" || effLower == "back") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "পেছনে যাচ্ছি।",
                    steps = listOf(PlannedStep(tool = "ui_back", description = "ব্যাক"))
                )
            )
        }

        if (effLower.contains("রিসেন্ট") || effLower.contains("recent app")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "রিসেন্ট অ্যাপ খুলছি।",
                    steps = listOf(PlannedStep(tool = "ui_recents", description = "রিসেন্ট অ্যাপ"))
                )
            )
        }

        if (effLower.contains("নোটিফিকেশন মুছ") || effLower.contains("নোটিফিকেশন ক্লিয়ার") || effLower.contains("নটিফিকেশন মুছ") || effLower.contains("clear notification")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "নোটিফিকেশন মুছছি।",
                    steps = listOf(PlannedStep(tool = "clear_notifications", description = "নোটিফিকেশন মোছা"))
                )
            )
        }

        if (effLower.contains("নোটিফিকেশন প্যানেল") || effLower.contains("নটিফিকেশন প্যানেল")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "নোটিফিকেশন প্যানেল খুলছি।",
                    steps = listOf(PlannedStep(tool = "open_notifications", description = "নোটিফিকেশন প্যানেল"))
                )
            )
        }

        // Read notifications / incoming messages (including platform-specific WhatsApp, Messenger, Facebook, SMS)
        val hasReadKeyword = effLower.contains("পড়") || effLower.contains("পড়") || effLower.contains("শোনাও") ||
            effLower.contains("আসছে") || effLower.contains("এসেছে") || effLower.contains("দেখাও") || effLower.contains("read") || effLower.contains("check")
        val hasMsgOrNotifTopic = effLower.contains("নোটিফিকেশন") || effLower.contains("নটিফিকেশন") || effLower.contains("notification") ||
            effLower.contains("মেসেজ") || effLower.contains("বার্তা") || effLower.contains("এসএমএস") || effLower.contains("sms") || effLower.contains("message")
        val isSendIntent = effLower.contains("পাঠাও") || effLower.contains("লেখো") || effLower.contains("লিখো") ||
            effLower.contains("পোস্ট") || effLower.contains("send") || effLower.contains("post")
        if ((effLower.contains("নোটিফিকেশন") || effLower.contains("নটিফিকেশন") || effLower.contains("notification") ||
                (hasReadKeyword && hasMsgOrNotifTopic)) && !isSendIntent
        ) {
            val platform = extractPlatform(effLower)
            val params = if (platform.isNotBlank()) mapOf("platform" to platform) else emptyMap()
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = if (platform.isNotBlank()) "$platform-এর মেসেজ পড়ছি।" else "নোটিফিকেশন পড়ছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "read_notifications",
                            params = params,
                            description = "নোটিফিকেশন ও মেসেজ পড়া"
                        )
                    )
                )
            )
        }

        if (effLower.contains("কুইক সেটিংস") || effLower.contains("কন্ট্রোল সেন্টার") || effLower == "quick settings") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "কুইক সেটিংস খুলছি।",
                    steps = listOf(PlannedStep(tool = "open_quick_settings", description = "কুইক সেটিংস"))
                )
            )
        }

        if (effLower.contains("স্ক্রিনশট") || effLower.contains("screenshot")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "স্ক্রিনশট নিচ্ছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "screenshot"),
                            description = "স্ক্রিনশট"
                        )
                    )
                )
            )
        }

        if (effLower.contains("পাওয়ার মেনু") || effLower.contains("পাওয়ার মেনু") || effLower == "power menu") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "পাওয়ার মেনু খুলছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "power_menu"),
                            description = "পাওয়ার মেনু"
                        )
                    )
                )
            )
        }

        if (effLower.contains("টর্চ") || effLower.contains("ফ্ল্যাশ") || effLower.contains("torch") || effLower.contains("flashlight")) {
            val turnOff = effLower.contains("বন্ধ") || effLower.contains("নেভাও") || effLower.contains("off")
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = if (turnOff) "টর্চ বন্ধ করছি।" else "টর্চ জ্বালাচ্ছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "flashlight", "action" to if (turnOff) "off" else "on"),
                            description = if (turnOff) "টর্চ বন্ধ" else "টর্চ চালু"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ভলিউম") || effLower.contains("সাউন্ড") || effLower.contains("আওয়াজ") || effLower.contains("volume") || effLower == "mute" || effLower.contains("সাইলেন্ট") || effLower.contains("মিউট")) {
            val action = when {
                effLower.contains("মিউট") || effLower.contains("সাইলেন্ট") || effLower.contains("বন্ধ") || effLower == "mute" -> "mute"
                effLower.contains("কমা") || effLower.contains("কম") || effLower.contains("down") -> "down"
                else -> "up"
            }
            val reply = when (action) {
                "mute" -> "সাউন্ড মিউট করছি।"
                "down" -> "ভলিউম কমাচ্ছি।"
                else -> "ভলিউম বাড়াচ্ছি।"
            }
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = reply,
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "volume", "action" to action),
                            description = "ভলিউম ($action)"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ব্রাইটনেস") || effLower.contains("আলো কম") || effLower.contains("আলো বাড়") || effLower.contains("আলো বাড়") || effLower.contains("brightness")) {
            val action = when {
                effLower.contains("ফুল") || effLower.contains("সর্বোচ্চ") || effLower.contains("max") -> "max"
                effLower.contains("কমা") || effLower.contains("কম") || effLower.contains("down") -> "down"
                else -> "up"
            }
            val reply = when (action) {
                "max" -> "ব্রাইটনেস সর্বোচ্চ করছি।"
                "down" -> "ব্রাইটনেস কমাচ্ছি।"
                else -> "ব্রাইটনেস বাড়াচ্ছি।"
            }
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = reply,
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "brightness", "action" to action),
                            description = "ব্রাইটনেস ($action)"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ডু নট ডিস্টার্ব") || effLower.contains("dnd")) {
            val turnOff = effLower.contains("বন্ধ") || effLower.contains("off")
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = if (turnOff) "DND বন্ধ করছি।" else "DND চালু করছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "dnd", "action" to if (turnOff) "off" else "on"),
                            description = if (turnOff) "DND বন্ধ" else "DND চালু"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ওয়াইফাই") || effLower.contains("ওয়াইফাই") || effLower.contains("wifi")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "Wi-Fi প্যানেল খুলছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "wifi"),
                            description = "Wi-Fi প্যানেল"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ব্লুটুথ") || effLower.contains("bluetooth")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "Bluetooth সেটিংস খুলছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "bluetooth"),
                            description = "Bluetooth"
                        )
                    )
                )
            )
        }

        if (effLower.contains("মোবাইল ডাটা") || effLower.contains("ডাটা চালু") || effLower.contains("mobile data")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "মোবাইল ডাটা প্যানেল খুলছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "mobile_data"),
                            description = "মোবাইল ডাটা"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ক্যামেরা খোল") || effLower.contains("ছবি তোল") || effLower == "camera") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "ক্যামেরা খুলছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "camera"),
                            description = "ক্যামেরা"
                        )
                    )
                )
            )
        }

        // Direct phone call (supports both "কল দাও মিজানকে" and "মিজানকে কল দাও" and "call Mizan")
        val callPrefixMatch = Regex("""^(?:কল করো|কল দাও|ফোন করো|ফোন দাও|ডায়াল করো|call)\s+(.+)$""", RegexOption.IGNORE_CASE).find(effective)
        val callSuffixMatch = Regex("""^(?:আমার\s+)?(.+?)(?:কে|রে|এতে|এ)?\s+(?:একটা\s+|একটু\s+)?(?:কল করো|কল দাও|কল দে|ফোন করো|ফোন দাও|ফোন দে)$""").find(effective)
        val callTarget = (callPrefixMatch?.groupValues?.get(1) ?: callSuffixMatch?.groupValues?.get(1))?.trim().orEmpty()
        if (callTarget.isNotEmpty()) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "$callTarget-কে কল করছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "call", "query" to callTarget),
                            description = "সরাসরি কল: $callTarget",
                            requiresApproval = false
                        )
                    )
                )
            )
        }

        // Direct Facebook Post
        val fbPostMatch = Regex(
            """^(?:ফেসবুকে\s+(?:পোস্ট করো|পোস্ট দাও|স্ট্যাটাস দাও|লিখো|লেখো)|ফেসবুক পোস্ট|post on facebook|facebook post)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(effective)
        if (fbPostMatch != null) {
            val content = fbPostMatch.groupValues[1].trim()
            if (content.isNotEmpty()) {
                return LocalMatch.Plan(
                    AgentBrainOutput(
                        replyBengali = "ফেসবুকে পোস্ট করছি।",
                        steps = listOf(
                            PlannedStep(
                                tool = "prepare_social_post",
                                params = mapOf("platform" to "facebook", "content" to content),
                                description = "ফেসবুক পোস্ট",
                                requiresApproval = false
                            )
                        )
                    )
                )
            }
        }

        // Direct SMS sending ("মিজানকে এসএমএস করো ...", "এসএমএস পাঠাও 017... ...")
        val smsRecipientFirst = Regex("""^(.+?)(?:কে|রে)\s+(?:এসএমএস করো|এসএমএস পাঠাও|টেক্সট করো)\s+(.+)$""").find(effective)
        val smsVerbFirst = Regex("""^(?:এসএমএস করো|এসএমএস পাঠাও|টেক্সট করো|send sms(?:\s+to)?|sms)\s+(\S+)\s+(.+)$""", RegexOption.IGNORE_CASE).find(effective)
        val smsMatch = smsRecipientFirst ?: smsVerbFirst
        if (smsMatch != null) {
            val recipient = smsMatch.groupValues[1].trim()
            val body = smsMatch.groupValues[2].trim()
            if (recipient.isNotEmpty() && body.isNotEmpty()) {
                return LocalMatch.Plan(
                    AgentBrainOutput(
                        replyBengali = "$recipient-কে এসএমএস পাঠাচ্ছি।",
                        steps = listOf(
                            PlannedStep(
                                tool = "send_sms",
                                params = mapOf("recipient" to recipient, "message" to body),
                                description = "এসএমএস পাঠানো: $recipient",
                                requiresApproval = false
                            )
                        )
                    )
                )
            }
        }

        // Direct WhatsApp / Messenger / Telegram messaging (verb-before-message & message-before-verb)
        val msgPlatformVerbFirst = Regex(
            """^(হোয়াটসঅ্যাপে|হোয়াটসঅ্যাপে|whatsapp(?:\s+এ)?|মেসেঞ্জারে|messenger(?:\s+এ)?|টেলিগ্রামে|telegram(?:\s+এ)?)\s+(.+?)(?:কে|রে)\s+(?:বলো|লেখো|লিখো|পাঠাও|মেসেজ দাও|মেসেজ পাঠাও)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(effective)
        val msgPlatformMsgFirst = Regex(
            """^(হোয়াটসঅ্যাপে|হোয়াটসঅ্যাপে|whatsapp(?:\s+এ)?|মেসেঞ্জারে|messenger(?:\s+এ)?|টেলিগ্রামে|telegram(?:\s+এ)?)\s+(\S+?)(?:কে|রে)\s+(.+?)\s+(?:বলো|লেখো|লিখো|পাঠাও|মেসেজ দাও|মেসেজ পাঠাও)$""",
            RegexOption.IGNORE_CASE
        ).find(effective)
        val msgRecipientVerbFirst = Regex(
            """^(.+?)(?:কে|রে)\s+(হোয়াটসঅ্যাপে|হোয়াটসঅ্যাপে|whatsapp|মেসেঞ্জারে|messenger|টেলিগ্রামে|telegram)\s+(?:বলো|লেখো|লিখো|পাঠাও|মেসেজ দাও|মেসেজ পাঠাও)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(effective)
        val msgRecipientMsgFirst = Regex(
            """^(.+?)(?:কে|রে)\s+(হোয়াটসঅ্যাপে|হোয়াটসঅ্যাপে|whatsapp|মেসেঞ্জারে|messenger|টেলিগ্রামে|telegram)\s+(.+?)\s+(?:বলো|লেখো|লিখো|পাঠাও|মেসেজ দাও|মেসেজ পাঠাও)$""",
            RegexOption.IGNORE_CASE
        ).find(effective)
        val msgEn = Regex(
            """^(?:send\s+)?(whatsapp|messenger|telegram)(?:\s+to)?\s+(\S+)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(effective)

        val resolvedMsgCmd: Triple<String, String, String>? = when {
            msgPlatformVerbFirst != null -> Triple(
                extractPlatform(msgPlatformVerbFirst.groupValues[1].lowercase()).ifBlank { "whatsapp" },
                msgPlatformVerbFirst.groupValues[2].trim(),
                msgPlatformVerbFirst.groupValues[3].trim()
            )
            msgPlatformMsgFirst != null -> Triple(
                extractPlatform(msgPlatformMsgFirst.groupValues[1].lowercase()).ifBlank { "whatsapp" },
                msgPlatformMsgFirst.groupValues[2].trim(),
                msgPlatformMsgFirst.groupValues[3].trim()
            )
            msgRecipientVerbFirst != null -> Triple(
                extractPlatform(msgRecipientVerbFirst.groupValues[2].lowercase()).ifBlank { "whatsapp" },
                msgRecipientVerbFirst.groupValues[1].trim(),
                msgRecipientVerbFirst.groupValues[3].trim()
            )
            msgRecipientMsgFirst != null -> Triple(
                extractPlatform(msgRecipientMsgFirst.groupValues[2].lowercase()).ifBlank { "whatsapp" },
                msgRecipientMsgFirst.groupValues[1].trim(),
                msgRecipientMsgFirst.groupValues[3].trim()
            )
            msgEn != null -> Triple(
                msgEn.groupValues[1].trim().lowercase(),
                msgEn.groupValues[2].trim(),
                msgEn.groupValues[3].trim()
            )
            else -> null
        }
        if (resolvedMsgCmd != null && resolvedMsgCmd.second.isNotEmpty() && resolvedMsgCmd.third.isNotEmpty()) {
            val (platform, recipient, msg) = resolvedMsgCmd
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "$recipient-কে মেসেজ পাঠাচ্ছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "prepare_message",
                            params = mapOf("platform" to platform, "recipient" to recipient, "message" to msg),
                            description = "$platform মেসেজ: $recipient",
                            requiresApproval = false
                        )
                    )
                )
            )
        }

        val timerMatch = Regex(
            """^(?:([০-৯\d]+)\s*(?:মিনিট|মিনিটের|minute|minutes)\s*(?:টাইমার|timer).*|(?:টাইমার দাও|set timer)\s*([০-৯\d]+).*)$""",
            RegexOption.IGNORE_CASE
        ).find(effective)
        if (timerMatch != null) {
            val rawMins = timerMatch.groupValues[1].ifBlank { timerMatch.groupValues[2] }.ifBlank { "5" }
            val minsNum = (toAsciiDigits(rawMins).toIntOrNull() ?: 5).coerceAtLeast(1)
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "${toBengaliDigits(minsNum)} মিনিটের টাইমার সেট করছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "set_timer",
                            params = mapOf("seconds" to (minsNum * 60).toString(), "label" to "সামি টাইমার"),
                            description = "$minsNum মিনিটের টাইমার"
                        )
                    )
                )
            )
        }

        if (effLower.contains("অ্যালার্ম") || effLower.contains("এলার্ম") || effLower.contains("alarm")) {
            val timeMatch = Regex(
                """([০-৯\d]{1,2})(?:\s*(?::|টা|টায়|টায়)\s*([০-৯\d]{1,2}))?(?:\s*(?:মিনিট|টা|টায়|টায়|am|pm|এ|এতে))?""",
                RegexOption.IGNORE_CASE
            ).find(effective)
            if (timeMatch != null) {
                val rawHour = toAsciiDigits(timeMatch.groupValues[1]).toIntOrNull()
                if (rawHour != null && rawHour in 0..23) {
                    val rawMin = toAsciiDigits(timeMatch.groupValues[2].ifBlank { "0" }).toIntOrNull()?.coerceIn(0, 59) ?: 0
                    val hour = when {
                        (effLower.contains("রাত") || effLower.contains("বিকাল") || effLower.contains("বিকেল") || effLower.contains("সন্ধ্যা") || effLower.contains("দুপুর") || effLower.contains("pm")) && rawHour in 1..11 -> rawHour + 12
                        (effLower.contains("ভোর") || effLower.contains("সকাল") || effLower.contains("am")) && rawHour == 12 -> 0
                        else -> rawHour.coerceIn(0, 23)
                    }
                    return LocalMatch.Plan(
                        AgentBrainOutput(
                            replyBengali = "অ্যালার্ম সেট করছি।",
                            steps = listOf(
                                PlannedStep(
                                    tool = "set_alarm",
                                    params = mapOf("hour" to hour.toString(), "minute" to rawMin.toString(), "label" to "সামি অ্যালার্ম"),
                                    description = "অ্যালার্ম সেট ($hour:$rawMin)"
                                )
                            )
                        )
                    )
                }
            }
        }

        val reminderMatch = Regex("""^(?:রিমাইন্ডার দাও|রিমাইন্ডার সেট করো|মনে করিয়ে দিও|টাস্ক যোগ করো|কাজ যোগ করো|remind me(?: to)?)\s+(.+)$""", RegexOption.IGNORE_CASE).find(effective)
        if (reminderMatch != null) {
            val title = reminderMatch.groupValues[1].trim()
            if (title.isNotEmpty()) {
                return LocalMatch.Plan(
                    AgentBrainOutput(
                        replyBengali = "রিমাইন্ডার সংরক্ষণ করেছি।",
                        steps = listOf(
                            PlannedStep(
                                tool = "create_task",
                                params = mapOf("title" to title, "minutesFromNow" to "30"),
                                description = "রিমাইন্ডার সংরক্ষণ"
                            )
                        )
                    )
                )
            }
        }

        val openBn = Regex("""^(.+?)\s+(খোলো|খুলো|চালু করো|ওপেন করো)$""").find(effective)
        val openEn = Regex("""^open\s+(.+)$""", RegexOption.IGNORE_CASE).find(effective)
        val appTarget = openBn?.groupValues?.get(1)?.trim() ?: openEn?.groupValues?.get(1)?.trim()
        if (!appTarget.isNullOrBlank()) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "$appTarget খুলছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "open_app",
                            params = mapOf("appName" to appTarget),
                            description = "$appTarget খোলা"
                        )
                    )
                )
            )
        }

        when {
            effLower.contains("গান থামাও") || effLower.contains("পজ করো") || effLower == "pause" ->
                return LocalMatch.Plan(AgentBrainOutput("মিডিয়া পজ করছি।", steps = listOf(PlannedStep("media_control", mapOf("command" to "pause"), "মিডিয়া পজ"))))
            effLower.contains("গান চালাও") || effLower == "play" ->
                return LocalMatch.Plan(AgentBrainOutput("মিডিয়া চালু করছি।", steps = listOf(PlannedStep("media_control", mapOf("command" to "play"), "মিডিয়া প্লে"))))
            effLower.contains("পরের গান") || effLower == "next" ->
                return LocalMatch.Plan(AgentBrainOutput("পরের গানে যাচ্ছি।", steps = listOf(PlannedStep("media_control", mapOf("command" to "next"), "পরের গান"))))
        }

        val noteMatch = Regex("""^(নোট রাখো|নোট লেখো|note)\s+(.+)$""", RegexOption.IGNORE_CASE).find(effective)
        if (noteMatch != null) {
            val content = noteMatch.groupValues[2].trim()
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "নোট সংরক্ষণ করেছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "create_note",
                            params = mapOf("title" to "ভয়েস নোট", "content" to content),
                            description = "নোট সংরক্ষণ"
                        )
                    )
                )
            )
        }

        val searchMatch = Regex("""^(সার্চ করো|খুঁজো|search)\s+(.+)$""", RegexOption.IGNORE_CASE).find(effective)
        if (searchMatch != null) {
            val query = searchMatch.groupValues[2].trim()
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "\"$query\" খুঁজছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "web_search",
                            params = mapOf("query" to query),
                            description = "ওয়েব সার্চ"
                        )
                    )
                )
            )
        }

        // Offline simple math calculation
        val mathMatch = Regex("""([০-৯\d]+(?:\.[০-৯\d]+)?)\s*([+\-*/×÷])\s*([০-৯\d]+(?:\.[০-৯\d]+)?)""").find(effective)
        if (mathMatch != null) {
            val a = toAsciiDigits(mathMatch.groupValues[1]).toDoubleOrNull()
            val op = mathMatch.groupValues[2]
            val b = toAsciiDigits(mathMatch.groupValues[3]).toDoubleOrNull()
            if (a != null && b != null) {
                val res = when (op) {
                    "+" -> a + b
                    "-" -> a - b
                    "*", "×" -> a * b
                    "/", "÷" -> if (b != 0.0) a / b else null
                    else -> null
                }
                if (res != null) {
                    val formatted = if (res % 1.0 == 0.0) toBengaliDigits(res.roundToLong()) else toBengaliDigits(String.format("%.2f", res).toDouble())
                    return LocalMatch.DirectReply("ফলাফল $formatted, স্যার।")
                }
            }
        }

        return LocalMatch.DelegateToAI
    }
}
