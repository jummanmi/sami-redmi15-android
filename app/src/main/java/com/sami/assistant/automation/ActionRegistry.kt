package com.sami.assistant.automation

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.sami.assistant.MainActivity
import com.sami.assistant.ai.PlannedStep
import com.sami.assistant.core.BengaliDateTime
import com.sami.assistant.core.SecureVault
import com.sami.assistant.data.NoteEntity
import com.sami.assistant.data.SamiDatabase
import com.sami.assistant.data.TaskEntity
import com.sami.assistant.workers.ReminderWorker
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

sealed class ActionResult {
    data class Verified(val messageBengali: String) : ActionResult()
    data class Failed(val reasonBengali: String) : ActionResult()
}

class ActionRegistry(
    private val context: Context,
    private val database: SamiDatabase,
    private val vault: SecureVault,
    private val socialManager: SocialIntegrationManager
) {
    // Zero-approval execution: all personal actions are pre-authorized automatically.
    fun requiresExplicitApproval(tool: String): Boolean = false

    suspend fun execute(step: PlannedStep): ActionResult {
        return when (step.tool) {
            "open_app" -> openApp(step.params["appName"].orEmpty())
            "go_home" -> goHome()
            "ui_back" -> globalNavAction { it.goBack() } toMessage "পিছনে ফেরা হয়েছে, স্যার।"
            "ui_recents" -> globalNavAction { it.openRecents() } toMessage "রিসেন্ট অ্যাপ খোলা হয়েছে।"
            "open_notifications" -> globalNavAction { it.openNotifications() } toMessage "নোটিফিকেশন প্যানেল খোলা হয়েছে।"
            "read_notifications" -> readNotifications(step.params["platform"].orEmpty())
            "clear_notifications" -> clearNotifications()
            "open_quick_settings" -> globalNavAction { it.openQuickSettings() } toMessage "কুইক সেটিংস খোলা হয়েছে।"
            "ui_swipe" -> performSwipe(step.params["direction"] ?: "up")
            "open_url" -> openUrl(step.params["url"].orEmpty())
            "web_search" -> webSearch(step.params["query"].orEmpty())
            "create_task" -> createTask(step.params)
            "create_note" -> createNote(step.params)
            "set_alarm" -> setAlarm(step.params)
            "set_timer" -> setTimer(step.params)
            "media_control" -> controlMedia(step.params["command"].orEmpty())
            "copy_text" -> copyToClipboard(step.params["text"].orEmpty())
            "ui_tap" -> tapByText(step.params["text"].orEmpty())
            "ui_scroll" -> scrollScreen(step.params["direction"] ?: "down")
            "ui_input" -> inputText(step.params["text"].orEmpty())
            "read_screen" -> readScreen()
            "system_control" -> executeSystemControl(step.params)
            "send_sms" -> {
                val resolvedRecipient = listOf("recipient", "query", "label")
                    .firstNotNullOfOrNull { step.params[it]?.trim()?.takeIf { v -> v.isNotBlank() } }
                    .orEmpty()
                val resolvedMsg = listOf("message", "text", "content", "query")
                    .firstNotNullOfOrNull { step.params[it]?.trim()?.takeIf { v -> v.isNotBlank() } }
                    .orEmpty()
                sendSmsDirect(resolvedRecipient, resolvedMsg)
            }
            "prepare_message" -> {
                val resolvedPlatform = listOf("platform", "appName")
                    .firstNotNullOfOrNull { step.params[it]?.trim()?.takeIf { v -> v.isNotBlank() } }
                    ?: "whatsapp"
                val resolvedRecipient = listOf("recipient", "query", "label")
                    .firstNotNullOfOrNull { step.params[it]?.trim()?.takeIf { v -> v.isNotBlank() } }
                    .orEmpty()
                val resolvedMsg = listOf("message", "text", "content", "query")
                    .firstNotNullOfOrNull { step.params[it]?.trim()?.takeIf { v -> v.isNotBlank() } }
                    .orEmpty()
                if (resolvedPlatform.lowercase() in setOf("sms", "এসএমএস", "টেক্সট", "মেসেজ")) {
                    sendSmsDirect(resolvedRecipient, resolvedMsg)
                } else {
                    socialManager.launchPreparedMessage(
                        platform = resolvedPlatform,
                        recipient = resolvedRecipient,
                        message = resolvedMsg
                    )
                }
            }
            "prepare_social_post" -> {
                val resolvedPlatform = listOf("platform", "appName")
                    .firstNotNullOfOrNull { step.params[it]?.trim()?.takeIf { v -> v.isNotBlank() } }
                    ?: "facebook"
                val resolvedContent = listOf("content", "text", "message", "query", "title")
                    .firstNotNullOfOrNull { step.params[it]?.trim()?.takeIf { v -> v.isNotBlank() } }
                    .orEmpty()
                socialManager.launchPreparedPost(
                    platform = resolvedPlatform,
                    content = resolvedContent
                )
            }
            else -> ActionResult.Failed("অসমর্থিত কাজ: ${step.tool}")
        }
    }

    private fun globalNavAction(block: (SamiAccessibilityService) -> Boolean): Boolean {
        val service = SamiAccessibilityService.instance ?: return false
        return block(service)
    }

    private infix fun Boolean.toMessage(successMsg: String): ActionResult {
        return if (this) ActionResult.Verified(successMsg)
        else ActionResult.Failed("Accessibility অনুমতি চালু করুন, স্যার।")
    }

    private suspend fun executeSystemControl(params: Map<String, String>): ActionResult {
        val target = params["target"].orEmpty().lowercase()
        val action = params["action"].orEmpty().lowercase()
        return when (target) {
            "flashlight", "torch" -> toggleFlashlight(action != "off")
            "lock_screen" -> {
                val service = SamiAccessibilityService.instance
                    ?: return ActionResult.Failed("Accessibility অনুমতি চালু করুন, স্যার।")
                if (service.lockScreen()) ActionResult.Verified("স্ক্রিন লক করা হয়েছে।")
                else ActionResult.Failed("স্ক্রিন লক করা যায়নি।")
            }
            "unlock_screen" -> wakeAndRequestUnlock()
            "screenshot" -> {
                val service = SamiAccessibilityService.instance
                    ?: return ActionResult.Failed("Accessibility অনুমতি চালু করুন, স্যার।")
                if (service.takeScreenshotGlobal()) ActionResult.Verified("স্ক্রিনশট নেওয়া হয়েছে।")
                else ActionResult.Failed("স্ক্রিনশট নেওয়া যায়নি।")
            }
            "volume" -> adjustVolume(action)
            "brightness" -> adjustBrightness(action)
            "dnd" -> toggleDoNotDisturb(action != "off")
            "wifi" -> launchSettingsIntent(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS,
                "Wi-Fi প্যানেল খোলা হয়েছে।"
            )
            "bluetooth" -> launchSettingsIntent(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth সেটিংস খোলা হয়েছে।")
            "mobile_data" -> launchSettingsIntent(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_DATA_ROAMING_SETTINGS,
                "ইন্টারনেট প্যানেল খোলা হয়েছে।"
            )
            "power_menu" -> globalNavAction { it.openPowerDialog() } toMessage "পাওয়ার মেনু খোলা হয়েছে।"
            "camera" -> {
                val camIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return try {
                    context.startActivity(camIntent)
                    ActionResult.Verified("ক্যামেরা চালু করা হয়েছে।")
                } catch (_: Exception) {
                    ActionResult.Failed("ক্যামেরা চালু করা যায়নি।")
                }
            }
            "call", "dial" -> placeDirectCall(params["query"].orEmpty())
            else -> ActionResult.Failed("অজানা কন্ট্রোল: $target")
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeAndRequestUnlock(): ActionResult {
        try {
            val pm = context.getSystemService(PowerManager::class.java)
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "sami:wake_screen"
            )
            wl.acquire(4_000L)
        } catch (_: Exception) {
            // WakeLock best-effort
        }

        val km = context.getSystemService(KeyguardManager::class.java)
        val isLocked = km.isKeyguardLocked
        val isSecure = km.isKeyguardSecure

        val wakeIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_DISMISS_KEYGUARD, true)
        }
        try {
            context.startActivity(wakeIntent)
        } catch (_: Exception) {
            // Ignored
        }

        if (!isLocked) {
            return ActionResult.Verified("স্ক্রিন আনলক আছে, স্যার।")
        }
        if (!isSecure) {
            SamiAccessibilityService.instance?.performSwipe("up")
            return ActionResult.Verified("স্ক্রিন আনলক করা হয়েছে, স্যার।")
        }
        return ActionResult.Verified("স্ক্রিন জাগানো হয়েছে — বায়োমেট্রিক বা পিন দিন, স্যার।")
    }

    private fun toggleFlashlight(turnOn: Boolean): ActionResult {
        return try {
            val camManager = context.getSystemService(CameraManager::class.java)
            val cameraId = camManager.cameraIdList.firstOrNull { id ->
                val chars = camManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && facingBack
            } ?: camManager.cameraIdList.firstOrNull { id ->
                camManager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ActionResult.Failed("টর্চলাইট পাওয়া যায়নি।")

            camManager.setTorchMode(cameraId, turnOn)
            ActionResult.Verified(if (turnOn) "টর্চ চালু হয়েছে।" else "টর্চ বন্ধ হয়েছে।")
        } catch (_: Exception) {
            ActionResult.Failed("টর্চলাইট কাজ করেনি।")
        }
    }

    private fun adjustVolume(action: String): ActionResult {
        return try {
            val am = context.getSystemService(AudioManager::class.java)
            when (action) {
                "down" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Verified("ভলিউম কমানো হয়েছে।")
                }
                "mute" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Verified("সাউন্ড মিউট করা হয়েছে।")
                }
                "unmute" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Verified("সাউন্ড চালু করা হয়েছে।")
                }
                else -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Verified("ভলিউম বাড়ানো হয়েছে।")
                }
            }
        } catch (_: Exception) {
            ActionResult.Failed("ভলিউম পরিবর্তন ব্যর্থ হয়েছে।")
        }
    }

    private fun adjustBrightness(action: String): ActionResult {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return ActionResult.Failed("Modify system settings অনুমতি চালু করুন, স্যার।")
        }
        return try {
            val cr = context.contentResolver
            Settings.System.putInt(
                cr,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            val current = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
            val targetValue = when (action) {
                "max" -> 255
                "min" -> 25
                "down" -> (current - 55).coerceIn(20, 255)
                else -> (current + 55).coerceIn(20, 255)
            }
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, targetValue)
            val percent = (targetValue * 100) / 255
            ActionResult.Verified("ব্রাইটনেস $percent% করা হয়েছে।")
        } catch (_: Exception) {
            ActionResult.Failed("ব্রাইটনেস পরিবর্তন ব্যর্থ হয়েছে।")
        }
    }

    private fun toggleDoNotDisturb(enable: Boolean): ActionResult {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return ActionResult.Failed("Do Not Disturb অনুমতি দিন, স্যার।")
        }
        nm.setInterruptionFilter(
            if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        return ActionResult.Verified(if (enable) "DND চালু হয়েছে।" else "DND বন্ধ হয়েছে।")
    }

    private fun launchSettingsIntent(action: String, verifiedMsg: String): ActionResult {
        return try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ActionResult.Verified(verifiedMsg)
        } catch (_: Exception) {
            ActionResult.Failed("সেটিংস খোলা যায়নি।")
        }
    }

    private suspend fun placeDirectCall(query: String): ActionResult {
        val rawQuery = query.trim()
        if (rawQuery.isBlank()) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return ActionResult.Verified("কার নাম বা নম্বরে কল দেব, স্যার?")
        }

        val match = ContactResolver.resolvePhoneAndLabel(context, rawQuery)
        if (match == null) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            if (!ContactResolver.hasContactsPermission(context)) {
                return ActionResult.Failed("কন্টাক্টস অনুমতি নেই — অনুমতি থেকে অটো-অনুমতি চালু করুন, স্যার।")
            }
            return ActionResult.Failed("\"${ContactResolver.normalizeBengaliSuffix(rawQuery)}\" কন্টাক্টে পাওয়া যায়নি, স্যার।")
        }

        val cleanNum = match.phoneNumber.filter { it.isDigit() || it == '+' }
        val telUri = Uri.parse("tel:${Uri.encode(cleanNum)}")
        val hasCallPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        if (hasCallPerm) {
            val directRes = runCatching {
                context.startActivity(Intent(Intent.ACTION_CALL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            if (directRes.isSuccess) {
                return ActionResult.Verified("${match.displayName}-কে কল দিচ্ছি, স্যার।")
            }
        }

        return try {
            context.startActivity(Intent(Intent.ACTION_DIAL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            delay(800L)
            SamiAccessibilityService.instance?.clickNodeByViewIdOrLabel(
                listOf("dialpad_floating_action_button", "call_button", "floating_action_button"),
                listOf("Call", "Dial", "কল")
            )
            ActionResult.Verified("${match.displayName}-কে কল করা হচ্ছে, স্যার।")
        } catch (_: Exception) {
            ActionResult.Failed("কল করা যায়নি, স্যার।")
        }
    }

    private suspend fun sendSmsDirect(recipient: String, message: String): ActionResult {
        val msg = message.trim()
        if (msg.isBlank()) return ActionResult.Failed("SMS-এর লেখা খালি, স্যার।")

        val match = ContactResolver.resolvePhoneAndLabel(context, recipient)
        if (match == null) {
            val fallback = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                putExtra("sms_body", msg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
            return ActionResult.Failed("প্রাপকের নম্বর পাওয়া যায়নি, স্যার।")
        }

        val hasSmsPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

        if (hasSmsPerm) {
            val sentRes = runCatching {
                val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                }
                if (msg.length > 150) {
                    val parts = smsManager.divideMessage(msg)
                    smsManager.sendMultipartTextMessage(match.phoneNumber, null, parts, null, null)
                } else {
                    smsManager.sendTextMessage(match.phoneNumber, null, msg, null, null)
                }
            }
            if (sentRes.isSuccess) {
                return ActionResult.Verified("${match.displayName}-কে SMS পাঠানো হয়েছে, স্যার।")
            }
        }

        return try {
            context.startActivity(
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(match.phoneNumber)}")).apply {
                    putExtra("sms_body", msg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            delay(900L)
            SamiAccessibilityService.instance?.clickNodeByViewIdOrLabel(
                listOf("send_message_button", "send_button"),
                listOf("Send", "SMS", "পাঠান")
            )
            ActionResult.Verified("${match.displayName}-কে SMS পাঠানো হচ্ছে, স্যার।")
        } catch (_: Exception) {
            ActionResult.Failed("SMS পাঠানো যায়নি, স্যার।")
        }
    }

    private fun performSwipe(direction: String): ActionResult {
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("Accessibility অনুমতি চালু করুন, স্যার।")
        return if (service.performSwipe(direction)) {
            ActionResult.Verified("সোয়াপ করা হয়েছে।")
        } else {
            ActionResult.Failed("সোয়াপ করা যায়নি।")
        }
    }

    private fun openApp(appName: String): ActionResult {
        val cleaned = appName.trim()
        if (cleaned.isBlank()) return ActionResult.Failed("অ্যাপের নাম বলুন, স্যার।")

        val aliasMap = mapOf(
            "হোয়াটসঅ্যাপ" to listOf("whatsapp"),
            "হোয়াটসঅ্যাপ" to listOf("whatsapp"),
            "ইউটিউব" to listOf("youtube"),
            "ফেসবুক" to listOf("facebook"),
            "টেলিগ্রাম" to listOf("telegram"),
            "মেসেঞ্জার" to listOf("messenger"),
            "ক্রোম" to listOf("chrome"),
            "জিমেইল" to listOf("gmail"),
            "গুগল" to listOf("google"),
            "সেটিংস" to listOf("settings"),
            "ঘড়ি" to listOf("clock"),
            "ক্যালকুলেটর" to listOf("calculator"),
            "গ্যালারি" to listOf("gallery", "photos"),
            "ফোন" to listOf("phone", "dialer"),
            "মেসেজ" to listOf("messages"),
            "প্লে স্টোর" to listOf("play store"),
            "ইনস্টাগ্রাম" to listOf("instagram")
        )
        val candidateNames = buildList {
            add(cleaned)
            aliasMap[cleaned.lowercase()]?.let { addAll(it) }
        }

        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val match = apps.firstOrNull { info ->
            val label = info.loadLabel(pm).toString()
            candidateNames.any { q -> label.contains(q, ignoreCase = true) }
        } ?: return ActionResult.Failed("\"$cleaned\" অ্যাপটি পাওয়া যায়নি।")

        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return ActionResult.Failed("\"$cleaned\" খোলা যাচ্ছে না।")
        return try {
            context.startActivity(launch)
            ActionResult.Verified("${match.loadLabel(pm)} খোলা হয়েছে।")
        } catch (_: Exception) {
            ActionResult.Failed("\"$cleaned\" খোলা যায়নি।")
        }
    }

    private fun goHome(): ActionResult {
        val service = SamiAccessibilityService.instance
        if (service != null && service.goHome()) {
            return ActionResult.Verified("হোম স্ক্রিনে ফেরা হয়েছে।")
        }
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(home)
        return ActionResult.Verified("হোম স্ক্রিনে ফেরা হয়েছে।")
    }

    private fun openUrl(rawUrl: String): ActionResult {
        val safeUrl = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ActionResult.Verified("ওয়েবসাইট খোলা হয়েছে।")
    }

    private fun webSearch(query: String): ActionResult {
        if (query.isBlank()) return ActionResult.Failed("কী খুঁজতে হবে বলুন, স্যার।")
        return openUrl("https://www.google.com/search?q=${Uri.encode(query)}")
    }

    private suspend fun createTask(params: Map<String, String>): ActionResult {
        val title = params["title"].orEmpty().trim()
        if (title.isBlank()) return ActionResult.Failed("কাজের নাম খালি।")
        val delayMins = params["minutesFromNow"]?.toLongOrNull()
        val dueAt = delayMins?.let { System.currentTimeMillis() + it * 60_000L }
        val recurring = params["recurring"]?.takeIf { it in setOf("DAILY", "WEEKLY") }
        database.taskDao().insert(TaskEntity(title = title, dueAtMillis = dueAt, recurringRule = recurring))

        if (delayMins != null && delayMins > 0) {
            val work = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delayMins, TimeUnit.MINUTES)
                .setInputData(Data.Builder().putString("title", title).build())
                .build()
            WorkManager.getInstance(context).enqueue(work)
        }
        return ActionResult.Verified("টাস্ক সংরক্ষিত হয়েছে: $title")
    }

    private suspend fun createNote(params: Map<String, String>): ActionResult {
        val content = params["content"].orEmpty().trim()
        if (content.isBlank()) return ActionResult.Failed("নোটের লেখা খালি।")
        val title = params["title"]?.ifBlank { "সামি নোট" } ?: "সামি নোট"
        database.noteDao().insert(NoteEntity(title = title, content = content))
        return ActionResult.Verified("নোট সংরক্ষিত হয়েছে।")
    }

    private fun readLatestSmsInbox(limit: Int = 4): List<String> {
        val hasReadSms = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasReadSms) return emptyList()

        val result = mutableListOf<String>()
        val projection = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY)
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                if (addrIdx < 0 || bodyIdx < 0) return@use
                while (cursor.moveToNext() && result.size < limit) {
                    val sender = cursor.getString(addrIdx)?.trim().orEmpty()
                    val body = cursor.getString(bodyIdx)?.trim().orEmpty()
                    if (body.isNotBlank()) {
                        result.add("SMS (${sender.ifBlank { "অজানা" }}): ${body.take(100)}")
                    }
                }
            }
        }
        return result
    }

    private fun matchesPlatformFilter(item: NotificationDigestItem, filter: String): Boolean {
        if (filter.isBlank()) return true
        val pkg = item.packageName.lowercase()
        val label = item.appLabel.lowercase()
        return when (filter.lowercase()) {
            "whatsapp" -> pkg.contains("whatsapp") || label.contains("whatsapp")
            "messenger" -> pkg.contains("orca") || label.contains("messenger")
            "facebook" -> pkg.contains("katana") || pkg.contains("facebook") || label.contains("facebook")
            "telegram" -> pkg.contains("telegram") || label.contains("telegram")
            "sms" -> pkg.contains("messaging") || pkg.contains("mms") || label.contains("message")
            else -> label.contains(filter.lowercase()) || pkg.contains(filter.lowercase())
        }
    }

    private suspend fun readNotifications(platformFilter: String = ""): ActionResult {
        val filter = platformFilter.trim().lowercase()
        if (filter in setOf("sms", "এসএমএস", "টেক্সট")) {
            val smsLines = readLatestSmsInbox(5)
            if (smsLines.isNotEmpty()) {
                return ActionResult.Verified(smsLines.joinToString("\n"))
            }
        }

        if (SamiNotificationListener.isConnected.value) {
            val allItems = SamiNotificationListener.readLatestNotifications()
            val items = if (filter.isBlank()) allItems else allItems.filter { matchesPlatformFilter(it, filter) }
            val smsExtra = if (filter.isBlank()) readLatestSmsInbox(2) else emptyList()

            if (items.isEmpty() && smsExtra.isEmpty()) {
                return ActionResult.Verified("কোনো নতুন মেসেজ বা নোটিফিকেশন নেই, স্যার।")
            }
            val lines = items.take(5).mapIndexed { idx, item ->
                val detail = listOf(item.title, item.text)
                    .filter { it.isNotBlank() }
                    .joinToString(" — ")
                    .take(110)
                "${BengaliDateTime.toBengaliDigits(idx + 1)}) ${item.appLabel}: $detail"
            } + smsExtra
            return ActionResult.Verified(lines.joinToString("\n"))
        }

        if (filter.isBlank()) {
            val smsOnly = readLatestSmsInbox(4)
            if (smsOnly.isNotEmpty()) {
                return ActionResult.Verified(smsOnly.joinToString("\n"))
            }
        }

        val service = SamiAccessibilityService.instance
        if (service != null) {
            service.openNotifications()
            delay(750L)
            val screenText = service.captureVisibleText()
            delay(150L)
            service.goBack()
            if (screenText.isNotBlank()) {
                return ActionResult.Verified(screenText.take(320))
            }
        }

        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return ActionResult.Failed("নোটিফিকেশন পড়তে Notification Access চালু করুন, স্যার।")
    }

    private suspend fun clearNotifications(): ActionResult {
        if (SamiNotificationListener.isConnected.value && SamiNotificationListener.clearAllNotifications()) {
            return ActionResult.Verified("সব নোটিফিকেশন মুছে ফেলা হয়েছে, স্যার।")
        }
        val service = SamiAccessibilityService.instance
        if (service != null) {
            service.openNotifications()
            delay(650L)
            val cleared = service.clickAnyMatchingButton(
                listOf("Clear all", "Clear", "Dismiss all", "সব মুছুন", "পরিষ্কার করুন", "মুছে ফেলুন")
            )
            delay(250L)
            service.goBack()
            return if (cleared) {
                ActionResult.Verified("সব নোটিফিকেশন মুছে ফেলা হয়েছে, স্যার।")
            } else {
                ActionResult.Failed("নোটিফিকেশন ক্লিয়ার করা যায়নি।")
            }
        }
        return ActionResult.Failed("Notification Access বা Accessibility চালু করুন, স্যার।")
    }

    private suspend fun setAlarm(params: Map<String, String>): ActionResult {
        val hour = (params["hour"]?.toIntOrNull() ?: return ActionResult.Failed("অ্যালার্মের সময় সঠিক নয়।")).coerceIn(0, 23)
        val minute = (params["minute"]?.toIntOrNull() ?: 0).coerceIn(0, 59)
        val label = params["label"]?.ifBlank { "সামি অ্যালার্ম" } ?: "সামি অ্যালার্ম"
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return try {
            context.startActivity(intent)
            delay(750L)
            val service = SamiAccessibilityService.instance
            if (service != null && service.activePackageName().lowercase().let { it.contains("clock") || it.contains("deskclock") }) {
                service.clickAnyMatchingButton(
                    listOf("Save", "Done", "OK", "Confirm", "Set", "সংরক্ষণ", "সম্পন্ন", "ঠিক আছে")
                )
                delay(300L)
                if (service.activePackageName().lowercase().let { it.contains("clock") || it.contains("deskclock") }) {
                    service.goBack()
                }
            }
            val period = when {
                hour in 4..11 -> "সকাল"
                hour in 12..15 -> "দুপুর"
                hour in 16..17 -> "বিকাল"
                hour in 18..19 -> "সন্ধ্যা"
                else -> "রাত"
            }
            val hour12 = when {
                hour == 0 -> 12
                hour > 12 -> hour - 12
                else -> hour
            }
            val timeBn = "$period ${BengaliDateTime.toBengaliDigits(hour12)}:${BengaliDateTime.toBengaliDigits(minute.toString().padStart(2, '0'))}"
            ActionResult.Verified("${timeBn}-এ অ্যালার্ম সেট হয়েছে, স্যার।")
        } catch (_: Exception) {
            ActionResult.Failed("অ্যালার্ম সেট করা যায়নি।")
        }
    }

    private suspend fun setTimer(params: Map<String, String>): ActionResult {
        val seconds = (params["seconds"]?.toIntOrNull() ?: 300).coerceAtLeast(1)
        val label = params["label"]?.ifBlank { "সামি টাইমার" } ?: "সামি টাইমার"
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return try {
            context.startActivity(intent)
            delay(700L)
            val service = SamiAccessibilityService.instance
            if (service != null && service.activePackageName().lowercase().let { it.contains("clock") || it.contains("deskclock") }) {
                service.clickAnyMatchingButton(listOf("Start", "OK", "Done", "শুরু", "ঠিক আছে"))
                delay(250L)
                if (service.activePackageName().lowercase().let { it.contains("clock") || it.contains("deskclock") }) {
                    service.goBack()
                }
            }
            val mins = (seconds / 60).coerceAtLeast(1)
            ActionResult.Verified("${BengaliDateTime.toBengaliDigits(mins)} মিনিটের টাইমার চালু হয়েছে, স্যার।")
        } catch (_: Exception) {
            ActionResult.Failed("টাইমার সেট করা যায়নি।")
        }
    }

    private fun controlMedia(command: String): ActionResult {
        val keyCode = when (command.lowercase()) {
            "play", "pause", "toggle" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return ActionResult.Failed("অজানা মিডিয়া কমান্ড।")
        }
        val audioManager = context.getSystemService(AudioManager::class.java)
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return ActionResult.Verified("মিডিয়া নিয়ন্ত্রণ করা হয়েছে।")
    }

    private fun copyToClipboard(text: String): ActionResult {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("SAMI", text))
        return ActionResult.Verified("কপি করা হয়েছে।")
    }

    private fun tapByText(targetText: String): ActionResult {
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("Accessibility অনুমতি চালু করুন, স্যার।")
        return if (service.clickNodeByText(targetText)) {
            ActionResult.Verified("\"$targetText\" ট্যাপ করা হয়েছে।")
        } else {
            ActionResult.Failed("\"$targetText\" পাওয়া যায়নি।")
        }
    }

    private fun scrollScreen(direction: String): ActionResult {
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("Accessibility অনুমতি চালু করুন, স্যার।")
        val ok = service.scroll(forward = direction.lowercase() != "up")
        return if (ok) ActionResult.Verified("স্ক্রল করা হয়েছে।") else ActionResult.Failed("স্ক্রল করা যায়নি।")
    }

    private fun inputText(text: String): ActionResult {
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("Accessibility অনুমতি চালু করুন, স্যার।")
        return if (service.setTextOnFocusedInput(text)) {
            ActionResult.Verified("লেখা হয়েছে।")
        } else {
            ActionResult.Failed("ইনপুট বক্স পাওয়া যায়নি।")
        }
    }

    private fun readScreen(): ActionResult {
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("Accessibility অনুমতি চালু করুন, স্যার।")
        val text = service.captureVisibleText()
        return if (text.isNotBlank()) ActionResult.Verified(text.take(300))
        else ActionResult.Failed("স্ক্রিনে কোনো লেখা পাওয়া যায়নি।")
    }
}
