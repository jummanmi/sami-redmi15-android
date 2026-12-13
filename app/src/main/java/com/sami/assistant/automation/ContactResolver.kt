package com.sami.assistant.automation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.text.Normalizer

object ContactResolver {
    data class ContactMatch(
        val displayName: String,
        val phoneNumber: String
    )

    private val bengaliToLatinMap = mapOf(
        'অ' to "o", 'আ' to "a", 'া' to "a",
        'ই' to "i", 'ঈ' to "i", 'ি' to "i", 'ী' to "i",
        'উ' to "u", 'ঊ' to "u", 'ু' to "u", 'ূ' to "u",
        'ঋ' to "ri", 'ৃ' to "ri",
        'এ' to "e", 'ঐ' to "oi", 'ে' to "e", 'ৈ' to "oi",
        'ও' to "o", 'ঔ' to "ou", 'ো' to "o", 'ৌ' to "ou",
        'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
        'চ' to "ch", 'ছ' to "ch", 'জ' to "j", 'ঝ' to "jh", 'ঞ' to "n",
        'ট' to "t", 'ঠ' to "th", 'ড' to "d", 'ঢ' to "dh", 'ণ' to "n",
        'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
        'প' to "p", 'ফ' to "f", 'ব' to "b", 'ভ' to "bh", 'ম' to "m",
        'য' to "j", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sh", 'স' to "s", 'হ' to "h",
        '\u09DC' to "r", '\u09DD' to "rh", '\u09DF' to "y",
        'ৎ' to "t", 'ং' to "ng", 'ঃ' to "h", 'ঁ' to "", '্' to ""
    )

    private val bengaliDigitMap = mapOf(
        '০' to '0', '১' to '1', '২' to '2', '৩' to '3', '৪' to '4',
        '৫' to '5', '৬' to '6', '৭' to '7', '৮' to '8', '৯' to '9'
    )

    fun extractPhoneDigits(raw: String): String {
        val ascii = raw.map { bengaliDigitMap[it] ?: it }.joinToString("")
        val cleaned = ascii.filter { it.isDigit() || it == '+' }
        val digitsOnly = cleaned.filter { it.isDigit() }
        return if (digitsOnly.length >= 3) cleaned else ""
    }

    fun normalizeBengaliSuffix(rawName: String): String {
        return rawName.trim()
            .replace(Regex("""^(?:আমার|আমাদের)\s+"""), "")
            .replace(Regex("""(?:কে|রে|এর|র|তে|য়ে|য়ে)$"""), "")
            .trim()
    }

    fun toLatinPhonetic(text: String): String {
        val normalized = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFC)
        val sb = StringBuilder()
        for (ch in normalized) {
            when {
                ch in 'a'..'z' || ch in '0'..'9' -> sb.append(ch)
                ch == ' ' -> sb.append(' ')
                bengaliToLatinMap.containsKey(ch) -> sb.append(bengaliToLatinMap[ch])
            }
        }
        return sb.toString()
            .replace(Regex("""ph"""), "f")
            .replace(Regex("""z"""), "j")
            .replace(Regex("""v"""), "b")
            .replace(Regex("""[aeiou]+"""), "a")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun findBestContact(context: Context, rawQuery: String): ContactMatch? {
        if (!hasContactsPermission(context)) return null
        val cleaned = normalizeBengaliSuffix(rawQuery)
        if (cleaned.isBlank()) return null

        val queryLower = cleaned.lowercase()
        val queryPhonetic = toLatinPhonetic(cleaned).replace(" ", "")

        val candidates = mutableListOf<Pair<Int, ContactMatch>>()
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )

        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameIdx < 0 || numIdx < 0) return@use
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (name.isBlank() || num.isBlank()) continue

                    val nameLower = name.lowercase()
                    val namePhonetic = toLatinPhonetic(name).replace(" ", "")

                    val score = when {
                        nameLower == queryLower -> 100
                        nameLower.startsWith(queryLower) -> 85
                        nameLower.contains(queryLower) -> 70
                        queryPhonetic.length >= 2 && namePhonetic == queryPhonetic -> 65
                        queryPhonetic.length >= 2 && namePhonetic.startsWith(queryPhonetic) -> 55
                        queryPhonetic.length >= 3 && namePhonetic.contains(queryPhonetic) -> 45
                        else -> 0
                    }
                    if (score > 0) {
                        candidates.add(score to ContactMatch(name, num))
                    }
                }
            }
        }
        return candidates.maxByOrNull { it.first }?.second
    }

    fun resolvePhoneAndLabel(context: Context, query: String): ContactMatch? {
        val direct = extractPhoneDigits(query)
        if (direct.isNotBlank()) {
            return ContactMatch(displayName = direct, phoneNumber = direct)
        }
        return findBestContact(context, query)
    }

    fun formatInternationalWhatsAppDigits(phone: String): String {
        val ascii = phone.map { bengaliDigitMap[it] ?: it }.joinToString("")
        val digits = ascii.filter { it.isDigit() }
        return when {
            digits.startsWith("01") && digits.length == 11 -> "88$digits"
            digits.startsWith("880") && digits.length == 13 -> digits
            else -> digits
        }
    }
}
