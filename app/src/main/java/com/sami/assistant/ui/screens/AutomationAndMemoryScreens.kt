package com.sami.assistant.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sami.assistant.automation.SamiAccessibilityService
import com.sami.assistant.ui.SamiColors
import com.sami.assistant.ui.SamiViewModel

@Composable
fun AutomationScreen(vm: SamiViewModel) {
    val context = LocalContext.current
    val runs by vm.agentRuns.collectAsState()
    val accessibilityActive = SamiAccessibilityService.instance != null

    Column(modifier = Modifier.fillMaxSize().background(SamiColors.DeepBlack).padding(16.dp)) {
        Text("অটোমেশন ও এজেন্ট ইঞ্জিন", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
        Spacer(Modifier.height(10.dp))

        Text(
            text = if (accessibilityActive) "Accessibility অটোমেশন সক্রিয় আছে ✓" else "Accessibility অটোমেশন বন্ধ আছে",
            color = if (accessibilityActive) SamiColors.SuccessGreen else SamiColors.DangerRed
        )
        Spacer(Modifier.height(6.dp))
        Button(onClick = {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { Text("Accessibility সেটিংস খুলুন") }

        Spacer(Modifier.height(12.dp))
        Text("Redmi 15 সিস্টেম কন্ট্রোল পরীক্ষা:", fontWeight = FontWeight.SemiBold, color = SamiColors.CyanGlow, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "টর্চ জ্বালাও",
                "টর্চ বন্ধ করো",
                "ভলিউম বাড়াও",
                "কুইক সেটিংস",
                "স্ক্রিনশট নাও",
                "স্ক্রিন লক করো",
                "স্ক্রিনের লক খোলো"
            ).forEach { cmd ->
                OutlinedButton(onClick = { vm.sendUserPrompt(cmd) }) {
                    Text(cmd, fontSize = 12.sp)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("এজেন্ট কাজের ইতিহাস", fontWeight = FontWeight.SemiBold, color = SamiColors.CyanGlow)
        LazyColumn(modifier = Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(runs) { run ->
                Column(modifier = Modifier.fillMaxWidth().background(SamiColors.DarkNavy).padding(12.dp)) {
                    Text("${run.objective} · [${run.status}]", color = SamiColors.TextPrimary, fontWeight = FontWeight.Medium)
                    Text(run.stepsSummary, color = SamiColors.TextMuted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun MemoryScreen(vm: SamiViewModel) {
    val memories by vm.memories.collectAsState()
    val memoryEnabled by vm.memoryEnabled.collectAsState()
    var key by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var exported by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().background(SamiColors.DeepBlack).padding(16.dp)) {
        Text("অনুমোদিত মেমরি ও পছন্দ", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SamiColors.TextPrimary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("মেমরি সক্রিয় রাখুন", color = SamiColors.TextPrimary)
            Switch(checked = memoryEnabled, onCheckedChange = { vm.setMemoryEnabled(it) })
        }

        OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text("বিষয় (যেমন: ভাষা)") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text("তথ্য (OTP/পাসওয়ার্ড নয়)") }, modifier = Modifier.fillMaxWidth())
        errorMsg?.let { Text(it, color = SamiColors.DangerRed, fontSize = 12.sp) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            Button(onClick = {
                val ok = vm.saveMemory("PREFERENCE", key, value)
                if (ok) { key = ""; value = ""; errorMsg = null }
                else errorMsg = "নিরাপত্তা নীতি: পাসওয়ার্ড, OTP বা ব্যাংকিং তথ্য সংরক্ষণ করা যাবে না।"
            }) { Text("সংরক্ষণ") }
            OutlinedButton(onClick = { exported = vm.exportMemoriesJson(memories) }) { Text("JSON এক্সপোর্ট") }
        }

        exported?.let { json ->
            Text(json, color = SamiColors.CyanGlow, fontSize = 11.sp, modifier = Modifier.background(SamiColors.SurfaceNavy).padding(8.dp))
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(memories) { item ->
                Row(modifier = Modifier.fillMaxWidth().background(SamiColors.DarkNavy).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.memoryKey, color = SamiColors.SoftBlue, fontSize = 13.sp)
                        Text(item.memoryValue, color = SamiColors.TextPrimary, fontSize = 13.sp)
                    }
                    IconButton(onClick = { vm.deleteMemory(item) }) { Icon(Icons.Default.Delete, contentDescription = "মুছুন", tint = SamiColors.TextMuted) }
                }
            }
        }
    }
}
