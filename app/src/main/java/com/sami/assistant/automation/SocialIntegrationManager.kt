package com.sami.assistant.automation

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.delay

class SocialIntegrationManager(private val context: Context) {

    suspend fun launchPreparedMessage(platform: String, recipient: String, message: String): ActionResult {
        val cleanMessage = message.trim()
        if (cleanMessage.isBlank()) {
            return ActionResult.Failed("বার্তা খালি, স্যার।")
        }
        val normalized = when (platform.trim().lowercase()) {
            "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ", "whatsapp", "wa", "" -> "whatsapp"
            "টেলিগ্রাম", "telegram", "tg" -> "telegram"
            "মেসেঞ্জার", "messenger" -> "messenger"
            "জিমেইল", "gmail", "email", "ইমেইল" -> "gmail"
            else -> platform.trim().lowercase()
        }
        return when (normalized) {
            "whatsapp" -> sendWhatsAppAuto(recipient.trim(), cleanMessage)
            "telegram" -> sendTelegramAuto(recipient.trim(), cleanMessage)
            "messenger" -> sendMessengerAuto(recipient.trim(), cleanMessage)
            "gmail" -> launchSafely(Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:${Uri.encode(recipient)}")
                putExtra(Intent.EXTRA_SUBJECT, "SAMI বার্তা")
                putExtra(Intent.EXTRA_TEXT, cleanMessage)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }, "Gmail")
            else -> launchWithPackageFallback(null, cleanMessage, platform.ifBlank { "অ্যাপ" })
        }
    }

    private suspend fun sendWhatsAppAuto(recipient: String, message: String): ActionResult {
        val cleanRecipient = ContactResolver.normalizeBengaliSuffix(recipient)
        val match = if (cleanRecipient.isNotBlank()) {
            ContactResolver.resolvePhoneAndLabel(context, cleanRecipient)
        } else null

        if (match != null) {
            val intlDigits = ContactResolver.formatInternationalWhatsAppDigits(match.phoneNumber)
            if (intlDigits.length >= 10) {
                val directRes = runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://api.whatsapp.com/send?phone=$intlDigits&text=${Uri.encode(message)}")
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                if (directRes.isSuccess) {
                    delay(900L)
                    var sent = tryTapWhatsAppSendButton()
                    if (!sent) {
                        delay(450L)
                        sent = tryTapWhatsAppSendButton()
                    }
                    return if (sent) {
                        ActionResult.Verified("${match.displayName}-কে WhatsApp-এ পাঠানো হয়েছে, স্যার।")
                    } else {
                        ActionResult.Verified("${match.displayName}-এর WhatsApp চ্যাট খোলা হয়েছে, স্যার।")
                    }
                }
            }
        }

        val service = SamiAccessibilityService.instance
        if (cleanRecipient.isNotBlank() && service != null) {
            for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
                val launch = context.packageManager.getLaunchIntentForPackage(pkg)
                    ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    ?: continue
                if (runCatching { context.startActivity(launch) }.isSuccess) {
                    delay(800L)
                    service.clickNodeByViewIdOrLabel(
                        listOf("menuitem_search", "search_btn", "search"),
                        listOf("Search", "খুঁজুন")
                    )
                    delay(350L)
                    service.setTextOnFocusedInput(cleanRecipient)
                    delay(550L)
                    if (service.clickMatchingListRow(cleanRecipient)) {
                        delay(550L)
                        service.clickNodeByViewIdOrLabel(
                            listOf("entry", "message"),
                            listOf("Message", "Type a message", "বার্তা")
                        )
                        delay(200L)
                        service.setTextOnFocusedInput(message)
                        delay(300L)
                        if (tryTapWhatsAppSendButton()) {
                            return ActionResult.Verified("$cleanRecipient-কে WhatsApp-এ পাঠানো হয়েছে, স্যার।")
                        }
                    }
                    break
                }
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
                if (cleanRecipient.isNotBlank() && service != null) {
                    delay(950L)
                    if (service.clickMatchingListRow(cleanRecipient)) {
                        delay(550L)
                        tryTapWhatsAppSendButton()
                        delay(450L)
                        tryTapWhatsAppSendButton()
                    }
                }
                return ActionResult.Verified("WhatsApp-এ বার্তা প্রস্তুত, স্যার।")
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
            return ActionResult.Verified("WhatsApp খোলা হয়েছে, স্যার।")
        }
        return launchWithPackageFallback(null, message, "WhatsApp")
    }

    private fun tryTapWhatsAppSendButton(): Boolean {
        val service = SamiAccessibilityService.instance ?: return false
        return service.clickNodeByViewIdOrLabel(
            idFragments = listOf("send", "send_button", "btn_send"),
            labelFragments = listOf("Send", "পাঠান")
        )
    }

    private suspend fun sendMessengerAuto(recipient: String, message: String): ActionResult {
        val cleanRecipient = ContactResolver.normalizeBengaliSuffix(recipient)
        val service = SamiAccessibilityService.instance
        val pkg = "com.facebook.orca"

        if (cleanRecipient.isNotBlank() && service != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (launch != null && runCatching { context.startActivity(launch) }.isSuccess) {
                delay(850L)
                service.clickNodeByViewIdOrLabel(
                    listOf("search", "search_bar"),
                    listOf("Search", "খুঁজুন")
                )
                delay(350L)
                service.setTextOnFocusedInput(cleanRecipient)
                delay(600L)
                if (service.clickMatchingListRow(cleanRecipient)) {
                    delay(550L)
                    service.clickNodeByViewIdOrLabel(
                        listOf("composer", "text_input", "edit_text"),
                        listOf("Aa", "Message", "বার্তা")
                    )
                    delay(200L)
                    service.setTextOnFocusedInput(message)
                    delay(300L)
                    if (service.clickNodeByViewIdOrLabel(listOf("send"), listOf("Send", "পাঠান"))) {
                        return ActionResult.Verified("$cleanRecipient-কে Messenger-এ পাঠানো হয়েছে, স্যার।")
                    }
                }
            }
        }

        val share = runCatching {
            context.startActivity(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                setPackage(pkg)
                putExtra(Intent.EXTRA_TEXT, message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
        if (share.isSuccess) {
            if (cleanRecipient.isNotBlank() && service != null) {
                delay(950L)
                if (service.clickMatchingListRow(cleanRecipient)) {
                    delay(500L)
                    service.clickNodeByViewIdOrLabel(listOf("send"), listOf("Send", "পাঠান"))
                }
            }
            return ActionResult.Verified("Messenger-এ বার্তা প্রস্তুত, স্যার।")
        }
        return launchWithPackageFallback(pkg, message, "Messenger")
    }

    private suspend fun sendTelegramAuto(recipient: String, message: String): ActionResult {
        val cleanRecipient = ContactResolver.normalizeBengaliSuffix(recipient)
        val service = SamiAccessibilityService.instance
        val pkg = "org.telegram.messenger"

        val share = runCatching {
            context.startActivity(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                setPackage(pkg)
                putExtra(Intent.EXTRA_TEXT, message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
        if (share.isSuccess) {
            if (cleanRecipient.isNotBlank() && service != null) {
                delay(900L)
                if (service.clickMatchingListRow(cleanRecipient)) {
                    delay(550L)
                    service.clickNodeByViewIdOrLabel(listOf("send"), listOf("Send", "পাঠান"))
                }
            }
            return ActionResult.Verified("Telegram-এ বার্তা প্রস্তুত, স্যার।")
        }
        return launchWithPackageFallback(pkg, message, "Telegram")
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
                return ActionResult.Verified("$appLabel-এ খোলা হয়েছে, স্যার।")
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

    suspend fun launchPreparedPost(platform: String, content: String): ActionResult {
        val cleanContent = content.trim()
        if (cleanContent.isBlank()) return ActionResult.Failed("পোস্টের লেখা খালি, স্যার।")
        val normalized = when (platform.trim().lowercase()) {
            "ফেসবুক", "facebook", "fb", "" -> "facebook"
            "ইউটিউব", "youtube" -> "youtube"
            else -> platform.trim().lowercase()
        }
        return when (normalized) {
            "facebook" -> postToFacebookAuto(cleanContent)
            "youtube" -> launchSafely(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(cleanContent)}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "YouTube"
            )
            else -> launchWithPackageFallback(null, cleanContent, platform)
        }
    }

    private suspend fun postToFacebookAuto(content: String): ActionResult {
        val pkg = "com.facebook.katana"
        val service = SamiAccessibilityService.instance
        if (service != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (launch != null && runCatching { context.startActivity(launch) }.isSuccess) {
                delay(1250L)
                val openedComposer = service.clickNodeByViewIdOrLabel(
                    listOf("feed_composer", "composer"),
                    listOf("What's on your mind", "আপনার মনে কী আছে", "Create post", "পোস্ট তৈরি করুন")
                )
                if (openedComposer) {
                    delay(900L)
                    if (service.setTextOnFocusedInput(content)) {
                        delay(450L)
                        val posted = service.clickNodeByViewIdOrLabel(
                            listOf("post_button", "publish"),
                            listOf("POST", "Post", "পোস্ট করুন", "পোস্ট")
                        )
                        if (posted) {
                            return ActionResult.Verified("Facebook-এ পোস্ট করা হয়েছে, স্যার।")
                        }
                    }
                }
            }
        }
        return launchWithPackageFallback(pkg, content, "Facebook")
    }

    private fun launchSafely(intent: Intent, appLabel: String): ActionResult {
        return try {
            context.startActivity(intent)
            ActionResult.Verified("$appLabel-এ খোলা হয়েছে, স্যার।")
        } catch (_: Exception) {
            ActionResult.Failed("$appLabel খোলা যায়নি, স্যার।")
        }
    }
}
