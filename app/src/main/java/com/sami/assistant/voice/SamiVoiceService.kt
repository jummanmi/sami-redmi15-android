package com.sami.assistant.voice

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.sami.assistant.MainActivity
import com.sami.assistant.SamiApplication
import com.sami.assistant.ai.AgentEngine
import com.sami.assistant.ai.GeminiProvider
import com.sami.assistant.automation.ActionRegistry
import com.sami.assistant.automation.SocialIntegrationManager
import com.sami.assistant.core.EmergencyStopController
import com.sami.assistant.core.SecureVault
import com.sami.assistant.data.ConversationEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SamiVoiceService : Service() {
    private lateinit var wakeWordEngine: WakeWordEngine
    private lateinit var voiceOutput: VoiceOutputManager
    private lateinit var agentEngine: AgentEngine
    private lateinit var app: SamiApplication
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var commandJob: Job? = null

    private val emergencyListener: () -> Unit = {
        commandJob?.cancel()
        voiceOutput.stop()
        wakeWordEngine.stop()
        _isListeningInBackground.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        app = application as SamiApplication
        wakeWordEngine = SpeechRecognizerWakeEngine(this)
        voiceOutput = VoiceOutputManager(
            context = this,
            apiKeyProvider = { app.vault.getDecrypted(SecureVault.KEY_GEMINI_API) }
        ).apply {
            speechRate = app.vault.getString(SecureVault.KEY_TTS_SPEECH_RATE, "1.0").toFloatOrNull() ?: 1.0f
            val savedProf = app.vault.getString(SecureVault.KEY_VOICE_PROFILE, "Kore").ifBlank { "Kore" }
            voiceProfile = if (savedProf in VoiceOutputManager.FEMALE_PROFILES) savedProf else "Kore"
            preferredPhoneVoiceName = app.vault.getString(SecureVault.KEY_PHONE_TTS_VOICE, "")
        }

        val actionRegistry = ActionRegistry(
            context = this,
            database = app.database,
            vault = app.vault,
            socialManager = SocialIntegrationManager(this)
        )
        val geminiProvider = GeminiProvider(
            apiKeyProvider = { app.vault.getDecrypted(SecureVault.KEY_GEMINI_API) },
            modelProvider = { app.vault.getString(SecureVault.KEY_GEMINI_MODEL, GeminiProvider.DEFAULT_MODEL) },
            personaProvider = { app.vault.getString(SecureVault.KEY_PERSONA, "stonic").ifBlank { "stonic" } }
        )
        agentEngine = AgentEngine(
            aiProvider = geminiProvider,
            actionRegistry = actionRegistry,
            memoryDao = app.database.memoryDao(),
            conversationDao = app.database.conversationDao(),
            agentRunDao = app.database.agentRunDao(),
            onStatusChange = {},
            onApprovalNeeded = { req ->
                val openIntent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(MainActivity.EXTRA_OPEN_CHAT, true)
                }
                runCatching { startActivity(openIntent) }
                voiceOutput.speak("স্যার, ${req.summaryBengali}। অনুগ্রহ করে অ্যাপে অনুমোদন দিন।")
            }
        )

        EmergencyStopController.registerListener(emergencyListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListeningAndSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("সামি শুনছে • মাইক্রোফোন সক্রিয় (\"সামি\" বলুন)")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        _serviceError.value = null
        _isListeningInBackground.value = true
        pausedByForeground = false
        wakeWordEngine.start(
            onWakeWordDetected = {
                wakeWordEngine.pause()
                voiceOutput.speak(
                    text = "শুনছি স্যার, বলুন কী করতে হবে।",
                    onDone = { resumeIfAllowed() }
                )
            },
            onCommandTranscript = { transcript ->
                handleBackgroundCommand(transcript)
            },
            onError = { msg ->
                _serviceError.value = msg
                stopListeningAndSelf()
            }
        )
        return START_STICKY
    }

    private fun resumeIfAllowed() {
        if (_isListeningInBackground.value && !pausedByForeground && !EmergencyStopController.halted.value) {
            wakeWordEngine.resume()
        }
    }

    private fun handleBackgroundCommand(transcript: String) {
        _lastTranscript.value = transcript
        wakeWordEngine.pause()
        commandJob?.cancel()
        commandJob = serviceScope.launch {
            try {
                app.database.conversationDao().insert(
                    ConversationEntity(role = "USER", text = transcript, viaVoice = true)
                )
                val memoryEnabled = app.vault.getBoolean(SecureVault.KEY_MEMORY_ENABLED, true)
                val activePersona = app.vault.getString(SecureVault.KEY_PERSONA, "stonic").ifBlank { "stonic" }
                val reply = agentEngine.handleUserInput(transcript, memoryEnabled, activePersona)
                    .ifBlank { "স্যার, কমান্ডটির ফলাফল স্পষ্ট পাওয়া যায়নি—আরেকবার পরিষ্কার বলুন।" }
                app.database.conversationDao().insert(
                    ConversationEntity(role = "SAMI", text = reply, viaVoice = true)
                )
                voiceOutput.speak(
                    text = reply,
                    onDone = { resumeIfAllowed() }
                )
            } catch (_: Exception) {
                voiceOutput.speak(
                    text = "দুঃখিত স্যার, ব্যাকগ্রাউন্ড কমান্ডটি চালাতে সমস্যা হয়েছে।",
                    onDone = { resumeIfAllowed() }
                )
            }
        }
    }

    private fun stopListeningAndSelf() {
        commandJob?.cancel()
        pausedByForeground = false
        wakeWordEngine.stop()
        voiceOutput.stop()
        _isListeningInBackground.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(content: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, SamiVoiceService::class.java).apply { action = ACTION_STOP }, PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, SamiApplication.CHANNEL_VOICE)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("SAMI ভয়েস সার্ভিস চালু")
            .setContentText(content)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "বন্ধ করুন", stopIntent)
            .build()
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        pausedByForeground = false
        EmergencyStopController.unregisterListener(emergencyListener)
        commandJob?.cancel()
        serviceScope.cancel()
        wakeWordEngine.stop()
        voiceOutput.shutdown()
        _isListeningInBackground.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.sami.assistant.STOP_VOICE_SERVICE"
        private const val NOTIF_ID = 1001

        @Volatile
        private var activeInstance: SamiVoiceService? = null

        @Volatile
        private var pausedByForeground: Boolean = false

        private val _isListeningInBackground = MutableStateFlow(false)
        val isListeningInBackground = _isListeningInBackground.asStateFlow()

        private val _lastTranscript = MutableStateFlow("")
        val lastTranscript = _lastTranscript.asStateFlow()

        private val _serviceError = MutableStateFlow<String?>(null)
        val serviceError = _serviceError.asStateFlow()

        fun pauseForForegroundCapture(): Boolean {
            val svc = activeInstance ?: return false
            if (!_isListeningInBackground.value) return false
            pausedByForeground = true
            svc.wakeWordEngine.pause()
            return true
        }

        fun resumeAfterForegroundCapture() {
            val svc = activeInstance ?: return
            if (!pausedByForeground) return
            pausedByForeground = false
            svc.resumeIfAllowed()
        }
    }
}
