package com.sami.assistant

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sami.assistant.ui.SamiColors
import com.sami.assistant.ui.SamiTheme
import com.sami.assistant.ui.SamiViewModel
import com.sami.assistant.ui.components.ApprovalDialog
import com.sami.assistant.ui.screens.*
import kotlinx.coroutines.flow.MutableStateFlow

enum class SamiRoute(val labelBn: String, val icon: ImageVector) {
    HOME("হোম", Icons.Default.Home),
    CHAT("চ্যাট", Icons.Default.ChatBubble),
    VOICE("ভয়েস", Icons.Default.Mic),
    TASKS("টাস্ক", Icons.Default.CheckCircle),
    AUTOMATION("অটোমেশন", Icons.Default.AutoAwesome),
    MEMORY("মেমরি", Icons.Default.Psychology),
    APPS("অ্যাপস", Icons.Default.Apps),
    API("API", Icons.Default.Key),
    PRIVACY("গোপনীয়তা", Icons.Default.Security),
    SETTINGS("সেটিংস", Icons.Default.Settings)
}

class MainActivity : ComponentActivity() {
    private val assistTriggerCount = MutableStateFlow(0)
    private val openChatTriggerCount = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        handleIncomingIntent(intent)

        setContent {
            SamiTheme {
                val vm: SamiViewModel = viewModel()
                val routeStack = remember { mutableStateListOf(SamiRoute.HOME) }
                val currentRoute = routeStack.last()
                var drawerOpen by remember { mutableStateOf(false) }
                val pendingApproval by vm.pendingApproval.collectAsState()
                val assistCount by assistTriggerCount.collectAsState()
                val openChatCount by openChatTriggerCount.collectAsState()

                fun navigateTo(target: SamiRoute) {
                    if (target == currentRoute) return
                    if (target == SamiRoute.HOME) {
                        routeStack.clear()
                        routeStack.add(SamiRoute.HOME)
                    } else {
                        routeStack.add(target)
                        if (routeStack.size > 20) {
                            routeStack.removeAt(1)
                        }
                    }
                }

                fun navigateBack() {
                    if (routeStack.size > 1) {
                        routeStack.removeAt(routeStack.lastIndex)
                    }
                }

                LaunchedEffect(assistCount) {
                    if (assistCount > 0) {
                        val hasAudioPerm = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasAudioPerm) {
                            vm.startManualVoiceCapture()
                        } else {
                            navigateTo(SamiRoute.PRIVACY)
                        }
                    }
                }

                LaunchedEffect(openChatCount) {
                    if (openChatCount > 0) {
                        navigateTo(SamiRoute.CHAT)
                    }
                }

                BackHandler(enabled = routeStack.size > 1) {
                    navigateBack()
                }

                pendingApproval?.let { req ->
                    ApprovalDialog(
                        request = req,
                        onApprove = { draft -> vm.approvePendingAction(draft) },
                        onDismiss = { vm.dismissPendingAction() }
                    )
                }

                Scaffold(
                    containerColor = SamiColors.DeepBlack,
                    topBar = {
                        @OptIn(ExperimentalMaterial3Api::class)
                        TopAppBar(
                            navigationIcon = {
                                if (routeStack.size > 1) {
                                    IconButton(onClick = { navigateBack() }) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "পেছনে যান",
                                            tint = SamiColors.SoftBlue
                                        )
                                    }
                                }
                            },
                            title = {
                                Text(if (currentRoute == SamiRoute.HOME) "SAMI · সামি" else currentRoute.labelBn)
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = SamiColors.DarkNavy,
                                titleContentColor = SamiColors.TextPrimary
                            ),
                            actions = {
                                TextButton(onClick = { navigateTo(SamiRoute.PRIVACY) }) {
                                    Text("অনুমতি", color = SamiColors.SoftBlue)
                                }
                                TextButton(onClick = { navigateTo(SamiRoute.API) }) {
                                    Text("API", color = SamiColors.CyanGlow)
                                }
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar(containerColor = SamiColors.DarkNavy) {
                            listOf(SamiRoute.HOME, SamiRoute.CHAT, SamiRoute.VOICE, SamiRoute.TASKS).forEach { route ->
                                NavigationBarItem(
                                    selected = currentRoute == route,
                                    onClick = { navigateTo(route) },
                                    icon = { Icon(route.icon, contentDescription = route.labelBn) },
                                    label = { Text(route.labelBn) }
                                )
                            }
                            NavigationBarItem(
                                selected = drawerOpen,
                                onClick = { drawerOpen = true },
                                icon = { Icon(Icons.Default.Menu, contentDescription = "সব মেনু") },
                                label = { Text("সব মেনু") }
                            )
                        }
                    }
                ) { padding ->
                    Box(Modifier.padding(padding).fillMaxSize()) {
                        when (currentRoute) {
                            SamiRoute.HOME -> HomeScreen(
                                vm = vm,
                                onOpenChat = { navigateTo(SamiRoute.CHAT) },
                                onOpenApi = { navigateTo(SamiRoute.API) },
                                onOpenVoice = { navigateTo(SamiRoute.VOICE) }
                            )
                            SamiRoute.CHAT -> ChatScreen(vm)
                            SamiRoute.VOICE -> VoiceAssistantScreen(vm)
                            SamiRoute.TASKS -> TaskManagerScreen(vm)
                            SamiRoute.AUTOMATION -> AutomationScreen(vm)
                            SamiRoute.MEMORY -> MemoryScreen(vm)
                            SamiRoute.APPS -> ConnectedAppsScreen(vm)
                            SamiRoute.API -> ApiSettingsScreen(vm)
                            SamiRoute.PRIVACY -> PrivacyAndPermissionsScreen(vm)
                            SamiRoute.SETTINGS -> AssistantSettingsScreen(vm)
                        }
                    }

                    if (drawerOpen) {
                        AlertDialog(
                            onDismissRequest = { drawerOpen = false },
                            containerColor = SamiColors.SurfaceNavy,
                            title = { Text("SAMI স্ক্রিন নেভিগেশন", color = SamiColors.TextPrimary) },
                            text = {
                                Column {
                                    SamiRoute.entries.forEach { route ->
                                        TextButton(onClick = { navigateTo(route); drawerOpen = false }) {
                                            Icon(route.icon, contentDescription = null, tint = SamiColors.SoftBlue)
                                            Spacer(Modifier.width(8.dp))
                                            Text(route.labelBn, color = SamiColors.TextPrimary)
                                        }
                                    }
                                }
                            },
                            confirmButton = { TextButton(onClick = { drawerOpen = false }) { Text("বন্ধ") } }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_DISMISS_KEYGUARD, false)) {
            val km = getSystemService(KeyguardManager::class.java)
            km?.requestDismissKeyguard(this, null)
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_CHAT, false)) {
            openChatTriggerCount.value += 1
        }
        if (intent.action == Intent.ACTION_ASSIST) {
            assistTriggerCount.value += 1
        }
    }

    companion object {
        const val EXTRA_DISMISS_KEYGUARD = "com.sami.assistant.EXTRA_DISMISS_KEYGUARD"
        const val EXTRA_OPEN_CHAT = "com.sami.assistant.EXTRA_OPEN_CHAT"
    }
}
