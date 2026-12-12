package com.sami.assistant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sami.assistant.core.BengaliDateTime
import com.sami.assistant.ui.SamiColors
import com.sami.assistant.ui.SamiViewModel

@Composable
fun VoiceAssistantScreen(vm: SamiViewModel) {
    val bgListening by vm.backgroundListening.collectAsState()
    val bgError by vm.backgroundServiceError.collectAsState()
    val handsFree by vm.handsFreeEnabled.collectAsState()
    val messages by vm.messages.collectAsState()
    val speechRate by vm.ttsRate.collectAsState()

    Column(modifier = Modifier.fillMaxSize().background(SamiColors.DeepBlack).padding(16.dp)) {
        Text("ভয়েস অ্যাসিস্ট্যান্ট (\"সামি\")", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ব্যাকগ্রাউন্ড ওয়েক-ওয়ার্ড (\"সামি\")", color = SamiColors.TextPrimary)
                Text("সক্রিয় থাকলে স্থায়ী মাইক্রোফোন বিজ্ঞপ্তি দেখাবে এবং যেকোনো কমান্ড সরাসরি চালাবে", color = SamiColors.TextMuted, fontSize = 12.sp)
            }
            Switch(checked = bgListening, onCheckedChange = { vm.toggleBackgroundWakeService(it) })
        }

        bgError?.let { err ->
            Spacer(Modifier.height(6.dp))
            Text(err, color = SamiColors.DangerRed, fontSize = 12.sp)
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("হ্যান্ডস-ফ্রি কথোপকথন মোড", color = SamiColors.TextPrimary)
            Switch(checked = handsFree, onCheckedChange = { vm.setHandsFree(it) })
        }

        Spacer(Modifier.height(12.dp))
        Text("কথা বলার গতি: ${"%.1f".format(speechRate)}x", color = SamiColors.TextPrimary)
        Slider(value = speechRate, onValueChange = { vm.setTtsRate(it) }, valueRange = 0.7f..1.5f)

        Spacer(Modifier.height(12.dp))
        Text("ভয়েস কমান্ড ইতিহাস", fontWeight = FontWeight.SemiBold, color = SamiColors.CyanGlow)
        LazyColumn(modifier = Modifier.weight(1f).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(messages.filter { it.viaVoice && it.role == "USER" }.reversed()) { item ->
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
