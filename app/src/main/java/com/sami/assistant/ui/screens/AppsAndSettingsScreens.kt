package com.sami.assistant.ui.screens

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sami.assistant.BuildConfig
import com.sami.assistant.ai.GeminiProvider
import com.sami.assistant.automation.SamiAccessibilityService
import com.sami.assistant.automation.SamiNotificationListener
import com.sami.assistant.ui.SamiColors
import com.sami.assistant.ui.SamiViewModel

@Composable
fun ConnectedAppsScreen(vm: SamiViewModel) {
    val notifs by SamiNotificationListener.recentNotifications.collectAsState()
    val notifConnected by SamiNotificationListener.isConnected.collectAsState()
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize().background(SamiColors.DeepBlack).padding(16.dp)) {
        Text("সংযুক্ত অ্যাপস ও সরাসরি নিয়ন্ত্রণ", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
        Text("WhatsApp, Messenger, Facebook, Telegram, SMS ও Call সবই অটো-অনুমোদিত—কমান্ড দিলেই সরাসরি কাজ সম্পন্ন হয়।", color = SamiColors.TextMuted, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))

        if (!notifConnected) {
            Button(onClick = {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("নোটিফিকেশন ও মেসেজ পড়ার অনুমতি দিন") }
        }

        Spacer(Modifier.height(10.dp))
        Button(onClick = {
            vm.sendUserPrompt("কী কী নোটিফিকেশন এসেছে পড়ো")
        }) { Text("নোটিফিকেশন পড়ে শোনান") }

        Spacer(Modifier.height(12.dp))
        Text("সাম্প্রতিক নোটিফিকেশন (${notifs.size})", color = SamiColors.CyanGlow)
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(notifs) { n ->
                Column(modifier = Modifier.fillMaxWidth().background(SamiColors.DarkNavy).padding(10.dp)) {
                    Text("${n.title} (${n.packageName})", color = SamiColors.SoftBlue, fontSize = 12.sp)
                    Text(n.text, color = SamiColors.TextPrimary, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun ApiSettingsScreen(vm: SamiViewModel) {
    val savedKey by vm.apiKeyState.collectAsState()
    val savedModel by vm.selectedModel.collectAsState()
    val testResult by vm.apiTestResult.collectAsState()
    val isTesting by vm.isTestingApi.collectAsState()
    val context = LocalContext.current

    var keyInput by remember(savedKey) { mutableStateOf(savedKey) }
    var modelInput by remember(savedModel) { mutableStateOf(savedModel) }
    var savedNotice by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SamiColors.DeepBlack)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("AI ও API সেটিংস", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
        Text(
            "বুদ্ধিমত্তাভিত্তিক AI চ্যাটের জন্য আপনার Google AI Studio ফ্রি Gemini API Key দিন (ফোন Keystore-এ এনক্রিপ্টেড থাকে)। অফলাইন কমান্ড Key ছাড়াও সবসময় কাজ করে।",
            color = SamiColors.TextMuted,
            fontSize = 12.sp
        )

        OutlinedButton(onClick = {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }) {
            Text("ফ্রি Gemini API Key সংগ্রহ করুন (Google AI Studio)", fontSize = 12.sp)
        }

        OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it; savedNotice = false },
            label = { Text("Gemini API Key (AIza...)") },
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (showKey) "Key লুকান" else "Key দেখুন"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Text("কার্যকর Gemini মডেল নির্বাচন করুন:", color = SamiColors.TextPrimary, fontWeight = FontWeight.Medium)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GeminiProvider.AVAILABLE_MODELS.forEach { m ->
                FilterChip(
                    selected = modelInput == m,
                    onClick = { modelInput = m },
                    label = {
                        val suffix = when (m) {
                            "gemini-4-hydrogen" -> " (সবচেয়ে স্মার্ট ও দ্রুত · প্রস্তাবিত)"
                            "gemini-3.5-flash-lite" -> " (অতি হালকা ও ফ্রি-ফ্রেন্ডলি)"
                            else -> " (দ্রুত ও স্থিতিশীল)"
                        }
                        Text("$m$suffix", fontSize = 12.sp)
                    }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.testAndSaveApiKey(keyInput, modelInput); savedNotice = true },
                enabled = !isTesting
            ) {
                Text(if (isTesting) "পরীক্ষা হচ্ছে..." else "সংরক্ষণ ও পরীক্ষা করুন")
            }
            OutlinedButton(onClick = { vm.saveApiSettings(keyInput, modelInput); savedNotice = true }) {
                Text("শুধু সংরক্ষণ")
            }
        }

        testResult?.let { (ok, msg) ->
            Text(
                text = msg,
                color = if (ok) SamiColors.SuccessGreen else SamiColors.DangerRed,
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SamiColors.DarkNavy)
                    .border(1.dp, if (ok) SamiColors.SuccessGreen.copy(alpha = 0.5f) else SamiColors.DangerRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(10.dp)
            )
        }
        if (savedNotice && testResult == null && !isTesting) {
            Text("সেটিংস নিরাপদে সংরক্ষিত হয়েছে।", color = SamiColors.SuccessGreen, fontSize = 12.sp)
        }
    }
}

@Composable
fun PrivacyAndPermissionsScreen(vm: SamiViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val screenConsent by vm.screenReadConsent.collectAsState()
    var refreshTick by remember { mutableIntStateOf(0) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshTick++
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasMic = remember(refreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val hasCam = remember(refreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val hasNotif = remember(refreshTick) {
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val hasCall = remember(refreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    }
    val hasContacts = remember(refreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }
    val hasSms = remember(refreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
    }
    val canAccessibility = remember(refreshTick) { SamiAccessibilityService.instance != null }
    val canNotificationRead by SamiNotificationListener.isConnected.collectAsState()
    val canWriteSettings = remember(refreshTick) { Settings.System.canWrite(context) }
    val canDnd = remember(refreshTick) {
        context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true
    }
    val canOverlay = remember(refreshTick) { Settings.canDrawOverlays(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SamiColors.DeepBlack)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("পূর্ণ সিস্টেম কন্ট্রোল ও অটো-অনুমতি", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
        Text(
            "একবার এই অনুমতিগুলো চালু করে দিলে সামি কোনো প্রশ্ন ছাড়াই কল, এসএমএস, হোয়াটসঅ্যাপ, মেসেঞ্জার, ফেসবুক ও সিস্টেম নিয়ন্ত্রণ সরাসরি করবে:",
            color = SamiColors.TextMuted,
            fontSize = 12.sp
        )

        val allRuntimeGranted = hasMic && hasCam && hasNotif && hasCall && hasContacts && hasSms
        PermissionActionCard(
            title = "১. মাইক্রোফোন, সরাসরি কল, কন্টাক্ট, SMS, ক্যামেরা ও বিজ্ঞপ্তি",
            status = if (allRuntimeGranted) "সবগুলো চালু আছে ✓" else "অনুমতি প্রয়োজন (১-ট্যাপে সব দিন)",
            isGranted = allRuntimeGranted,
            buttonLabel = "সব অটো-অনুমতি একসাথে দিন",
            onClick = {
                val perms = buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    add(Manifest.permission.CAMERA)
                    add(Manifest.permission.CALL_PHONE)
                    add(Manifest.permission.READ_CONTACTS)
                    add(Manifest.permission.SEND_SMS)
                    add(Manifest.permission.READ_SMS)
                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                }.toTypedArray()
                permLauncher.launch(perms)
            }
        )

        PermissionActionCard(
            title = "২. Accessibility Service (WhatsApp/Messenger/FB অটো-সেন্ড, লক, অ্যালার্ম, স্ক্রিন)",
            status = if (canAccessibility) "চালু আছে ✓" else "বন্ধ আছে",
            isGranted = canAccessibility,
            buttonLabel = "Accessibility সেটিংস খুলুন",
            onClick = {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        )

        PermissionActionCard(
            title = "৩. Notification Access (নোটিফিকেশন ও মেসেজ পড়ে শোনানো)",
            status = if (canNotificationRead) "চালু আছে ✓" else "বন্ধ আছে (চালু করলে পপআপ ছাড়াই সব নোটিফিকেশন পড়ে শোনাবে)",
            isGranted = canNotificationRead,
            buttonLabel = "Notification Access সেটিংস খুলুন",
            onClick = {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        )

        PermissionActionCard(
            title = "৪. সিস্টেম সেটিংস পরিবর্তন (স্ক্রিনের আলো / ব্রাইটনেস)",
            status = if (canWriteSettings) "চালু আছে ✓" else "অনুমতি প্রয়োজন",
            isGranted = canWriteSettings,
            buttonLabel = "Modify System Settings খুলুন",
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        )

        PermissionActionCard(
            title = "৫. Do Not Disturb নিয়ন্ত্রণ (নীরব মোড)",
            status = if (canDnd) "চালু আছে ✓" else "অনুমতি প্রয়োজন",
            isGranted = canDnd,
            buttonLabel = "DND অনুমতি খুলুন",
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        )

        PermissionActionCard(
            title = "৬. Display Over Other Apps (লক-স্ক্রিনে সাড়া)",
            status = if (canOverlay) "চালু আছে ✓" else "সুপারিশকৃত",
            isGranted = canOverlay,
            buttonLabel = "Overlay অনুমতি খুলুন",
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        )

        PermissionActionCard(
            title = "৭. ডিফল্ট ডিজিটাল অ্যাসিস্ট্যান্ট (পাওয়ার বাটন দিয়ে সামি)",
            status = "সিস্টেম থেকে সেট করুন",
            isGranted = true,
            buttonLabel = "ডিফল্ট অ্যাসিস্ট্যান্ট সেটিংস",
            onClick = {
                val intent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }.onFailure {
                    context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("স্ক্রিনের লেখা পড়ার স্পষ্ট সম্মতি", color = SamiColors.TextPrimary, modifier = Modifier.weight(1f))
            Switch(checked = screenConsent, onCheckedChange = { vm.setScreenReadConsent(it) })
        }

        Text("Xiaomi Redmi 15 (HyperOS 3) ব্যাটারি ও লক-স্ক্রিন নির্দেশিকা:", color = SamiColors.CyanGlow, fontWeight = FontWeight.SemiBold)
        Text(
            "ব্যাকগ্রাউন্ডে ভয়েস সার্ভিস স্থায়ী রাখতে ও Restricted Settings খুলতে App Info-তে উপরের ডানদিকের ⋮ মেনু থেকে 'Allow restricted settings' অন করুন, Battery saver → 'No restrictions', 'Autostart' এবং 'Show on Lock screen' সক্রিয় করুন।",
            color = SamiColors.TextMuted,
            fontSize = 12.sp
        )
        OutlinedButton(onClick = {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }) { Text("অ্যাপ ব্যাটারি ও Restricted সেটিংস খুলুন") }
    }
}

@Composable
private fun PermissionActionCard(
    title: String,
    status: String,
    isGranted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SamiColors.DarkNavy)
            .padding(12.dp)
    ) {
        Text(title, color = SamiColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Spacer(Modifier.height(4.dp))
        Text(status, color = if (isGranted) SamiColors.SuccessGreen else SamiColors.DangerRed, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onClick) {
            Text(buttonLabel, fontSize = 12.sp)
        }
    }
}

@Composable
fun AssistantSettingsScreen(vm: SamiViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val syncBaseUrl by vm.syncBaseUrl.collectAsState()
    val githubRepo by vm.githubRepoSlug.collectAsState()
    val syncStatus by vm.syncStatusLabel.collectAsState()
    val isSyncing by vm.isSyncing.collectAsState()
    val updateInfo by vm.updateInfo.collectAsState()
    val remoteConfig by vm.remoteConfig.collectAsState()
    val isDownloading by vm.isDownloadingUpdate.collectAsState()
    val downloadProgress by vm.downloadProgress.collectAsState()

    var urlInput by remember(syncBaseUrl) { mutableStateOf(syncBaseUrl) }
    var repoInput by remember(githubRepo) { mutableStateOf(githubRepo) }
    var resumeTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val canInstall = remember(resumeTick, isSyncing, isDownloading) { vm.canInstallUpdates() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SamiColors.DeepBlack)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("অ্যাসিস্ট্যান্ট ও অটো-আপডেট সেটিংস", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
        Text("• ওয়েক-ওয়ার্ড: \"সামি\" (অপরিবর্তনীয়)", color = SamiColors.TextPrimary)
        Text("• প্রাথমিক ভাষা: বাংলা (বাংলাদেশ) · সম্বোধন: স্যার", color = SamiColors.TextPrimary)
        Text("• বর্তমান অ্যাপ ভার্সন: v${BuildConfig.VERSION_NAME} (রিমোট কনফিগ v${remoteConfig?.configVersion ?: 3})", color = SamiColors.CyanGlow, fontSize = 13.sp)
        Text("• অফলাইন মোড: API Key না থাকলেও স্ক্রিন/টর্চ/ভলিউম/নোট/খসড়া কমান্ড কাজ করে", color = SamiColors.TextMuted, fontSize = 13.sp)

        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SamiColors.DarkNavy)
                .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("রিপাবলিশ রিমোট সিঙ্ক ও ১-ট্যাপ ইন-অ্যাপ আপডেট", color = SamiColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(syncStatus, color = SamiColors.CyanGlow, fontSize = 12.sp)

            OutlinedTextField(
                value = repoInput,
                onValueChange = { repoInput = it },
                label = { Text("GitHub রিপো (উদাহরণ: username/sami-redmi15-android)", fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text("রিমোট সিঙ্ক সার্ভার URL (https://...)", fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.saveSyncSettings(urlInput, repoInput) },
                    enabled = !isSyncing
                ) {
                    Text(if (isSyncing) "যাচাই হচ্ছে..." else "সিঙ্ক ও আপডেট খুঁজুন", fontSize = 12.sp)
                }
                if (!canInstall) {
                    OutlinedButton(onClick = { vm.openInstallPermissionSettings() }) {
                        Text("ইনস্টল অনুমতি দিন", fontSize = 12.sp)
                    }
                }
            }

            updateInfo?.let { upd ->
                if (upd.hasUpdate) {
                    Button(
                        onClick = { vm.installAvailableUpdate() },
                        enabled = !isDownloading,
                        colors = ButtonDefaults.buttonColors(containerColor = SamiColors.SuccessGreen)
                    ) {
                        Text(
                            text = if (isDownloading) "ডাউনলোড হচ্ছে: $downloadProgress%" else "১-ট্যাপে আপডেট ইনস্টল করুন (v${upd.latestVersionName})",
                            color = SamiColors.DeepBlack,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = "টিপস: পুরোনো ভার্সন থেকে আপডেটে 'package conflicts' দেখালে শুধু একবার আগের অ্যাপটি Uninstall করে নতুনটি দিন—পরের সব আপডেট সরাসরি কাজ করবে।",
                        color = SamiColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
                upd.releasePageUrl?.let { relUrl ->
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(relUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) {
                        Text("GitHub Release পেজ খুলুন", fontSize = 12.sp)
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Button(
            onClick = { vm.stopSpeakingOrAction() },
            colors = ButtonDefaults.buttonColors(containerColor = SamiColors.DangerRed)
        ) { Text("সকল কাজ ও কণ্ঠস্বর এখনই থামান", color = SamiColors.TextPrimary) }
    }
}
