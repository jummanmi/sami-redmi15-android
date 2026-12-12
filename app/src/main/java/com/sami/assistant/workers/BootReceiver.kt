package com.sami.assistant.workers

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sami.assistant.MainActivity
import com.sami.assistant.SamiApplication
import com.sami.assistant.core.SecureVault

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val vault = SecureVault(context)
        if (!vault.getBoolean(SecureVault.KEY_WAKE_WORD_ENABLED, false)) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        val openIntent = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, SamiApplication.CHANNEL_VOICE)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("সামি পুনরায় চালু করতে ট্যাপ করুন")
            .setContentText("Android 16 নীতি অনুযায়ী রিস্টার্টের পর মাইক্রোফোন সার্ভিস সক্রিয় করতে একবার অ্যাপ খুলুন।")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        NotificationManagerCompat.from(context).notify(1002, notif)
    }
}
