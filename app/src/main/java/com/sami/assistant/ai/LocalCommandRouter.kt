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

    private fun personaPrefix(persona: String): String = when (persona) {
        "jarvis" -> "জি স্যার,"
        "friend" -> "অবশ্যই স্যার!"
        "mentor" -> "নিশ্চয়ই স্যার,"
        else -> "হ্যাঁ স্যার,"
    }

    fun route(rawInput: String, persona: String = "stonic"): LocalMatch {
        val text = rawInput.trim()
        val lower = text.lowercase()

        if (text.isBlank()) return LocalMatch.DirectReply("কিছু শোনা যায়নি স্যার। অনুগ্রহ করে আবার বলুন।")

        if (lower.contains("hey sami") || lower.contains("হেই সামি")) {
            return LocalMatch.DirectReply("স্যার, আমার ওয়েক-ওয়ার্ড শুধু \"সামি\"। শুধু \"সামি\" বলে ডাকুন।")
        }

        if (SecurityPolicy.isProhibitedFinancialRequest(text)) {
            return LocalMatch.DirectReply(
                "নিরাপত্তার স্বার্থে সামি সরাসরি কোনো টাকা পাঠানো, ব্যাংকিং লেনদেন বা কেনাকাটা করে না স্যার। অনুগ্রহ করে নিজে যাচাই করে কাজটি করুন।"
            )
        }

        if (SecurityPolicy.containsProhibitedSecret(text)) {
            return LocalMatch.DirectReply(
                "ওটিপি, পাসওয়ার্ড বা ব্যাংকিং তথ্য সামি কখনো সংরক্ষণ বা শেয়ার করে না, স্যার।"
            )
        }

        if (lower in setOf("সামি", "শামি", "সামী", "sami")) {
            val wakeReply = when (persona) {
                "jarvis" -> "জি স্যার, নির্দেশ করুন। সমস্ত সিস্টেম সক্রিয় রয়েছে।"
                "friend" -> "আরে স্যার! আমি শুনছি—বলুন, এখন কী করব?"
                "mentor" -> "জি স্যার, বলুন। স্থিরভাবে কাজটি শুরু করা যাক।"
                else -> "হ্যাঁ স্যার! আপনার কথাই ভাবছিলাম—বলুন, কীভাবে সাহায্য করতে পারি?"
            }
            return LocalMatch.DirectReply(wakeReply)
        }

        val (hadWakeWord, remainder) = stripWakeWord(text)
        val effective = if (hadWakeWord && remainder.isNotEmpty()) remainder else text
        val effLower = effective.lowercase()

        if (effLower in setOf("থামো", "চুপ", "চুপ করো", "বন্ধ করো", "stop", "cancel", "জরুরি থামো")) {
            return LocalMatch.DirectReply("জি স্যার, সবকিছু থামিয়ে দিয়েছি।", stopVoice = true)
        }

        // Offline natural persona-aware replies
        when {
            effLower.contains("আসসালামু") || effLower == "সালাম" || effLower in setOf("হ্যালো", "হাই", "hello", "hi") -> {
                val reply = when (persona) {
                    "jarvis" -> "ওয়ালাইকুমুস সালাম, স্যার। আপনার ফোনের সমস্ত কন্ট্রোল প্রস্তুত আছে।"
                    "friend" -> "ওয়ালাইকুমুস সালাম স্যার! কী খবর? বলুন আজ কী কাজ করব!"
                    "mentor" -> "ওয়ালাইকুমুস সালাম, স্যার। আজকের লক্ষ্য ও কাজগুলো সুন্দরভাবে গুছিয়ে নিই চলুন।"
                    else -> "ওয়ালাইকুমুস সালাম, স্যার! আমি সবসময় আপনার পাশে আছি। বলুন, কী সাহায্য করব?"
                }
                return LocalMatch.DirectReply(reply)
            }
            effLower.contains("কেমন আছ") || effLower.contains("কি অবস্থা") || effLower.contains("কী অবস্থা") -> {
                val reply = when (persona) {
                    "jarvis" -> "সকল সিস্টেম সচল এবং স্বাভাবিক রয়েছে, স্যার। আপনার কী প্রয়োজন বলুন।"
                    "friend" -> "একদম দারুণ আছি স্যার! আপনি কেমন আছেন? কোনো কাজ থাকলে বলুন।"
                    "mentor" -> "আমি প্রস্তুত ও মনোযোগী আছি, স্যার। আপনি সুস্থ ও ভালো আছেন তো?"
                    else -> "আমি ভালো আছি, স্যার! আপনি কেমন আছেন? আজ আপনাকে কোন কাজে সাহায্য করতে পারি?"
                }
                return LocalMatch.DirectReply(reply)
            }
            effLower.contains("তুমি কে") || effLower.contains("তোমার নাম") || effLower.contains("who are you") ->
                return LocalMatch.DirectReply("আমি সামি (SAMI), স্যার—আপনার Redmi 15-এর ব্যক্তিগত বাংলা এআই সহকারী ও সচিব।")
            effLower.contains("ধন্যবাদ") || effLower.contains("থ্যাংক") || effLower == "thanks" || effLower == "thank you" ->
                return LocalMatch.DirectReply("আপনাকেও অসংখ্য ধন্যবাদ, স্যার! সবসময় আপনার পাশে আছি।")
            effLower.contains("কী কী করতে পার") || effLower.contains("কি কি করতে পার") || effLower == "help" || effLower == "সাহায্য" ->
                return LocalMatch.DirectReply(
                    "স্যার, আমি অফলাইনেই টর্চ, ভলিউম, ব্রাইটনেস, স্ক্রিন লক/আনলক, স্ক্রিনশট, অ্যাপ খোলা, নোট, রিমাইন্ডার, অ্যালার্ম, টাইমার ও সময় বলতে পারি; আর Gemini API Key দিলে যেকোনো AI প্রশ্নের উত্তরও দিই।"
                )
        }

        if (effLower.contains("সময়") || effLower.contains("সময়") || effLower.contains("কয়টা বাজে") || effLower.contains("তারিখ") || effLower == "time") {
            return LocalMatch.DirectReply("${personaPrefix(persona)} এখন ${BengaliDateTime.formatNow()}।")
        }

        // Offline Social Greeting / Message Draft
        if (
            (effLower.contains("খসড়া") || effLower.contains("খসড়া") || effLower.contains("শুভেচ্ছা") || effLower.contains("draft")) &&
            (effLower.contains("হোয়াটসঅ্যাপ") || effLower.contains("হোয়াটসঅ্যাপ") || effLower.contains("whatsapp") ||
                effLower.contains("মেসেঞ্জার") || effLower.contains("messenger") ||
                effLower.contains("টেলিগ্রাম") || effLower.contains("telegram") ||
                effLower.contains("জিমেইল") || effLower.contains("gmail"))
        ) {
            val platform = when {
                effLower.contains("টেলিগ্রাম") || effLower.contains("telegram") -> "telegram"
                effLower.contains("মেসেঞ্জার") || effLower.contains("messenger") -> "messenger"
                effLower.contains("জিমেইল") || effLower.contains("gmail") -> "gmail"
                else -> "whatsapp"
            }
            val draftText = "আসসালামু আলাইকুম! কেমন আছেন? আশা করি দিনটি সুন্দর কাটছে।"
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "স্যার, আপনার জন্য একটি মার্জিত শুভেচ্ছা বার্তার খসড়া তৈরি করেছি।",
                    steps = listOf(
                        PlannedStep(
                            tool = "prepare_message",
                            params = mapOf(
                                "platform" to platform,
                                "recipient" to "বন্ধু",
                                "message" to draftText
                            ),
                            description = "${platform.replaceFirstChar { it.uppercase() }}-এ শুভেচ্ছা বার্তার খসড়া পাঠানো",
                            requiresApproval = true
                        )
                    )
                )
            )
        }

        if (effLower.contains("হোম স্ক্রিন") || effLower.contains("home screen") || effLower == "হোম") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "হোম স্ক্রিনে নিয়ে যাচ্ছি, স্যার।",
                    steps = listOf(PlannedStep(tool = "go_home", description = "হোম স্ক্রিনে ফেরা"))
                )
            )
        }

        // System controls & lock-screen handling BEFORE generic openBn regex
        if (effLower.contains("আনলক") || effLower.contains("লক খোল") || effLower.contains("লক খুল") || effLower.contains("unlock")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "স্ক্রিন জাগিয়ে আনলক করার চেষ্টা করছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "unlock_screen"),
                            description = "স্ক্রিন জাগানো ও আনলক অনুরোধ"
                        )
                    )
                )
            )
        }

        if (effLower.contains("স্ক্রিন লক") || effLower.contains("ফোন লক") || effLower == "লক করো" || effLower.contains("lock screen") || effLower == "lock") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "স্ক্রিন লক করছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "lock_screen"),
                            description = "ফোনের স্ক্রিন লক করা"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ব্যাক যাও") || effLower.contains("পেছনে যাও") || effLower.contains("আগের পেজ") || effLower == "ব্যাক" || effLower == "go back" || effLower == "back") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "পেছনের পর্দায় ফিরছি, স্যার।",
                    steps = listOf(PlannedStep(tool = "ui_back", description = "সিস্টেম ব্যাক নেভিগেশন"))
                )
            )
        }

        if (effLower.contains("রিসেন্ট") || effLower.contains("recent app")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "রিসেন্ট অ্যাপগুলো দেখাচ্ছি, স্যার।",
                    steps = listOf(PlannedStep(tool = "ui_recents", description = "রিসেন্ট অ্যাপ তালিকা"))
                )
            )
        }

        if (effLower.contains("নোটিফিকেশন মুছ") || effLower.contains("নোটিফিকেশন ক্লিয়ার") || effLower.contains("নটিফিকেশন মুছ") || effLower.contains("clear notification")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "সব নোটিফিকেশন পরিষ্কার করছি, স্যার।",
                    steps = listOf(PlannedStep(tool = "clear_notifications", description = "সব নোটিফিকেশন মুছে ফেলা"))
                )
            )
        }

        if (effLower.contains("নোটিফিকেশন প্যানেল") || effLower.contains("নটিফিকেশন প্যানেল")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "নোটিফিকেশন প্যানেল খুলছি, স্যার।",
                    steps = listOf(PlannedStep(tool = "open_notifications", description = "নোটিফিকেশন প্যানেল খোলা"))
                )
            )
        }

        if (effLower.contains("নোটিফিকেশন") || effLower.contains("নটিফিকেশন") || effLower.contains("notification")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "আপনার নতুন নোটিফিকেশনগুলো দেখে পড়ে শোনাচ্ছি, স্যার।",
                    steps = listOf(PlannedStep(tool = "read_notifications", description = "নোটিফিকেশন পড়া ও শোনানো"))
                )
            )
        }

        if (effLower.contains("কুইক সেটিংস") || effLower.contains("কন্ট্রোল সেন্টার") || effLower == "quick settings") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "কুইক সেটিংস খুলছি, স্যার।",
                    steps = listOf(PlannedStep(tool = "open_quick_settings", description = "কুইক সেটিংস খোলা"))
                )
            )
        }

        if (effLower.contains("স্ক্রিনশট") || effLower.contains("screenshot")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "স্ক্রিনশট নিচ্ছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "screenshot"),
                            description = "স্ক্রিনশট গ্রহণ"
                        )
                    )
                )
            )
        }

        if (effLower.contains("পাওয়ার মেনু") || effLower.contains("পাওয়ার মেনু") || effLower == "power menu") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "পাওয়ার মেনু খুলছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "power_menu"),
                            description = "পাওয়ার মেনু খোলা"
                        )
                    )
                )
            )
        }

        if (effLower.contains("টর্চ") || effLower.contains("ফ্ল্যাশ") || effLower.contains("torch") || effLower.contains("flashlight")) {
            val turnOff = effLower.contains("বন্ধ") || effLower.contains("নেভাও") || effLower.contains("off")
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = if (turnOff) "টর্চলাইট বন্ধ করছি, স্যার।" else "টর্চলাইট জ্বালাচ্ছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "flashlight", "action" to if (turnOff) "off" else "on"),
                            description = if (turnOff) "টর্চ বন্ধ করা" else "টর্চ চালু করা"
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
                "mute" -> "সাউন্ড মিউট করছি, স্যার।"
                "down" -> "ভলিউম কমাচ্ছি, স্যার।"
                else -> "ভলিউম বাড়াচ্ছি, স্যার।"
            }
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = reply,
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "volume", "action" to action),
                            description = "ভলিউম নিয়ন্ত্রণ ($action)"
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
                "max" -> "স্ক্রিনের আলো সর্বোচ্চ করছি, স্যার।"
                "down" -> "স্ক্রিনের আলো কমাচ্ছি, স্যার।"
                else -> "স্ক্রিনের আলো বাড়াচ্ছি, স্যার।"
            }
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = reply,
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "brightness", "action" to action),
                            description = "ব্রাইটনেস নিয়ন্ত্রণ ($action)"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ডু নট ডিস্টার্ব") || effLower.contains("dnd")) {
            val turnOff = effLower.contains("বন্ধ") || effLower.contains("off")
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = if (turnOff) "Do Not Disturb বন্ধ করছি, স্যার।" else "Do Not Disturb চালু করছি, স্যার।",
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
                    replyBengali = "Wi-Fi কন্ট্রোল প্যানেল খুলছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "wifi"),
                            description = "Wi-Fi সেটিংস প্যানেল"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ব্লুটুথ") || effLower.contains("bluetooth")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "Bluetooth সেটিংস খুলছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "bluetooth"),
                            description = "Bluetooth সেটিংস"
                        )
                    )
                )
            )
        }

        if (effLower.contains("মোবাইল ডাটা") || effLower.contains("ডাটা চালু") || effLower.contains("mobile data")) {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "ইন্টারনেট ও মোবাইল ডাটা প্যানেল খুলছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "mobile_data"),
                            description = "মোবাইল ডাটা প্যানেল"
                        )
                    )
                )
            )
        }

        if (effLower.contains("ক্যামেরা খোল") || effLower.contains("ছবি তোল") || effLower == "camera") {
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "ক্যামেরা চালু করছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "system_control",
                            params = mapOf("target" to "camera"),
                            description = "ক্যামেরা চালু করা"
                        )
                    )
                )
            )
        }

        val dialMatch = Regex("""^(?:কল করো|ফোন করো|ডায়াল করো|call)\s+(.+)$""", RegexOption.IGNORE_CASE).find(effective)
        if (dialMatch != null) {
            val numberOrName = dialMatch.groupValues[1].trim()
            if (numberOrName.isNotEmpty()) {
                return LocalMatch.Plan(
                    AgentBrainOutput(
                        replyBengali = "$numberOrName-এ কল ডায়ালার খুলছি, স্যার।",
                        steps = listOf(
                            PlannedStep(
                                tool = "system_control",
                                params = mapOf("target" to "dial", "query" to numberOrName),
                                description = "ডায়ালার খোলা: $numberOrName"
                            )
                        )
                    )
                )
            }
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
                    replyBengali = "${toBengaliDigits(minsNum)} মিনিটের টাইমার সেট করছি, স্যার।",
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
                            replyBengali = "অ্যালার্মটি স্বয়ংক্রিয়ভাবে সেট করছি, স্যার।",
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
                        replyBengali = "জি স্যার, কাজটি রিমাইন্ডার তালিকায় যুক্ত করেছি।",
                        steps = listOf(
                            PlannedStep(
                                tool = "create_task",
                                params = mapOf("title" to title, "minutesFromNow" to "30"),
                                description = "রিমাইন্ডার ও টাস্ক সংরক্ষণ"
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
                    replyBengali = "$appTarget খোলার চেষ্টা করছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "open_app",
                            params = mapOf("appName" to appTarget),
                            description = "$appTarget অ্যাপ চালু করা"
                        )
                    )
                )
            )
        }

        when {
            effLower.contains("গান থামাও") || effLower.contains("পজ করো") || effLower == "pause" ->
                return LocalMatch.Plan(AgentBrainOutput("মিডিয়া পজ করছি, স্যার।", steps = listOf(PlannedStep("media_control", mapOf("command" to "pause"), "মিডিয়া পজ"))))
            effLower.contains("গান চালাও") || effLower == "play" ->
                return LocalMatch.Plan(AgentBrainOutput("মিডিয়া চালু করছি, স্যার।", steps = listOf(PlannedStep("media_control", mapOf("command" to "play"), "মিডিয়া প্লে"))))
            effLower.contains("পরের গান") || effLower == "next" ->
                return LocalMatch.Plan(AgentBrainOutput("পরের ট্র্যাকে যাচ্ছি, স্যার।", steps = listOf(PlannedStep("media_control", mapOf("command" to "next"), "পরের গান"))))
        }

        val noteMatch = Regex("""^(নোট রাখো|নোট লেখো|note)\s+(.+)$""", RegexOption.IGNORE_CASE).find(effective)
        if (noteMatch != null) {
            val content = noteMatch.groupValues[2].trim()
            return LocalMatch.Plan(
                AgentBrainOutput(
                    replyBengali = "নোটটি সংরক্ষণ করেছি, স্যার।",
                    steps = listOf(
                        PlannedStep(
                            tool = "create_note",
                            params = mapOf("title" to "ভয়েস নোট", "content" to content),
                            description = "স্থানীয় নোট সংরক্ষণ"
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
                    replyBengali = "ওয়েবে \"$query\" খুঁজছি, স্যার।",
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
                    return LocalMatch.DirectReply("ফলাফল হলো $formatted, স্যার।")
                }
            }
        }

        return LocalMatch.DelegateToAI
    }
}
