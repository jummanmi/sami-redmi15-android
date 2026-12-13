package com.sami.assistant.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sami.assistant.core.BengaliDateTime
import com.sami.assistant.ui.SamiColors
import com.sami.assistant.ui.SamiViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceAssistantScreen(vm: SamiViewModel) {
    val context = LocalContext.current
    val bgListening by vm.backgroundListening.collectAsState()
    val bgError by vm.backgroundServiceError.collectAsState()
    val handsFree by vm.handsFreeEnabled.collectAsState()
    val ttsEnabled by vm.ttsEnabled.collectAsState()
    val fastVoiceMode by vm.fastVoiceMode.collectAsState()
    val voiceProfile by vm.voiceProfile.collectAsState()
    val persona by vm.persona.collectAsState()
    val activeEngine by vm.activeVoiceEngine.collectAsState()
    val phoneVoices by vm.availablePhoneVoices.collectAsState()
    val selectedPhoneVoice by vm.selectedPhoneVoice.collectAsState()
    val apiKeyState by vm.apiKeyState.collectAsState()
    val messages by vm.messages.collectAsState()
    val speechRate by vm.ttsRate.collectAsState()

    val bgPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.RECORD_AUDIO] == true) {
            vm.toggleBackgroundWakeService(true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SamiColors.DeepBlack)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ভয়েস অ্যাসিস্ট্যান্ট ও ওয়েক-ওয়ার্ড (\"সামি\")", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)

        // Background Wake Service Card with crystal-clear ON/OFF indicator
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SamiColors.DarkNavy)
                .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("নিরবচ্ছিন্ন ওয়েক-ওয়ার্ড মোড (\"সামি\")", color = SamiColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (bgListening) "অবস্থা: চালু আছে ✓ (ব্যাকগ্রাউন্ড মাইক্রোফোন সক্রিয়)" else "অবস্থা: বন্ধ আছে",
                    color = if (bgListening) SamiColors.SuccessGreen else SamiColors.TextMuted,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    if (bgListening) {
                        vm.toggleBackgroundWakeService(false)
                    } else {
                        val started = vm.toggleBackgroundWakeService(true)
                        if (!started) {
                            val perms = buildList {
                                add(Manifest.permission.RECORD_AUDIO)
                                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                            }.toTypedArray()
                            bgPermLauncher.launch(perms)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (bgListening) SamiColors.SuccessGreen else SamiColors.SoftBlue
                )
            ) {
                Text(
                    text = if (bgListening) "সক্রিয় ✓" else "চালু করুন",
                    color = SamiColors.DeepBlack,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }

        bgError?.let { err ->
            Text(err, color = SamiColors.DangerRed, fontSize = 12.sp)
        }

        // Hands-free toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SamiColors.DarkNavy)
                .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("হ্যান্ডস-ফ্রি কথোপকথন মোড", color = SamiColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (handsFree) "চালু ✓ (উত্তর শেষে আবার শুনবে)" else "বন্ধ",
                    color = if (handsFree) SamiColors.SuccessGreen else SamiColors.TextMuted,
                    fontSize = 12.sp
                )
            }
            Switch(checked = handsFree, onCheckedChange = { vm.setHandsFree(it) })
        }

        // TTS Voice Output toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SamiColors.DarkNavy)
                .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("সামির কণ্ঠে উত্তর (TTS)", color = SamiColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (ttsEnabled) "চালু ✓" else "নিঃশব্দ (Mute)",
                    color = if (ttsEnabled) SamiColors.SuccessGreen else Color(0xFFFCA5A5),
                    fontSize = 12.sp
                )
            }
            Switch(checked = ttsEnabled, onCheckedChange = { vm.setTtsEnabled(it) })
        }

        // Ultra-fast instant voice toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SamiColors.DarkNavy)
                .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("তাৎক্ষণিক দ্রুত কণ্ঠ (জিরো-ল্যাগ)", color = SamiColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (fastVoiceMode) "চালু ✓ (কমান্ডের উত্তর অপেক্ষা ছাড়াই তৎক্ষণাৎ শোনাবে)" else "বন্ধ (সর্বদা AI সার্ভার থেকে ভয়েস)",
                    color = if (fastVoiceMode) SamiColors.SuccessGreen else SamiColors.TextMuted,
                    fontSize = 12.sp
                )
            }
            Switch(checked = fastVoiceMode, onCheckedChange = { vm.setFastVoiceMode(it) })
        }

        // Personality & Voice Selector with immediate audible sample preview
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SamiColors.DarkNavy)
                .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("পার্সোনালিটি ও কণ্ঠস্বর", color = SamiColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                OutlinedButton(
                    onClick = { vm.replaySpeech("আসসালামু আলাইকুম, স্যার! আমি সামি। আপনার সব কাজে সাহায্য করতে প্রস্তুত আছি।", preferNeural = true) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("কণ্ঠ পরীক্ষা", fontSize = 12.sp)
                }
            }

            Text("অপশনে ট্যাপ করলেই সামি সাথে সাথে সেই স্টাইল ও কণ্ঠে কথা বলে শোনাবে:", color = SamiColors.TextMuted, fontSize = 11.sp)

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "stonic" to "স্টনিক (আবেগী)",
                    "jarvis" to "JARVIS সচিব",
                    "friend" to "স্মার্ট বন্ধু",
                    "mentor" to "মেন্টর"
                ).forEach { (id, label) ->
                    FilterChip(
                        selected = persona == id,
                        onClick = { vm.setPersona(id, preview = true) },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Kore" to "Kore (তরুণী · উষ্ণ)",
                    "Leda" to "Leda (কিশোরী · প্রাণবন্ত)",
                    "Zephyr" to "Zephyr (তরুণী · স্পষ্ট)",
                    "Aoede" to "Aoede (তরুণী · কোমল)"
                ).forEach { (id, label) ->
                    FilterChip(
                        selected = voiceProfile == id,
                        onClick = { vm.setVoiceProfile(id, preview = true) },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }

            Text(
                text = "বর্তমান ভয়েস ইঞ্জিন: $activeEngine",
                color = SamiColors.CyanGlow,
                fontSize = 11.sp
            )

            if (phoneVoices.isNotEmpty()) {
                Text(
                    text = "ফোনের অফলাইন নারী বাংলা ভয়েস (ব্যাকআপ):",
                    color = SamiColors.TextMuted,
                    fontSize = 11.sp
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = selectedPhoneVoice.isBlank(),
                        onClick = { vm.setPhoneVoice("", preview = true) },
                        label = { Text("স্বয়ংক্রিয় (নারী)", fontSize = 11.sp) }
                    )
                    val femaleCodes = listOf("-bnf", "-bdf", "-inf", "-bna", "-bnc", "-bdc", "female")
                    phoneVoices.take(6).forEach { vName ->
                        val lower = vName.lowercase()
                        val isFem = femaleCodes.any { lower.contains(it) }
                        val base = vName.removePrefix("bn-").removeSuffix("-local").replace("-network", " (নেট)")
                        val shortLabel = if (isFem) "$base · নারী" else "$base · নারী পিচ"
                        FilterChip(
                            selected = selectedPhoneVoice == vName,
                            onClick = { vm.setPhoneVoice(vName, preview = true) },
                            label = { Text(shortLabel, fontSize = 11.sp) }
                        )
                    }
                }
            }

            Text(
                text = if (apiKeyState.isBlank()) {
                    "নোট: API Key দিলে আসল তরুণী AI কণ্ঠ (Kore / Leda / Zephyr / Aoede) পাবেন; অফলাইনেও কেবল নারী ভয়েস চালু থাকবে।"
                } else {
                    "নোট: AI কণ্ঠ কোটা পূর্ণ হলে ব্যাকআপ হিসেবে উপরের ফোনের নারী বাংলা ভয়েস চলবে।"
                },
                color = SamiColors.TextMuted,
                fontSize = 11.sp
            )
            OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }) {
                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("ফোনের Google TTS সেটিংস খুলুন", fontSize = 11.sp)
            }
        }

        Text("কথা বলার গতি: ${"%.1f".format(speechRate)}x", color = SamiColors.TextPrimary)
        Slider(value = speechRate, onValueChange = { vm.setTtsRate(it) }, valueRange = 0.7f..1.5f)

        Text("ভয়েস কমান্ড ইতিহাস", fontWeight = FontWeight.SemiBold, color = SamiColors.CyanGlow)
        val voiceHistory = messages.filter { it.viaVoice && it.role == "USER" }.reversed().take(12)
        if (voiceHistory.isEmpty()) {
            Text("এখনো কোনো ভয়েস কমান্ড নেই। হোমে গিয়ে মাইকে কথা বলুন।", color = SamiColors.TextMuted, fontSize = 12.sp)
        } else {
            voiceHistory.forEach { item ->
                Text("• ${item.text} (${BengaliDateTime.formatEpochMillis(item.createdAtMillis)})", color = SamiColors.TextMuted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun TaskManagerScreen(vm: SamiViewModel) {
    val tasks by vm.tasks.collectAsState()
    val notes by vm.notes.collectAsState()
    var newTask by remember { mutableStateOf("") }
    var recurring by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().background(SamiColors.DeepBlack).padding(16.dp)) {
        Text("ব্যক্তিগত সচিব · কাজ ও নোট", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
        Text(BengaliDateTime.formatNow(), fontSize = 12.sp, color = SamiColors.CyanGlow)
        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = newTask, onValueChange = { newTask = it }, placeholder = { Text("নতুন কাজের নাম...") }, modifier = Modifier.weight(1f), singleLine = true)
            Spacer(Modifier.width(8.dp))
            Button(onClick = { vm.addTask(newTask, recurring); newTask = "" }) { Text("যোগ") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            FilterChip(selected = recurring == null, onClick = { recurring = null }, label = { Text("একবার") })
            FilterChip(selected = recurring == "DAILY", onClick = { recurring = "DAILY" }, label = { Text("দৈনিক") })
            FilterChip(selected = recurring == "WEEKLY", onClick = { recurring = "WEEKLY" }, label = { Text("সাপ্তাহিক") })
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(tasks) { task ->
                Row(modifier = Modifier.fillMaxWidth().background(SamiColors.DarkNavy).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = task.isCompleted, onCheckedChange = { vm.toggleTask(task) })
                    Column(Modifier.weight(1f)) {
                        Text(task.title, color = SamiColors.TextPrimary)
                        task.recurringRule?.let { Text("পুনরাবৃত্তি: $it", fontSize = 11.sp, color = SamiColors.CyanGlow) }
                    }
                    IconButton(onClick = { vm.deleteTask(task) }) { Icon(Icons.Default.Delete, contentDescription = "মুছুন", tint = SamiColors.TextMuted) }
                }
            }
            item {
                Spacer(Modifier.height(10.dp))
                Text("সংরক্ষিত নোট (${BengaliDateTime.toBengaliDigits(notes.size)})", color = SamiColors.CyanGlow, fontWeight = FontWeight.SemiBold)
            }
            items(notes) { note ->
                Column(modifier = Modifier.fillMaxWidth().background(SamiColors.SurfaceNavy).padding(10.dp)) {
                    Text(note.title, color = SamiColors.SoftBlue, fontSize = 13.sp)
                    Text(note.content, color = SamiColors.TextPrimary, fontSize = 13.sp)
                }
            }
        }
    }
}
