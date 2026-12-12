package com.sami.assistant

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.sami.assistant.core.SecureVault
import com.sami.assistant.data.SamiDatabase

class SamiApplication : Application() {
    lateinit var database: SamiDatabase
        private set
    lateinit var vault: SecureVault
        private set

    override fun onCreate() {
        super.onCreate()
        database = SamiDatabase.getInstance(this)
        vault = SecureVault(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        val voiceChannel = NotificationChannel(
            CHANNEL_VOICE,
            "সামি ভয়েস অ্যাসিস্ট্যান্ট",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "ব্যাকগ্রাউন্ডে মাইক্রোফোন শোনার স্থায়ী বিজ্ঞপ্তি"
            setShowBadge(false)
        }
        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDERS,
            "সামি রিমাইন্ডার ও টাস্ক",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "দৈনিক কাজ ও সময়মতো রিমাইন্ডার বিজ্ঞপ্তি"
        }
        manager.createNotificationChannels(listOf(voiceChannel, reminderChannel))
    }

    companion object {
        const val CHANNEL_VOICE = "sami_voice_channel"
        const val CHANNEL_REMINDERS = "sami_reminder_channel"
    }
}
