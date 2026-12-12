package com.sami.assistant.automation

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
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
    private val approvalTools = setOf("prepare_message", "prepare_social_post", "delete_note")

    fun requiresExplicitApproval(tool: String): Boolean = tool in approvalTools

    suspend fun execute(step: PlannedStep): ActionResult {
        return when (step.tool) {
            "open_app" -> openApp(step.params["appName"].orEmpty())
            "go_home" -> goHome()
            "ui_back" -> globalNavAction { it.goBack() } toMessage "পিছনের স্ক্রিনে ফিরে আসা হয়েছে"
            "ui_recents" -> globalNavAction { it.openRecents() } toMessage "রিসেন্ট অ্যাপগুলো খোলা হয়েছে"
            "open_notifications" -> globalNavAction { it.openNotifications() } toMessage "নোটিফিকেশন প্যানেল খোলা হয়েছে"
            "read_notifications" -> readNotifications()
            "clear_notifications" -> clearNotifications()
            "open_quick_settings" -> globalNavAction { it.openQuickSettings() } toMessage "কুইক সেটিংস খোলা হয়েছে"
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
                socialManager.launchPreparedMessage(
                    platform = resolvedPlatform,
                    recipient = resolvedRecipient,
                    message = resolvedMsg
                )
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
            else -> ActionResult.Failed("অসমর্থিত টুল: ${step.tool}")
        }
    }

    private fun globalNavAction(block: (SamiAccessibilityService) -> Boolean): Boolean {
        val service = SamiAccessibilityService.instance ?: return false
        return block(service)
    }

    private infix fun Boolean.toMessage(successMsg: String): ActionResult {
        return if (this) ActionResult.Verified(successMsg)
        else ActionResult.Failed("সিস্টেম নেভিগেশন চালাতে Privacy/Automation থেকে SAMI Accessibility Service চালু করুন।")
    }

    private fun executeSystemControl(params: Map<String, String>): ActionResult {
        val target = params["target"].orEmpty().lowercase()
        val action = params["action"].orEmpty().lowercase()
        return when (target) {
            "flashlight", "torch" -> toggleFlashlight(action != "off")
            "lock_screen" -> {
                val service = SamiAccessibilityService.instance
                    ?: return ActionResult.Failed("স্ক্রিন লক করতে SAMI Accessibility Service চালু করুন।")
                if (service.lockScreen()) ActionResult.Verified("স্ক্রিন লক করা হয়েছে")
                else ActionResult.Failed("স্ক্রিন লক করা যায়নি।")
            }
            "unlock_screen" -> wakeAndRequestUnlock()
            "screenshot" -> {
                val service = SamiAccessibilityService.instance
                    ?: return ActionResult.Failed("স্ক্রিনশট নিতে SAMI Accessibility Service চালু করুন।")
                if (service.takeScreenshotGlobal()) ActionResult.Verified("স্ক্রিনশট নেওয়া হয়েছে")
                else ActionResult.Failed("স্ক্রিনশট নেওয়া যায়নি।")
            }
            "volume" -> adjustVolume(action)
            "brightness" -> adjustBrightness(action)
            "dnd" -> toggleDoNotDisturb(action != "off")
            "wifi" -> launchSettingsIntent(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS,
                "Wi-Fi কন্ট্রোল প্যানেল খোলা হয়েছে"
            )
            "bluetooth" -> launchSettingsIntent(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth সেটিংস খোলা হয়েছে")
            "mobile_data" -> launchSettingsIntent(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_DATA_ROAMING_SETTINGS,
                "ইন্টারনেট ও মোবাইল ডাটা প্যানেল খোলা হয়েছে"
            )
            "power_menu" -> globalNavAction { it.openPowerDialog() } toMessage "পাওয়ার মেনু খোলা হয়েছে"
            "camera" -> {
                val camIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return try {
                    context.startActivity(camIntent)
                    ActionResult.Verified("ক্যামেরা চালু করা হয়েছে")
                } catch (_: Exception) {
                    ActionResult.Failed("ক্যামেরা চালু করা যায়নি।")
                }
            }
            "dial" -> openDialer(params["query"].orEmpty())
            else -> ActionResult.Failed("অজানা সিস্টেম কন্ট্রোল: $target")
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

        // Bring SAMI forward with dismiss-keyguard flag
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
            return ActionResult.Verified("স্ক্রিন ইতিমধ্যেই আনলক আছে ও সক্রিয় করা হয়েছে")
        }
        if (!isSecure) {
            SamiAccessibilityService.instance?.performSwipe("up")
            return ActionResult.Verified("পিন/পাসওয়ার্ড লক না থাকায় স্ক্রিন আনলক করা হয়েছে")
        }
        return ActionResult.Verified(
            "স্ক্রিন জাগানো হয়েছে এবং সিস্টেম আনলক স্ক্রিন দেখানো হয়েছে। Android 16 নিরাপত্তা নীতির কারণে পিন/ফিঙ্গারপ্রিন্ট লক কোনো অ্যাপ সরাসরি বাইপাস করতে পারে না—ফোন আনলক করতে বায়োমেট্রিক/পিন বা Smart Lock ব্যবহার করুন।"
        )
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
            } ?: return ActionResult.Failed("এই ডিভাইসে টর্চলাইট হার্ডওয়্যার পাওয়া যায়নি।")

            camManager.setTorchMode(cameraId, turnOn)
            ActionResult.Verified(if (turnOn) "টর্চলাইট চালু করা হয়েছে" else "টর্চলাইট বন্ধ করা হয়েছে")
        } catch (_: Exception) {
            ActionResult.Failed("টর্চলাইট নিয়ন্ত্রণ ব্যর্থ হয়েছে (ক্যামেরা অন্য অ্যাপে ব্যবহার হচ্ছে কি না দেখুন)।")
        }
    }

    private fun adjustVolume(action: String): ActionResult {
        return try {
            val am = context.getSystemService(AudioManager::class.java)
            when (action) {
                "down" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Verified("মিডিয়া ভলিউম কমানো হয়েছে")
                }
                "mute" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Verified("সাউন্ড মিউট করা হয়েছে")
                }
                "unmute" -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Verified("সাউন্ড আনমিউট করা হয়েছে")
                }
                else -> {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    ActionResult.Verified("মিডিয়া ভলিউম বাড়ানো হয়েছে")
                }
            }
        } catch (_: Exception) {
            ActionResult.Failed("ভলিউম পরিবর্তন করা যায়নি।")
        }
    }

    private fun adjustBrightness(action: String): ActionResult {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return ActionResult.Failed("ব্রাইটনেস নিয়ন্ত্রণের জন্য 'Modify system settings' অনুমতি চালু করুন (সেটিংস খোলা হয়েছে)।")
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
            ActionResult.Verified("স্ক্রিনের আলো $percent% করা হয়েছে")
        } catch (_: Exception) {
            ActionResult.Failed("ব্রাইটনেস পরিবর্তন করা যায়নি।")
        }
    }

    private fun toggleDoNotDisturb(enable: Boolean): ActionResult {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return ActionResult.Failed("Do Not Disturb নিয়ন্ত্রণের জন্য অনুমতির পর্দা খোলা হয়েছে—দয়া করে SAMI অনুমোদন দিন।")
        }
        nm.setInterruptionFilter(
            if (enable) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        return ActionResult.Verified(if (enable) "Do Not Disturb চালু করা হয়েছে" else "Do Not Disturb বন্ধ করা হয়েছে")
    }

    private fun launchSettingsIntent(action: String, verifiedMsg: String): ActionResult {
        return try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ActionResult.Verified(verifiedMsg)
        } catch (_: Exception) {
            ActionResult.Failed("সেটিংস পর্দা খোলা যায়নি।")
        }
    }

    private fun openDialer(query: String): ActionResult {
        val cleaned = query.trim()
        val telUri = if (cleaned.any { it.isDigit() }) {
            Uri.parse("tel:${Uri.encode(cleaned.filter { it.isDigit() || it == '+' })}")
        } else {
            Uri.parse("tel:")
        }
        return try {
            context.startActivity(Intent(Intent.ACTION_DIAL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ActionResult.Verified("ডায়ালার খোলা হয়েছে")
        } catch (_: Exception) {
            ActionResult.Failed("ফোন ডায়ালার খোলা যায়নি।")
        }
    }

    private fun performSwipe(direction: String): ActionResult {
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("সোয়াপ করতে SAMI Accessibility Service চালু করুন।")
        return if (service.performSwipe(direction)) {
            ActionResult.Verified("$direction দিকে সোয়াপ করা হয়েছে")
        } else {
            ActionResult.Failed("সোয়াপ জেসচার চালানো যায়নি।")
        }
    }

    private fun openApp(appName: String): ActionResult {
        val cleaned = appName.trim()
        if (cleaned.isBlank()) return ActionResult.Failed("অ্যাপের নাম উল্লেখ করা হয়নি।")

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
        } ?: return ActionResult.Failed("\"$cleaned\" অ্যাপটি ফোনে খুঁজে পাওয়া যায়নি।")

        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return ActionResult.Failed("\"$cleaned\" চালু করা যাচ্ছে না।")
        return try {
            context.startActivity(launch)
            ActionResult.Verified("${match.loadLabel(pm)} খোলা হয়েছে")
        } catch (_: Exception) {
            ActionResult.Failed("\"$cleaned\" খোলা যায়নি।")
        }
    }

    private fun goHome(): ActionResult {
        val service = SamiAccessibilityService.instance
        if (service != null && service.goHome()) {
            return ActionResult.Verified("হোম স্ক্রিনে ফেরা হয়েছে")
        }
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(home)
        return ActionResult.Verified("হোম ইন্টেন্ট পাঠানো হয়েছে")
    }

    private fun openUrl(rawUrl: String): ActionResult {
        val safeUrl = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ActionResult.Verified("ওয়েবসাইট খোলা হয়েছে: $safeUrl")
    }

    private fun webSearch(query: String): ActionResult {
        if (query.isBlank()) return ActionResult.Failed("খোঁজার বিষয় উল্লেখ করা হয়নি।")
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
        return ActionResult.Verified("নোট সংরক্ষিত হয়েছে")
    }

    private suspend fun readNotifications(): ActionResult {
        if (SamiNotificationListener.isConnected.value) {
            val items = SamiNotificationListener.readLatestNotifications()
            if (items.isEmpty()) {
                return ActionResult.Verified("স্যার, এই মুহূর্তে কোনো নতুন বা অপঠিত নোটিফিকেশন নেই।")
            }
            val lines = items.take(6).mapIndexed { idx, item ->
                val detail = listOf(item.title, item.text)
                    .filter { it.isNotBlank() }
                    .joinToString(" — ")
                    .take(120)
                "${BengaliDateTime.toBengaliDigits(idx + 1)}) ${item.appLabel}: $detail"
            }
            val summary = "স্যার, আপনার ${BengaliDateTime.toBengaliDigits(items.size)}টি নোটিফিকেশন এসেছে:\n${lines.joinToString("\n")}"
            return ActionResult.Verified(summary)
        }

        val service = SamiAccessibilityService.instance
        if (service != null) {
            service.openNotifications()
            delay(750L)
            val screenText = service.captureVisibleText()
            delay(150L)
            service.goBack()
            if (screenText.isNotBlank()) {
                return ActionResult.Verified(
                    "নোটিফিকেশন প্যানেল থেকে পড়ে শোনাচ্ছি, স্যার: ${screenText.take(360)}\n(আরও পরিষ্কারভাবে ব্যাকগ্রাউন্ডে পড়তে অনুমতি মেনু থেকে Notification Access চালু করে নিন।)"
                )
            }
        }

        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return ActionResult.Failed(
            "নোটিফিকেশন পড়ে শোনাতে SAMI-কে Notification Access অনুমতি দিন—সেটিংস খুলে দিয়েছি, তালিকা থেকে SAMI চালু করুন, স্যার।"
        )
    }

    private suspend fun clearNotifications(): ActionResult {
        if (SamiNotificationListener.isConnected.value && SamiNotificationListener.clearAllNotifications()) {
            return ActionResult.Verified("সব নোটিফিকেশন পরিষ্কার করা হয়েছে, স্যার।")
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
                ActionResult.Verified("সব নোটিফিকেশন পরিষ্কার করা হয়েছে, স্যার।")
            } else {
                ActionResult.Failed("নোটিফিকেশন ক্লিয়ার বাটনটি খুঁজে পাওয়া যায়নি—Notification Access চালু করলে সরাসরি পরিষ্কার করতে পারব।")
            }
        }
        return ActionResult.Failed("নোটিফিকেশন মুছতে Notification Access বা Accessibility অনুমতি চালু করুন, স্যার।")
    }

    private suspend fun setAlarm(params: Map<String, String>): ActionResult {
        val hour = (params["hour"]?.toIntOrNull() ?: return ActionResult.Failed("অ্যালার্মের ঘণ্টা সঠিক নয়।")).coerceIn(0, 23)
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
            ActionResult.Verified("${timeBn}-এ অ্যালার্ম সেট করা সম্পন্ন হয়েছে, স্যার।")
        } catch (_: Exception) {
            ActionResult.Failed("ডিফল্ট ঘড়ি অ্যাপ পাওয়া যায়নি বা অ্যালার্ম সেট করা যায়নি।")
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
            ActionResult.Verified("${BengaliDateTime.toBengaliDigits(mins)} মিনিটের টাইমার চালু করা হয়েছে, স্যার।")
        } catch (_: Exception) {
            ActionResult.Failed("ঘড়ি অ্যাপ পাওয়া যায়নি বা টাইমার সেট করা যায়নি।")
        }
    }

    private fun controlMedia(command: String): ActionResult {
        val keyCode = when (command.lowercase()) {
            "play", "pause", "toggle" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return ActionResult.Failed("অজানা মিডিয়া কমান্ড: $command")
        }
        val audioManager = context.getSystemService(AudioManager::class.java)
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return ActionResult.Verified("মিডিয়া নিয়ন্ত্রণ ($command) পাঠানো হয়েছে")
    }

    private fun copyToClipboard(text: String): ActionResult {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("SAMI", text))
        return ActionResult.Verified("ক্লিপবোর্ডে কপি করা হয়েছে")
    }

    private fun tapByText(targetText: String): ActionResult {
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("Accessibility অনুমতি চালু নেই।")
        return if (service.clickNodeByText(targetText)) {
            ActionResult.Verified("\"$targetText\" ট্যাপ করা হয়েছে")
        } else {
            ActionResult.Failed("স্ক্রিনে \"$targetText\" খুঁজে পাওয়া যায়নি।")
        }
    }

    private fun scrollScreen(direction: String): ActionResult {
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("Accessibility অনুমতি চালু নেই।")
        val ok = service.scroll(forward = direction.lowercase() != "up")
        return if (ok) ActionResult.Verified("স্ক্রল করা হয়েছে") else ActionResult.Failed("স্ক্রল করা যায়নি।")
    }

    private fun inputText(text: String): ActionResult {
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("Accessibility অনুমতি চালু নেই।")
        return if (service.setTextOnFocusedInput(text)) {
            ActionResult.Verified("টেক্সট ইনপুট করা হয়েছে")
        } else {
            ActionResult.Failed("কোনো সক্রিয় ইনপুট বক্স পাওয়া যায়নি।")
        }
    }

    private fun readScreen(): ActionResult {
        if (!vault.getBoolean(SecureVault.KEY_SCREEN_READ_CONSENT, false)) {
            return ActionResult.Failed("স্ক্রিন পড়ার জন্য Privacy & Permissions থেকে স্পষ্ট সম্মতি চালু করুন।")
        }
        val service = SamiAccessibilityService.instance
            ?: return ActionResult.Failed("Accessibility সার্ভিস চালু নেই।")
        val text = service.captureVisibleText()
        return if (text.isNotBlank()) ActionResult.Verified("স্ক্রিন পাঠ: ${text.take(300)}")
        else ActionResult.Failed("স্ক্রিনে কোনো পাঠযোগ্য লেখা পাওয়া যায়নি।")
    }
}

