package com.sami.assistant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sami.assistant.core.BengaliDateTime
import com.sami.assistant.data.ConversationEntity
import com.sami.assistant.ui.SamiColors
import com.sami.assistant.ui.SamiViewModel
import com.sami.assistant.ui.components.VoiceOrb

@Composable
fun HomeScreen(vm: SamiViewModel, onOpenChat: () -> Unit) {
    val status by vm.status.collectAsState()
    val bgListening by vm.backgroundListening.collectAsState()
    val messages by vm.messages.collectAsState()
    val tasks by vm.tasks.collectAsState()
    var inputText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().background(SamiColors.DeepBlack).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("SAMI · সামি", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
                Text("অবস্থা: $status", fontSize = 13.sp, color = SamiColors.CyanGlow)
            }
            Button(
                onClick = { vm.stopSpeakingOrAction() },
                colors = ButtonDefaults.buttonColors(containerColor = SamiColors.DangerRed)
            ) {
                Icon(Icons.Default.Stop, contentDescription = "জরুরি থামো")
                Spacer(Modifier.width(4.dp))
                Text("জরুরি থামো", color = SamiColors.TextPrimary)
            }
        }

        Spacer(Modifier.height(14.dp))
        VoiceOrb(status = status)
        Text(
            text = if (bgListening) "ওয়েক-ওয়ার্ড \"সামি\" ব্যাকগ্রাউন্ডে সক্রিয়" else "হাতে বা কণ্ঠে নির্দেশ দিন",
            color = SamiColors.TextMuted,
            fontSize = 13.sp
        )

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SamiColors.DarkNavy)
                .border(1.dp, SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("আজকের বাকি কাজ: ${BengaliDateTime.toBengaliDigits(tasks.count { !it.isCompleted })}", color = SamiColors.TextPrimary, fontSize = 13.sp)
            TextButton(onClick = onOpenChat) { Text("পূর্ণ চ্যাট", color = SamiColors.SoftBlue) }
        }

        Spacer(Modifier.height(10.dp))
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages.takeLast(6)) { msg -> ChatBubble(msg) }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("সামিকে বাংলা বা ইংরেজিতে লিখুন...") },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = { if (inputText.isNotBlank()) { vm.sendUserPrompt(inputText); inputText = "" } },
                modifier = Modifier.size(48.dp).clip(CircleShape).background(SamiColors.SurfaceNavy)
            ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "পাঠান", tint = SamiColors.SoftBlue) }
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = { vm.startManualVoiceCapture() },
                modifier = Modifier.size(56.dp).clip(CircleShape).background(SamiColors.SoftBlue)
            ) { Icon(Icons.Default.Mic, contentDescription = "ভয়েস ইনপুট", tint = SamiColors.DeepBlack) }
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
            items(messages) { ChatBubble(it) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            OutlinedTextField(value = text, onValueChange = { text = it }, placeholder = { Text("বার্তা লিখুন...") }, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Button(onClick = { if (text.isNotBlank()) { vm.sendUserPrompt(text); text = "" } }) { Text("পাঠান") }
        }
    }
}

@Composable
fun ChatBubble(msg: ConversationEntity) {
    val isUser = msg.role == "USER"
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isUser) SamiColors.SurfaceNavy else SamiColors.DarkNavy)
                .border(1.dp, if (isUser) SamiColors.SoftBlue.copy(alpha = 0.4f) else SamiColors.BorderNavy, RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Text(if (isUser) "আপনি" else "সামি", fontSize = 11.sp, color = SamiColors.CyanGlow)
            Spacer(Modifier.height(3.dp))
            Text(msg.text, color = SamiColors.TextPrimary, fontSize = 14.sp)
        }
    }
}
