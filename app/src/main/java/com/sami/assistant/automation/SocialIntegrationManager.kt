package com.sami.assistant.automation

import android.content.Context
import android.content.Intent
import android.net.Uri

class SocialIntegrationManager(private val context: Context) {

    fun launchPreparedMessage(platform: String, recipient: String, message: String): ActionResult {
        val cleanMessage = message.trim()
        if (cleanMessage.isBlank()) return ActionResult.Failed("বার্তার লেখা খালি। অনুগ্রহ করে অনুমোদন বক্সে বার্তা লিখে আবার চেষ্টা করুন।")
        val normalized = when (platform.trim().lowercase()) {
            "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ", "whatsapp", "wa", "" -> "whatsapp"
            "টেলিগ্রাম", "telegram" -> "telegram"
            "মেসেঞ্জার", "messenger" -> "messenger"
            "জিমেইল", "gmail", "email", "ইমেইল" -> "gmail"
            else -> platform.trim().lowercase()
        }
        return when (normalized) {
            "whatsapp" -> launchWhatsApp(recipient.trim(), cleanMessage)
            "telegram" -> launchWithPackageFallback(
                primaryPkg = "org.telegram.messenger",
                message = cleanMessage,
                appLabel = "Telegram"
            )
            "messenger" -> launchWithPackageFallback(
                primaryPkg = "com.facebook.orca",
                message = cleanMessage,
                appLabel = "Messenger"
            )
            "gmail" -> launchSafely(Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:${Uri.encode(recipient)}")
                putExtra(Intent.EXTRA_SUBJECT, "SAMI খসড়া বার্তা")
                putExtra(Intent.EXTRA_TEXT, cleanMessage)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }, "Gmail")
            else -> launchWithPackageFallback(null, cleanMessage, platform.ifBlank { "শেয়ার অ্যাপ" })
        }
    }

    private fun launchWhatsApp(recipient: String, message: String): ActionResult {
        val rawDigits = recipient.filter { it.isDigit() }
        if (rawDigits.length >= 10) {
            val intlDigits = if (rawDigits.startsWith("01") && rawDigits.length == 11) {
                "88$rawDigits"
            } else {
                rawDigits
            }
            val directRes = runCatching {
                context.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://api.whatsapp.com/send?phone=$intlDigits&text=${Uri.encode(message)}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            if (directRes.isSuccess) {
                return ActionResult.Verified("WhatsApp চ্যাট খোলা হয়েছে — Send চাপুন, স্যার")
            }
        }

        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            val res = runCatching {
                context.startActivity(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage(pkg)
                    putExtra(Intent.EXTRA_TEXT, message)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            if (res.isSuccess) {
                return ActionResult.Verified("WhatsApp-এ বার্তা প্রস্তুত করা হয়েছে — প্রাপক বেছে পাঠান, স্যার")
            }
        }

        val webRes = runCatching {
            context.startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://api.whatsapp.com/send?text=${Uri.encode(message)}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        if (webRes.isSuccess) {
            return ActionResult.Verified("WhatsApp লিংকে বার্তা খোলা হয়েছে — প্রাপক বেছে পাঠান, স্যার")
        }
        return launchWithPackageFallback(null, message, "WhatsApp")
    }

    private fun launchWithPackageFallback(primaryPkg: String?, message: String, appLabel: String): ActionResult {
        if (!primaryPkg.isNullOrBlank()) {
            val direct = runCatching {
                context.startActivity(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage(primaryPkg)
                    putExtra(Intent.EXTRA_TEXT, message)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            if (direct.isSuccess) {
                return ActionResult.Verified("$appLabel-এ খসড়া খোলা হয়েছে — পাঠাতে বা পোস্ট করতে অ্যাপে নিশ্চিত করুন")
            }
        }
        val chooser = Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
            },
            "$appLabel দিয়ে পাঠান"
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return launchSafely(chooser, appLabel)
    }

    fun launchPreparedPost(platform: String, content: String): ActionResult {
        val cleanContent = content.trim()
        if (cleanContent.isBlank()) return ActionResult.Failed("পোস্টের লেখা খালি।")
        val normalized = when (platform.trim().lowercase()) {
            "ফেসবুক", "facebook", "" -> "facebook"
            "ইউটিউব", "youtube" -> "youtube"
            else -> platform.trim().lowercase()
        }
        return when (normalized) {
            "facebook" -> launchWithPackageFallback("com.facebook.katana", cleanContent, "Facebook")
            "youtube" -> launchSafely(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(cleanContent)}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "YouTube"
            )
            else -> launchWithPackageFallback(null, cleanContent, platform)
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
