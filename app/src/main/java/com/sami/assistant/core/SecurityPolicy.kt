package com.sami.assistant.core

object SecurityPolicy {
    private val sensitiveSecretPatterns = listOf(
        Regex("""\b\d{4,8}\b.*?(otp|ওটিপি|পিন|pin)""", RegexOption.IGNORE_CASE),
        Regex("""(otp|ওটিপি|password|পাসওয়ার্ড|cvv|pin|ব্যাংক|bkash pin|nagad pin|card number)""", RegexOption.IGNORE_CASE)
    )

    private val prohibitedFinancialVerbs = listOf(
        "টাকা পাঠাও", "সেন্ড মানি", "পেমেন্ট করো", "ব্যাংক ট্রান্সফার",
        "send money", "transfer money", "pay now", "purchase", "buy now", "checkout"
    )

    fun containsProhibitedSecret(text: String): Boolean =
        sensitiveSecretPatterns.any { it.containsMatchIn(text) }

    fun isProhibitedFinancialRequest(text: String): Boolean {
        val lower = text.lowercase()
        return prohibitedFinancialVerbs.any { lower.contains(it) }
    }

    fun sanitizeForMemory(key: String, value: String): Boolean {
        if (containsProhibitedSecret(key) || containsProhibitedSecret(value)) return false
        return value.isNotBlank() && value.length <= 500
    }
}
