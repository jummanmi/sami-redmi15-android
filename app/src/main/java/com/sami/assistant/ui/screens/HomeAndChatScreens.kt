package com.sami.assistant.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sami.assistant.automation.CameraPresenceState
import com.sami.assistant.core.BengaliDateTime
import com.sami.assistant.data.ConversationEntity
import com.sami.assistant.ui.SamiColors
import com.sami.assistant.ui.SamiViewModel
import com.sami.assistant.ui.components.VoiceOrb
import com.sami.assistant.ui.components.bengaliStatusLabel

private val HOME_QUICK_COMMANDS = listOf(
    "সামি",
    "এখন সময় কত?",
    "টর্চ জ্বালাও",
    "নোট রাখো বিকেলে বাজার করতে হবে",
    "রিমাইন্ডার দাও সন্ধ্যায় ঔষধ খাওয়া",
    "YouTube খোলো",
    "স্ক্রিন লক করো",
    "ভলিউম বাড়াও"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    vm: SamiViewModel,
    onOpenChat: () -> Unit,
    onOpenApi: () -> Unit,
    onOpenVoice: () -> Unit
) {
    val status by vm.status.collectAsState()
    val bgListening by vm.backgroundListening.collectAsState()
    val handsFree by vm.handsFreeEnabled.collectAsState()
    val ttsEnabled by vm.ttsEnabled.collectAsState()
    val proactiveCare by vm.proactiveCareEnabled.collectAsState()
    val cameraGuardEnabled by vm.cameraGuardEnabled.collectAsState()
    val cameraState by vm.cameraState.collectAsState()
    val cameraError by vm.cameraError.collectAsState()
    val needsCamPrompt by vm.needsCameraPermissionPrompt.collectAsState()
    val voiceProfile by vm.voiceProfile.collectAsState()
    val persona by vm.persona.collectAsState()
    val apiKeyState by vm.apiKeyState.collectAsState()
    val voiceNotice by vm.voiceNotice.collectAsState()
    val needsMicPrompt by vm.needsMicPermissionPrompt.collectAsState()
    val updateInfo by vm.updateInfo.collectAsState()
    val remoteConfig by vm.remoteConfig.collectAsState()
    val isDownloadingUpdate by vm.isDownloadingUpdate.collectAsState()
    val downloadProgress by vm.downloadProgress.collectAsState()
    val messages by vm.messages.collectAsState()
    val tasks by vm.tasks.collectAsState()

    var inputText by remember { mutableStateOf("") }
    var stonicHudOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.consumeMicPermissionPrompt()
        if (granted) {
            vm.startManualVoiceCapture()
        }
    }

    val camPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.consumeCameraPermissionPrompt()
        if (granted) {
            vm.toggleCameraGuard(true)
        }
    }

    LaunchedEffect(needsMicPrompt) {
        if (needsMicPrompt) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(needsCamPrompt) {
        if (needsCamPrompt) {
            camPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size)
        }
    }

    if (stonicHudOpen) {
        StonicHudDialog(
            status = status,
            latestReply = messages.lastOrNull { it.role == "SAMI" }?.text
                ?: "স্যার, আমি প্রস্তুত আছি। মাইকে ট্যাপ করে বলুন।",
            ttsEnabled = ttsEnabled,
            handsFree = handsFree,
            onMicClick = { vm.startManualVoiceCapture() },
            onStopClick = { vm.stopSpeakingOrAction() },
            onToggleTts = { vm.setTtsEnabled(!ttsEnabled) },
            onDismiss = { stonicHudOpen = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SamiColors.DeepBlack)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp)
        ) {
            // Hero Voice Assistant Card matching Web Preview
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(SamiColors.DarkNavy)
                        .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "ওয়েক-ওয়ার্ড: \"সামি\" · অফলাইন ও Gemini হাইব্রিড",
                            color = SamiColors.TextMuted,
                            fontSize = 11.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "স্বাগতম — আমি সামি (SAMI)",
                            color = SamiColors.TextPrimary,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { stonicHudOpen = true },
                            colors = ButtonDefaults.buttonColors(containerColor = SamiColors.SoftBlue),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = SamiColors.DeepBlack, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("স্টনিক HUD", color = SamiColors.DeepBlack, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        HomeStatusChip(
                            active = handsFree,
                            label = if (handsFree) "একটানা কথা: চালু ✓" else "একটানা কথা: বন্ধ",
                            icon = { Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            onClick = { vm.setHandsFree(!handsFree) }
                        )

                        HomeStatusChip(
                            active = proactiveCare,
                            label = if (proactiveCare) "নিজে থেকে খোঁজ: চালু ✓" else "নিজে থেকে খোঁজ: বন্ধ",
                            icon = { Icon(Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            onClick = { vm.setProactiveCare(!proactiveCare) }
                        )

                        HomeStatusChip(
                            active = ttsEnabled,
                            label = if (ttsEnabled) "কণ্ঠ: চালু ✓" else "কণ্ঠ: বন্ধ",
                            inactiveTint = Color(0xFFFCA5A5),
                            icon = {
                                Icon(
                                    if (ttsEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                            },
                            onClick = { vm.setTtsEnabled(!ttsEnabled) }
                        )

                        Button(
                            onClick = { vm.stopSpeakingOrAction() },
                            colors = ButtonDefaults.buttonColors(containerColor = SamiColors.DangerRed),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "থামো", tint = Color.White, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("থামো", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    VoiceOrb(
                        status = status,
                        orbSize = 188.dp,
                        onClick = { vm.startManualVoiceCapture() }
                    )

                    Spacer(Modifier.height(10.dp))

                    val voiceShortName = when (voiceProfile) {
                        "Puck" -> "Puck (প্রাণবন্ত)"
                        "Charon" -> "Charon (গম্ভীর)"
                        "Fenrir" -> "Fenrir (দৃঢ়)"
                        else -> "Kore (তরুণী)"
                    }
                    val personaLabel = when (persona) {
                        "jarvis" -> "JARVIS সচিব"
                        "friend" -> "স্মার্ট বন্ধু"
                        "mentor" -> "মেন্টর"
                        else -> "স্টনিক আবেগী মুড"
                    }
                    val pendingCount = tasks.count { !it.isCompleted }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (bgListening) "ওয়েক-ওয়ার্ড: চালু ✓ · " else "অরবে ট্যাপ করে বলুন · ",
                            color = if (bgListening) SamiColors.SuccessGreen else SamiColors.TextMuted,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "কণ্ঠ: $voiceShortName",
                            color = SamiColors.CyanGlow,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable { onOpenVoice() }
                        )
                        Text(
                            text = " · $personaLabel · বাকি কাজ: ${BengaliDateTime.toBengaliDigits(pendingCount)}টি",
                            color = SamiColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Real Native Camera Presence Guard Card (Matches Screenshot 2 of Web Preview)
                    val camStatusText = when {
                        cameraError != null -> cameraError!!
                        cameraState == CameraPresenceState.PRESENT -> "সামনে আছেন ✓"
                        cameraState == CameraPresenceState.AWAY -> "সামনে নেই · খোঁজ নিচ্ছে"
                        cameraState == CameraPresenceState.STARTING -> "ক্যামেরা চালু হচ্ছে..."
                        else -> "ক্যামেরা বন্ধ"
                    }
                    val camStatusColor = when {
                        cameraError != null -> Color(0xFFFBBF24)
                        cameraState == CameraPresenceState.PRESENT -> SamiColors.SuccessGreen
                        cameraState == CameraPresenceState.AWAY -> Color(0xFFFDE68A)
                        else -> SamiColors.TextMuted
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(SamiColors.DeepBlack)
                            .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                            .clickable { vm.toggleCameraGuard(!cameraGuardEnabled) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SamiColors.DarkNavy)
                                    .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = if (cameraGuardEnabled) SamiColors.CyanGlow else SamiColors.TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ক্যামেরা প্রহরা (না দেখলে খুঁজবে)",
                                    color = SamiColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = camStatusText,
                                    color = camStatusColor,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        HomeStatusChip(
                            active = cameraGuardEnabled,
                            label = if (cameraGuardEnabled) "চালু ✓" else "বন্ধ",
                            icon = { Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(13.dp)) },
                            onClick = { vm.toggleCameraGuard(!cameraGuardEnabled) }
                        )
                    }

                    // Inline API Key helper card when key is not saved yet
                    if (apiKeyState.isBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0E1B33))
                                .border(1.dp, SamiColors.SoftBlue.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "আসল তরুণী AI কণ্ঠ ও পূর্ণ চ্যাটের জন্য ফ্রি Gemini Key দিন",
                                    color = SamiColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "অফলাইন কমান্ড (টর্চ, লক, নোট, রিমাইন্ডার) এখনই চালু আছে।",
                                    color = SamiColors.TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = onOpenApi,
                                colors = ButtonDefaults.buttonColors(containerColor = SamiColors.SoftBlue),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Key, contentDescription = null, tint = SamiColors.DeepBlack, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("API দিন", color = SamiColors.DeepBlack, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    updateInfo?.takeIf { it.hasUpdate }?.let { upd ->
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0A2E23))
                                .border(1.dp, SamiColors.SuccessGreen.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "নতুন ভার্সন v${upd.latestVersionName} পাওয়া গেছে!",
                                    color = Color(0xFFA7F3D0),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isDownloadingUpdate) "ডাউনলোড হচ্ছে: ${BengaliDateTime.toBengaliDigits(downloadProgress)}%" else "ZIP ছাড়াই সরাসরি ইনস্টল করুন",
                                    color = SamiColors.TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { vm.installAvailableUpdate() },
                                enabled = !isDownloadingUpdate,
                                colors = ButtonDefaults.buttonColors(containerColor = SamiColors.SuccessGreen),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = SamiColors.DeepBlack, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isDownloadingUpdate) "$downloadProgress%" else "আপডেট", color = SamiColors.DeepBlack, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    voiceNotice?.let { notice ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = notice,
                            color = Color(0xFFFDE68A),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF3B2A12))
                                .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    val activeQuickCmds = remoteConfig?.quickCommands?.takeIf { it.isNotEmpty() } ?: HOME_QUICK_COMMANDS
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        activeQuickCmds.forEach { cmd ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(SamiColors.SurfaceNavy)
                                    .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(12.dp))
                                    .clickable { vm.sendUserPrompt(cmd) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(text = cmd, color = SamiColors.TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "সাম্প্রতিক কথোপকথন",
                        color = SamiColors.CyanGlow,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = onOpenChat, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                        Text("পূর্ণ চ্যাট দেখুন →", color = SamiColors.SoftBlue, fontSize = 12.sp)
                    }
                }
            }

            if (messages.isEmpty()) {
                val greetingText = remoteConfig?.greetingBn?.takeIf { it.isNotBlank() }
                    ?: "আসসালামু আলাইকুম, স্যার! আমি সামি। উপরের যেকোনো বাটনে চাপ দিন অথবা নিচে লিখে বা মাইকে কথা বলুন।"
                item {
                    ChatBubble(
                        msg = ConversationEntity(
                            role = "SAMI",
                            text = greetingText
                        ),
                        onReplay = { vm.replaySpeech(greetingText) }
                    )
                }
            } else {
                items(messages.takeLast(8)) { msg ->
                    ChatBubble(
                        msg = msg,
                        onReplay = if (msg.role == "SAMI") { { vm.replaySpeech(msg.text) } } else null
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(SamiColors.DarkNavy)
                .border(1.dp, SamiColors.BorderNavy)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("সামিকে বাংলা বা ইংরেজিতে লিখুন...", fontSize = 13.sp) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    if (inputText.isNotBlank()) {
                        vm.sendUserPrompt(inputText)
                        inputText = ""
                    }
                },
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(SamiColors.SurfaceNavy)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "পাঠান", tint = SamiColors.SoftBlue)
            }
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = { vm.startManualVoiceCapture() },
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(if (status == "Listening") SamiColors.CyanGlow else SamiColors.SoftBlue)
            ) {
                Icon(Icons.Default.Mic, contentDescription = "ভয়েস ইনপুট", tint = SamiColors.DeepBlack)
            }
        }
    }
}

@Composable
private fun HomeStatusChip(
    active: Boolean,
    label: String,
    inactiveTint: Color = SamiColors.TextMuted,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    val borderColor = if (active) SamiColors.SuccessGreen.copy(alpha = 0.6f) else SamiColors.BorderNavy
    val bgColor = if (active) SamiColors.SuccessGreen.copy(alpha = 0.16f) else SamiColors.DeepBlack
    val contentColor = if (active) Color(0xFFA7F3D0) else inactiveTint

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (active) SamiColors.SuccessGreen else Color(0xFF64748B))
        )
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            icon()
        }
        Text(
            text = label,
            color = contentColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun StonicHudDialog(
    status: String,
    latestReply: String,
    ttsEnabled: Boolean,
    handsFree: Boolean,
    onMicClick: () -> Unit,
    onStopClick: () -> Unit,
    onToggleTts: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF030712))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("SAMI · স্টনিক HUD", color = SamiColors.CyanGlow, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(bengaliStatusLabel(status), color = SamiColors.TextMuted, fontSize = 12.sp)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = SamiColors.TextPrimary)
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                VoiceOrb(status = status, orbSize = 232.dp, onClick = onMicClick)
                Spacer(Modifier.height(18.dp))
                Text(
                    text = latestReply,
                    color = SamiColors.TextPrimary,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SamiColors.DarkNavy)
                        .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(16.dp))
                        .padding(16.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (handsFree) "একটানা কথা: চালু · অরবে ট্যাপ করে বলুন" else "অরব বা মাইকে ট্যাপ করে নির্দেশ দিন",
                    color = SamiColors.TextMuted,
                    fontSize = 12.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = onToggleTts) {
                    Icon(if (ttsEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (ttsEnabled) "কণ্ঠ চালু" else "নিঃশব্দ")
                }
                Button(
                    onClick = onMicClick,
                    colors = ButtonDefaults.buttonColors(containerColor = SamiColors.SoftBlue)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null, tint = SamiColors.DeepBlack)
                    Spacer(Modifier.width(6.dp))
                    Text("কথা বলুন", color = SamiColors.DeepBlack, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onStopClick,
                    colors = ButtonDefaults.buttonColors(containerColor = SamiColors.DangerRed)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(4.dp))
                    Text("থামো", color = Color.White)
                }
            }
        }
    }
}

@Composable
fun ChatScreen(vm: SamiViewModel) {
    val messages by vm.messages.collectAsState()
    var text by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().background(SamiColors.DeepBlack).padding(16.dp)) {
        Text("কথোপকথনের ইতিহাস", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
        Spacer(Modifier.height(10.dp))
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { msg ->
                ChatBubble(
                    msg = msg,
                    onReplay = if (msg.role == "SAMI") { { vm.replaySpeech(msg.text) } } else null
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            OutlinedTextField(value = text, onValueChange = { text = it }, placeholder = { Text("বার্তা লিখুন...") }, modifier = Modifier.weight(1f), singleLine = true)
            Spacer(Modifier.width(8.dp))
            Button(onClick = { if (text.isNotBlank()) { vm.sendUserPrompt(text); text = "" } }) { Text("পাঠান") }
        }
    }
}

@Composable
fun ChatBubble(msg: ConversationEntity, onReplay: (() -> Unit)? = null) {
    val isUser = msg.role == "USER"
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
        Column(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isUser) Color(0xFF132647) else SamiColors.DarkNavy)
                .border(1.dp, if (isUser) SamiColors.SoftBlue.copy(alpha = 0.45f) else SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (isUser) "আপনি" else "সামি", fontSize = 11.sp, color = SamiColors.CyanGlow, fontWeight = FontWeight.SemiBold)
                if (onReplay != null) {
                    Text(
                        text = "শুনুন",
                        fontSize = 11.sp,
                        color = SamiColors.SoftBlue,
                        modifier = Modifier.clickable { onReplay() }.padding(horizontal = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(msg.text, color = SamiColors.TextPrimary, fontSize = 14.sp)
        }
    }
}
