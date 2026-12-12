package com.sami.assistant.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

object BengaliDateTime {
    private val digits = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')
    private val weekdays = mapOf(
        1 to "সোমবার", 2 to "মঙ্গলবার", 3 to "বুধবার", 4 to "বৃহস্পতিবার",
        5 to "শুক্রবার", 6 to "শনিবার", 7 to "রবিবার"
    )
    private val months = mapOf(
        1 to "জানুয়ারি", 2 to "ফেব্রুয়ারি", 3 to "মার্চ", 4 to "এপ্রিল",
        5 to "মে", 6 to "জুন", 7 to "জুলাই", 8 to "আগস্ট",
        9 to "সেপ্টেম্বর", 10 to "অক্টোবর", 11 to "নভেম্বর", 12 to "ডিসেম্বর"
    )

    fun toBengaliDigits(input: Any): String =
        input.toString().map { c -> if (c in '0'..'9') digits[c - '0'] else c }.joinToString("")

    fun formatNow(zoneId: ZoneId = ZoneId.of("Asia/Dhaka")): String =
        formatEpochMillis(System.currentTimeMillis(), zoneId)

    fun formatEpochMillis(epochMillis: Long, zoneId: ZoneId = ZoneId.of("Asia/Dhaka")): String {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zoneId)
        val dayName = weekdays[zdt.dayOfWeek.value] ?: ""
        val monthName = months[zdt.monthValue] ?: ""
        val hour24 = zdt.hour
        val period = when (hour24) {
            in 4..11 -> "সকাল"
            in 12..15 -> "দুপুর"
            in 16..17 -> "বিকাল"
            in 18..19 -> "সন্ধ্যা"
            else -> "রাত"
        }
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val min = zdt.minute.toString().padStart(2, '0')
        return "$dayName, ${toBengaliDigits(zdt.dayOfMonth)} $monthName ${toBengaliDigits(zdt.year)} · $period ${toBengaliDigits(hour12)}:${toBengaliDigits(min)}"
    }
}
