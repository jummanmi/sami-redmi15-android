package com.sami.assistant.automation

import android.content.Context
import android.content.Intent
import android.net.Uri

class SocialIntegrationManager(private val context: Context) {

    fun launchPreparedMessage(platform: String, recipient: String, message: String): ActionResult {
        if (message.isBlank()) return ActionResult.Failed("বার্তার লেখা খালি।")
        return when (platform.lowercase()) {
            "whatsapp" -> launchSafely(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; setPackage("com.whatsapp")
                putExtra(Intent.EXTRA_TEXT, message); flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }, "WhatsApp")
            "telegram" -> launchSafely(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; setPackage("org.telegram.messenger")
                putExtra(Intent.EXTRA_TEXT, message); flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }, "Telegram")
            "messenger" -> launchSafely(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; setPackage("com.facebook.orca")
                putExtra(Intent.EXTRA_TEXT, message); flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }, "Messenger")
            "gmail" -> launchSafely(Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:${Uri.encode(recipient)}")
                putExtra(Intent.EXTRA_SUBJECT, "SAMI খসড়া বার্তা")
                putExtra(Intent.EXTRA_TEXT, message); flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }, "Gmail")
            else -> ActionResult.Failed("অসমর্থিত প্ল্যাটফর্ম: $platform")
        }
    }

    fun launchPreparedPost(platform: String, content: String): ActionResult {
        if (content.isBlank()) return ActionResult.Failed("পোস্টের লেখা খালি।")
        return when (platform.lowercase()) {
            "facebook" -> launchSafely(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; setPackage("com.facebook.katana")
                putExtra(Intent.EXTRA_TEXT, content); flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }, "Facebook")
            "youtube" -> launchSafely(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(content)}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "YouTube"
            )
            else -> ActionResult.Failed("অসমর্থিত প্ল্যাটফর্ম: $platform")
        }
    }

    private fun launchSafely(intent: Intent, appLabel: String): ActionResult {
        return try {
            context.startActivity(intent)
            ActionResult.Verified("$appLabel-এ খসড়া খোলা হয়েছে — পাঠাতে বা পোস্ট করতে অ্যাপে নিশ্চিত করুন")
        } catch (_: Exception) {
            ActionResult.Failed("$appLabel ইনস্টল করা নেই বা খোলা যায়নি।")
        }
    }
}
